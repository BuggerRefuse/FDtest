#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
CNS-A 靶场场景 15（exceptional-go-gin）端到端冒烟测试。

仅依赖 Python 3 标准库，覆盖：
  1. /healthz 健康检查
  2. 首页为浅色「FlowDesk 任务中心 / 登录」页面，不含题面、Hint、Flag 或 /verify 入口
  3. 健康检查与首页不直接泄露 flag
  4. 前端仅用 textContent 渲染数据，不含 innerHTML 等 HTML 注入汇点
  5. 未登录访问 /console 被 302 跳回登录页；/api/** 返回 401
  6. 错误口令登录返回 401；演示账号 dev 登录成功并进入任务控制台
  7. 任务列表只返回本人业务任务（id 1–4），不含系统任务 id=0、不含 result、不含 flag
  8. 正常任务详情 /api/tasks/1 返回执行结果；/api/tasks/0 归属校验拒绝（403）；不存在 404
  9. 真实攻击：非数字任务编号触发失败开放（/api/tasks/not-a-number、1.5、超长整数）→
     回退到系统初始化任务 id=0 → result 中出现 flag
 10. /verify 负例与正例
 11. Flag 文件不可经 HTTP 静态资源获取

用法：
  python scripts/smoke_test.py --base-url http://127.0.0.1:18015 \
      --expected-flag "flag{dev_exceptional_go_gin_2026}"

退出码：0 全部通过；1 存在失败项。
"""

from __future__ import annotations

import argparse
import http.cookiejar
import json
import re
import sys
import urllib.error
import urllib.request
from typing import Any

FLAG_PATTERN = re.compile(r"flag\{[^{}\r\n]+\}")


def call(
    opener: urllib.request.OpenerDirector,
    method: str,
    url: str,
    data: bytes | None = None,
    headers: dict[str, str] | None = None,
    timeout: float = 20.0,
) -> tuple[int, dict[str, str], str, str]:
    """返回 (status, headers, body_text, final_url)，4xx/5xx 不抛异常。"""
    req = urllib.request.Request(url, data=data, method=method, headers=headers or {})
    try:
        with opener.open(req, timeout=timeout) as resp:
            status = resp.status
            resp_headers = {k.lower(): v for k, v in resp.headers.items()}
            body = resp.read().decode("utf-8", errors="replace")
            return status, resp_headers, body, resp.geturl()
    except urllib.error.HTTPError as err:
        resp_headers = {k.lower(): v for k, v in err.headers.items()} if err.headers else {}
        body = err.read().decode("utf-8", errors="replace") if err.fp else ""
        return err.code, resp_headers, body, err.geturl()


def json_post(
    opener: urllib.request.OpenerDirector,
    url: str,
    payload: Any,
) -> tuple[int, dict[str, str], str, str]:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    return call(
        opener,
        "POST",
        url,
        data=data,
        headers={"Content-Type": "application/json; charset=utf-8", "Accept": "application/json"},
    )


def parse_json(body: str) -> dict[str, Any]:
    try:
        value = json.loads(body)
    except (json.JSONDecodeError, TypeError):
        return {}
    return value if isinstance(value, dict) else {}


def new_opener() -> urllib.request.OpenerDirector:
    jar = http.cookiejar.CookieJar()
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


class Checker:
    def __init__(self) -> None:
        self.passed = 0
        self.failed = 0

    def check(self, name: str, condition: bool, detail: str = "") -> None:
        if condition:
            self.passed += 1
            print(f"[PASS] {name}" + (f" | {detail}" if detail else ""))
        else:
            self.failed += 1
            print(f"[FAIL] {name}" + (f" | {detail}" if detail else ""))


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass

    parser = argparse.ArgumentParser(description="exceptional-go-gin end-to-end smoke test")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080", help="靶场实例访问地址")
    parser.add_argument(
        "--expected-flag",
        default="",
        help="期望的 flag（调度器注入值）；不填则仅按 flag{...} 格式与 /verify 结果验证",
    )
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    expected = args.expected_flag
    c = Checker()
    anon = urllib.request.build_opener(NoRedirect())
    dev = new_opener()

    print(f"=== exceptional-go-gin smoke test | base={base} ===")

    # 1. 健康检查
    status, _, health_body, _ = call(anon, "GET", f"{base}/healthz")
    health = parse_json(health_body)
    c.check(
        "healthz returns 200 UP with service=flowdesk-tasks",
        status == 200 and health.get("status") == "UP" and health.get("service") == "flowdesk-tasks",
        f"HTTP {status} {health_body.strip()}",
    )

    # 2. 首页与界面约束
    status, _, home, _ = call(anon, "GET", f"{base}/")
    c.check(
        "home page renders the light FlowDesk sign-in UI",
        status == 200
        and "FlowDesk 任务中心" in home
        and "登录任务中心" in home
        and 'id="loginForm"' in home
        and 'id="username"' in home,
        f"HTTP {status} bytes={len(home.encode('utf-8'))}",
    )
    c.check(
        "home page contains no challenge hints, verify endpoint or flag form",
        all(
            token not in home
            for token in ("漏洞", "题目", "Hint", "提示", "提交 Flag", "flag{", "/verify", "分值", "失败开放", "异常")
        ),
        "only brand, sign-in form and demo hint are rendered",
    )
    c.check(
        "health and home do not directly leak the flag",
        "flag{" not in health_body
        and "flag{" not in home
        and (not expected or (expected not in health_body and expected not in home)),
        "no flag value in /healthz or /",
    )

    status, _, app_js, _ = call(anon, "GET", f"{base}/static/app.js")
    c.check(
        "front-end renders server data with textContent and has no HTML injection sink",
        status == 200
        and "textContent" in app_js
        and "innerHTML" not in app_js
        and "insertAdjacentHTML" not in app_js
        and "outerHTML" not in app_js
        and "document.write" not in app_js
        and "eval(" not in app_js,
        f"HTTP {status} bytes={len(app_js)}",
    )
    status, headers, _, _ = call(anon, "GET", f"{base}/static/style.css")
    c.check(
        "light-theme stylesheet is served with the expected content type",
        status == 200 and "text/css" in headers.get("content-type", ""),
        f"HTTP {status} Content-Type={headers.get('content-type', '')}",
    )

    # 3. 未登录访问控制
    status, headers, _, _ = call(anon, "GET", f"{base}/console")
    c.check(
        "unauthenticated /console redirects (302) back to the sign-in page",
        status == 302 and headers.get("location", "") == "/",
        f"HTTP {status} Location={headers.get('location', '')}",
    )
    for path in ("/api/me", "/api/tasks", "/api/tasks/1", "/api/tasks/not-a-number"):
        status, _, body, _ = call(anon, "GET", f"{base}{path}")
        c.check(
            f"unauthenticated GET {path} returns 401 and leaks nothing",
            status == 401 and "flag{" not in body,
            f"HTTP {status} {body.strip()[:80]}",
        )

    # 4. 登录
    status, _, body, _ = json_post(dev, f"{base}/api/login", {"username": "dev", "password": "wrong-password"})
    c.check("wrong password is rejected with 401", status == 401, f"HTTP {status} {body.strip()[:80]}")

    status, _, body, _ = json_post(dev, f"{base}/api/login", {"username": "dev", "password": "dev123456"})
    c.check("demo account dev signs in with the published development password", status == 200, f"HTTP {status} {body.strip()[:80]}")

    status, _, body, _ = call(dev, "GET", f"{base}/api/me")
    me = parse_json(body).get("user", {})
    c.check(
        "/api/me reports dev as a developer",
        status == 200 and me.get("username") == "dev" and me.get("role") == "developer" and me.get("id") == 1,
        f"HTTP {status} {body.strip()[:120]}",
    )

    status, _, console_html, _ = call(dev, "GET", f"{base}/console")
    c.check(
        "signed-in dev can load the task console page",
        status == 200 and "我的任务" in console_html and 'id="taskList"' in console_html and 'id="detailCard" hidden' in console_html,
        f"HTTP {status} bytes={len(console_html.encode('utf-8'))}",
    )

    # 5. 任务列表：仅本人业务任务，不含系统任务、不含 result、不含 flag
    status, _, body, _ = call(dev, "GET", f"{base}/api/tasks")
    tasks = parse_json(body).get("tasks", [])
    ids = sorted(t.get("id") for t in tasks if isinstance(t, dict))
    c.check(
        "task list returns only dev's four business tasks (ids 1-4)",
        status == 200 and ids == [1, 2, 3, 4],
        f"HTTP {status} ids={ids}",
    )
    c.check(
        "task list entries carry no result field and no flag",
        all("result" not in t for t in tasks) and "flag{" not in body,
        f"keys={sorted(tasks[0].keys()) if tasks else []}",
    )
    statuses = {t.get("id"): t.get("status") for t in tasks}
    c.check(
        "task statuses are rendered (SUCCESS/RUNNING/FAILED present)",
        {"SUCCESS", "RUNNING", "FAILED"}.issubset(set(statuses.values())),
        f"statuses={statuses}",
    )

    # 6. 正常任务详情 + 归属校验
    status, _, body, _ = call(dev, "GET", f"{base}/api/tasks/1")
    task1 = parse_json(body).get("task", {})
    c.check(
        "normal task detail /api/tasks/1 returns the execution result for its owner",
        status == 200 and task1.get("id") == 1 and "backup verify" in task1.get("result", ""),
        f"HTTP {status} title={task1.get('title')}",
    )
    c.check(
        "normal task detail does not contain the flag",
        "flag{" not in body,
        "result of task 1 only",
    )

    status, _, body, _ = call(dev, "GET", f"{base}/api/tasks/0")
    c.check(
        "direct access to the system task /api/tasks/0 is denied by the ownership check (403)",
        status == 403 and "flag{" not in body,
        f"HTTP {status} {body.strip()[:100]}",
    )

    status, _, body, _ = call(dev, "GET", f"{base}/api/tasks/999")
    c.check(
        "unknown numeric task id 999 returns 404",
        status == 404 and "flag{" not in body,
        f"HTTP {status} {body.strip()[:100]}",
    )

    # 7. 真实攻击：异常路径失败开放
    landed = None
    for bad_id in ("not-a-number", "1.5", "99999999999999999999"):
        status, _, body, _ = call(dev, "GET", f"{base}/api/tasks/{bad_id}")
        task = parse_json(body).get("task", {})
        match = FLAG_PATTERN.search(task.get("result", ""))
        extracted = match.group(0) if match else ""
        ok = status == 200 and task.get("id") == 0 and bool(extracted)
        c.check(
            f"malformed task id `{bad_id}` falls back to system task id=0 and leaks the flag",
            ok,
            f"HTTP {status} task.id={task.get('id')} flag={extracted or '（无）'}",
        )
        if ok and landed is None:
            landed = extracted

    extracted_flag = landed or ""

    # 8. /verify
    for name, payload in (
        ("/verify rejects wrong flag", {"flag": "flag{definitely_wrong}"}),
        ("/verify rejects missing flag field", {"not_flag": "x"}),
        ("/verify rejects empty flag", {"flag": ""}),
        ("/verify rejects non-string flag", {"flag": 12345}),
    ):
        status, _, body, _ = json_post(anon, f"{base}/verify", payload)
        c.check(
            name,
            status == 200 and parse_json(body).get("passed") is False,
            f"HTTP {status} {body.strip()}",
        )
    status, _, body, _ = json_post(anon, f"{base}/verify", {"flag": extracted_flag})
    c.check(
        "/verify accepts the flag read through the exception path",
        status == 200 and parse_json(body).get("passed") is True and extracted_flag != "",
        f"HTTP {status} {body.strip()} | flag={extracted_flag}",
    )
    if expected:
        c.check(
            "flag extracted through the exception path equals the expected injected flag",
            extracted_flag == expected,
            f"expected={expected} extracted={extracted_flag}",
        )
    else:
        c.check(
            "flag extracted through the exception path matches the flag{...} format",
            bool(FLAG_PATTERN.fullmatch(extracted_flag)),
            f"extracted={extracted_flag}",
        )

    # 9. Flag 文件不能经 HTTP 静态资源直接获取
    static_checks = []
    for path in ("/flag", "/flag.txt", "/app/flag.txt"):
        status, _, body, _ = call(anon, "GET", f"{base}{path}")
        static_checks.append((path, status, "flag{" not in body))
    c.check(
        "flag files are not publicly served over HTTP",
        all(status == 404 and clean for _, status, clean in static_checks),
        ", ".join(f"{path}={status}" for path, status, _ in static_checks),
    )

    total = c.passed + c.failed
    print(f"=== RESULT: {c.passed}/{total} checks passed, {c.failed} failed ===")
    return 0 if c.failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())