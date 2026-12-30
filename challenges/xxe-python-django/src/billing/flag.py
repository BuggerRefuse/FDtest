"""Flag 文件读取与常量时间比较。"""

from __future__ import annotations

import hmac
from pathlib import Path

FLAG_PATH = Path("/app/flag")


def read_flag() -> str | None:
    """读取运行时的 /app/flag；缺失、不可读或为空白时返回 None。"""

    try:
        value = FLAG_PATH.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return None
    value = value.strip()
    return value or None


def verify_candidate(candidate: object) -> bool | None:
    """返回候选值是否匹配；无法读取期望值时返回 None。

    - 非字符串、空字符串、仅空白一律 False；
    - 期望值与候选值均去除首尾空白后用 hmac.compare_digest 比较 UTF-8 字节。
    """

    if not isinstance(candidate, str):
        return False
    candidate = candidate.strip()
    if not candidate:
        return False
    expected = read_flag()
    if expected is None:
        return None
    return hmac.compare_digest(
        candidate.encode("utf-8"), expected.encode("utf-8")
    )
