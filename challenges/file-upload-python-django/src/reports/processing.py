"""报表文件分类、CSV 预览与处理器执行。"""

from __future__ import annotations

import csv
import io
import os
import signal
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path

KIND_DATA = "data"
KIND_PROCESSOR = "processor"
KIND_OTHER = "other"
KIND_CHOICES = (
    (KIND_DATA, "数据文件"),
    (KIND_PROCESSOR, "报表处理器"),
    (KIND_OTHER, "其他文件"),
)

RUN_TIMEOUT_SECONDS = 5
MAX_PREVIEW_BYTES = 64 * 1024
MAX_PREVIEW_ROWS = 5
MAX_PREVIEW_COLS = 8
MAX_CELL_CHARS = 120
MAX_OUTPUT_BYTES = 64 * 1024


def classify_upload(filename: str) -> str:
    """按扩展名决定在工作台中的归类与可用操作。"""
    suffix = Path(filename).suffix.lower()
    if suffix == ".py":
        return KIND_PROCESSOR
    if suffix == ".csv":
        return KIND_DATA
    return KIND_OTHER


def preview_csv(path: Path) -> dict:
    """读取 CSV 的前几行用于工作台预览；只解析文本，不执行任何内容。"""
    try:
        with path.open("rb") as handle:
            raw = handle.read(MAX_PREVIEW_BYTES)
    except OSError:
        return {"header": [], "rows": [], "error": "无法读取该数据文件。"}

    text = None
    for encoding in ("utf-8-sig", "gb18030"):
        try:
            text = raw.decode(encoding)
            break
        except UnicodeDecodeError:
            continue
    if text is None:
        text = raw.decode("utf-8", errors="replace")

    header: list[str] = []
    rows: list[list[str]] = []
    try:
        reader = csv.reader(io.StringIO(text, newline=""))
        for row in reader:
            if not row or all(cell.strip() == "" for cell in row):
                continue
            cells = [cell[:MAX_CELL_CHARS] for cell in row[:MAX_PREVIEW_COLS]]
            if not header:
                header = cells
            else:
                rows.append(cells)
                if len(rows) >= MAX_PREVIEW_ROWS:
                    break
    except csv.Error:
        return {"header": [], "rows": [], "error": "该文件不是有效的 CSV 内容。"}

    return {"header": header, "rows": rows, "error": ""}


def _read_limited(path: Path) -> str:
    try:
        with path.open("rb") as handle:
            data = handle.read(MAX_OUTPUT_BYTES + 1)
    except OSError:
        return ""
    clipped = len(data) > MAX_OUTPUT_BYTES
    text = data[:MAX_OUTPUT_BYTES].decode("utf-8", errors="replace")
    if clipped:
        text += "\n…（输出过长，已截断）"
    return text


@dataclass
class RunResult:
    stdout: str
    stderr: str
    exit_code: int
    timed_out: bool
    duration_ms: int


def run_processor(script_path: Path) -> RunResult:
    """执行上传的报表处理器并收集输出。

    故意保留的漏洞：服务端直接以 Python 解释器执行上传的脚本文件，
    不限制脚本读取宿主进程可访问的文件（包括 /app/flag）。
    """
    started = time.monotonic()
    stdout = ""
    stderr = ""
    exit_code = 124
    timed_out = False

    with tempfile.TemporaryDirectory(prefix="reportdesk-run-") as workdir:
        work = Path(workdir)
        stdout_path = work / "__stdout__"
        stderr_path = work / "__stderr__"
        env = {
            "PATH": os.environ.get("PATH", "/usr/local/bin:/usr/bin:/bin"),
            "HOME": str(work),
            "TMPDIR": str(work),
            "LANG": os.environ.get("LANG", "C.UTF-8"),
            "PYTHONIOENCODING": "utf-8",
            "PYTHONDONTWRITEBYTECODE": "1",
        }

        with stdout_path.open("wb") as out_handle, stderr_path.open("wb") as err_handle:
            try:
                proc = subprocess.Popen(
                    [sys.executable, "-I", "-u", str(script_path)],
                    cwd=str(work),
                    env=env,
                    stdin=subprocess.DEVNULL,
                    stdout=out_handle,
                    stderr=err_handle,
                    start_new_session=True,
                )
            except OSError as exc:
                stderr = f"无法启动报表处理器：{exc.strerror or '系统错误'}"
                exit_code = 127
            else:
                try:
                    proc.wait(timeout=RUN_TIMEOUT_SECONDS)
                    exit_code = proc.returncode if proc.returncode is not None else 1
                except subprocess.TimeoutExpired:
                    timed_out = True
                    exit_code = 124
                    try:
                        os.killpg(proc.pid, signal.SIGKILL)
                    except (ProcessLookupError, PermissionError):
                        proc.kill()
                    proc.wait()

        stdout = _read_limited(stdout_path)
        stderr = stderr or _read_limited(stderr_path)

    duration_ms = max(0, int((time.monotonic() - started) * 1000))
    return RunResult(
        stdout=stdout,
        stderr=stderr,
        exit_code=exit_code,
        timed_out=timed_out,
        duration_ms=duration_ms,
    )
