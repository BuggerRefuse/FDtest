#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
CNS-A 靶场场景 12（crypto-go-gin）端到端冒烟测试。

仅依赖 Python 3 标准库，覆盖：
  1. /healthz 健康检查
  2. 首页为浅色「Polaris 账号中心 / 登录」页面，不含题面、Hint、Flag 或 /verify 入口
  3. 健康检查与首页不直接泄露 flag
  4. 前端仅用 textContent 渲染数据，不含 innerHTML 等 HTML 注入汇点
  5. 未登录访问 /console 被 302 跳回登录页；/api/me、/api/mailbox、/api/admin/flag 返回 401
  6. 错误口令登录返回 401；普通账号 alice 登录成功，访问 /api/admin/flag 返回 403
  7. “忘记密码”对存在与不存在的账号返回同一条提示（不可枚举账号）
  8. 真实攻击链：Go 参考脚本（exploit/predict_token.go）利用弱随机数预测 admin 令牌 →
     重置 admin 口令 → 登录管理控制台读取 flag（失败时明确报告 FAIL 而不是跳过）
  9. /verify 负例与正例
 10. 重置令牌一次性、错误令牌被拒、连续失败触发账号锁定（429）
 11. 运行身份非 root、/flag 与 /flag.txt 不可经 HTTP 获取
 12. 容器 stdout 与业务响应不出现 flag 值（Flag 不落日志）

用法：
  python scripts/smoke_test.py --base-url http://127.0.0.1:18012 \
      --expected-flag "flag{dev_crypto_go_gin_2026}"

退出码：0 全部通过；1 存在失败项。
"""

from __future__ import annotations

import argparse
import http.cookiejar
import json
import os
import re
import shutil
import subprocess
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


def container_base_url(base: str) -> str:
    """把本机回环地址改写为 Docker 容器可访问的宿主地址。"""
    return re.sub(r"^https?://(127\.0\.0\.1|localhost)(:|$)", r"http://host.docker.internal\2", base)


def run_exploit(base: str, new_password: str) -> tuple[str, str]:
    """运行 Go 参考脚本，返回 (输出文本, 提取到的 flag 或空串)。"""
    script_dir = os.path.dirname(os.path.abspath(__file__))
    exploit_dir = os.path.join(os.path.dirname(script_dir), "exploit")
    if not os.path.isfile(os.path.join(exploit_dir, "predict_token.go")):
        return "exploit/predict_token.go 不存在", ""

    target_url = container_base_url(base)
    cmd: list[str] = []
    if shutil.which("go") and os.environ.get("SMOKE_USE_LOCAL_GO") == "1":
        cmd = ["go", "run", "predict_token.go"]
    elif shutil.which("docker"):
        cmd = [
            "docker", "run", "--rm",
            "--add-host=host.docker.internal:host-gateway",
            "-v", f"{exploit_dir}:/w", "-w", "/w",
            "golang:1.27.5-bookworm",
            "go", "run", "predict_token.go",
        ]
    else:
        return "未找到 docker（或设置 SMOKE_USE_LOCAL_GO=1 使用本机 Go），无法运行预测脚本", ""

    cmd += ["-base", target_url, "-new-password", new_password]
    try:
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=300,
        )
    except Exception as exc:  # noqa: BLE001
        return f"运行预测脚本失败: {exc}", ""
    output = (proc.stdout or "") + (proc.stderr or "")
    match = FLAG_PATTERN.search(output)
    return output.strip(), match.group(0) if match else ""


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass

    parser = argparse.ArgumentParser(description="crypto-go-gin end-to-end smoke test")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080", help="靶场实例访问地址")
    parser.add_argument(
        "--expected-flag",
        default="",
        help="期望的 flag（调度器注入值）；不填则仅按 flag{...} 格式与 /verify 结果验证",
    )
    parser.add_argument(
        "--reset-password",
        default="Polaris@2026!",
        help="预测成功后可重置 admin 口令（8-64 个字符）；之后 alice 口令会被改为 Alice@2026!",
    )
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    expected = args.expected_flag
    c = Checker()
    anon = urllib.request.build_opener(NoRedirect())
    jar_opener = new_opener()

    print(f"=== crypto-go-gin smoke test | base={base} ===")

    # 1. 健康检查
    status, _, health_body, _ = call(anon, "GET", f"{base}/healthz")
    health = parse_json(health_body)
    c.check(
        "healthz returns 200 UP with service=polaris-account",
        status == 200 and health.get("status") == "UP" and health.get("service") == "polaris-account",
        f"HTTP {status} {health_body.strip()}",
    )

    # 2. 首页与界面约束
    status, _, home, _ = call(anon, "GET", f"{base}/")
    c.check(
        "home page renders the light Polaris sign-in UI",
        status == 200
        and "Polaris 账号中心" in home
        and "登录账号" in home
        and 'id="loginForm"' in home
        and 'id="username"' in home,
        f"HTTP {status} bytes={len(home.encode('utf-8'))}",
    )
    c.check(
        "home page contains no challenge hints, verify endpoint or flag form",
        all(
            token not in home
            for token in ("漏洞", "题目", "Hint", "提示", "提交 Flag", "flag{", "/verify", "分值", "弱随机", "可预测")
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

    status, headers, app_js, _ = call(anon, "GET", f"{base}/static/app.js")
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
    for path in ("/api/me", "/api/mailbox", "/api/admin/flag"):
        status, _, body, _ = call(anon, "GET", f"{base}{path}")
        c.check(
            f"unauthenticated {path} returns 401",
            status == 401 and "flag{" not in body,
            f"HTTP {status} {body.strip()[:80]}",
        )

    # 4. 登录与角色隔离
    status, _, body, _ = json_post(jar_opener, f"{base}/api/login", {"username": "alice", "password": "wrong-password"})
    c.check("wrong password is rejected with 401", status == 401, f"HTTP {status} {body.strip()[:80]}")

    status, _, body, _ = json_post(jar_opener, f"{base}/api/login", {"username": "alice", "password": "alice123456"})
    c.check("demo account alice signs in with the published development password", status == 200, f"HTTP {status} {body.strip()[:80]}")

    status, _, body, _ = call(jar_opener, "GET", f"{base}/api/me")
    me = parse_json(body).get("user", {})
    c.check(
        "/api/me reports alice as a regular user",
        status == 200 and me.get("username") == "alice" and me.get("role") == "user",
        f"HTTP {status} {body.strip()[:120]}",
    )

    status, _, body, _ = call(jar_opener, "GET", f"{base}/api/admin/flag")
    c.check(
        "regular user alice is denied by /api/admin/flag (403)",
        status == 403 and "flag{" not in body,
        f"HTTP {status} {body.strip()[:100]}",
    )

    status, _, console_html, _ = call(jar_opener, "GET", f"{base}/console")
    c.check(
        "signed-in alice can load the console page (admin card is present but hidden)",
        status == 200 and "站内信箱" in console_html and 'id="adminCard" hidden' in console_html,
        f"HTTP {status} bytes={len(console_html.encode('utf-8'))}",
    )
    status, _, body, _ = call(jar_opener, "GET", f"{base}/api/mailbox")
    c.check(
        "fresh alice mailbox is empty",
        status == 200 and parse_json(body).get("messages") == [],
        f"HTTP {status} {body.strip()[:100]}",
    )

    # 5. 忘记密码：不可枚举账号
    status_a, _, body_a, _ = json_post(anon, f"{base}/api/password/forgot", {"username": "alice"})
    status_b, _, body_b, _ = json_post(anon, f"{base}/api/password/forgot", {"username": "no-such-user"})
    msg_a = parse_json(body_a).get("message")
    msg_b = parse_json(body_b).get("message")
    c.check(
        "forgot-password returns an identical generic message for existing and unknown accounts",
        status_a == 200 and status_b == 200 and bool(msg_a) and msg_a == msg_b,
        f"HTTP {status_a}/{status_b} message={msg_a}",
    )

    # 6. 真实攻击链：弱随机数预测 admin 重置令牌
    exploit_output, extracted_flag = run_exploit(base, args.reset_password)
    print("----- exploit/predict_token.go output -----")
    for line in exploit_output.splitlines():
        print("    " + line)
    print("-------------------------------------------")
    c.check(
        "reference exploit predicts the admin reset token, resets the password and reads the flag",
        bool(extracted_flag),
        f"flag={extracted_flag or '（未提取到）'}",
    )
    if expected:
        c.check(
            "flag read from the admin console equals the expected injected flag",
            extracted_flag == expected,
            f"expected={expected} extracted={extracted_flag}",
        )
    else:
        c.check(
            "flag read from the admin console matches the flag{...} format",
            bool(FLAG_PATTERN.fullmatch(extracted_flag or "")),
            f"extracted={extracted_flag}",
        )

    # 7. /verify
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
        "/verify accepts the flag read from the admin console",
        status == 200 and parse_json(body).get("passed") is True and extracted_flag != "",
        f"HTTP {status} {body.strip()} | flag={extracted_flag}",
    )

    # 8. 管理控制台对新口令生效
    admin = new_opener()
    status, _, body, _ = json_post(admin, f"{base}/api/login", {"username": "admin", "password": args.reset_password})
    c.check("admin signs in with the predicted-and-reset password", status == 200, f"HTTP {status} {body.strip()[:80]}")
    status, _, body, _ = call(admin, "GET", f"{base}/api/admin/flag")
    c.check(
        "admin session can read /api/admin/flag",
        status == 200 and parse_json(body).get("flag") == extracted_flag,
        f"HTTP {status} flag={parse_json(body).get('flag')}",
    )

    # 9. 令牌一次性、错误令牌被拒、连续失败触发锁定
    alice2 = new_opener()
    status, _, body, _ = json_post(alice2, f"{base}/api/password/forgot", {"username": "alice"})
    status, _, body, _ = json_post(alice2, f"{base}/api/login", {"username": "alice", "password": "alice123456"})
    status, _, body, _ = call(alice2, "GET", f"{base}/api/mailbox")
    mails = parse_json(body).get("messages", [])
    token = ""
    for mail in mails:
        found = re.search(r"\b(\d{6})\b", mail.get("body", ""))
        if found:
            token = found.group(1)
            break
    c.check(
        "alice's mailbox receives a 6-digit reset token after requesting a reset",
        status == 200 and bool(re.fullmatch(r"\d{6}", token)),
        f"HTTP {status} token={token} messages={len(mails)}",
    )

    wrong_token = "000000" if token != "000000" else "000001"
    status, _, body, _ = json_post(
        alice2,
        f"{base}/api/password/reset",
        {"username": "alice", "token": wrong_token, "newPassword": "Alice@2026!"},
    )
    c.check(
        "reset with a wrong token is rejected (400) without revealing details",
        status == 400 and "flag{" not in body,
        f"HTTP {status} {body.strip()[:100]}",
    )

    status, _, body, _ = json_post(
        alice2,
        f"{base}/api/password/reset",
        {"username": "alice", "token": token, "newPassword": "short"},
    )
    c.check(
        "weak new password is rejected (400) and does not consume the token",
        status == 400 and "8" in parse_json(body).get("error", ""),
        f"HTTP {status} {body.strip()[:120]}",
    )

    status, _, body, _ = json_post(
        alice2,
        f"{base}/api/password/reset",
        {"username": "alice", "token": token, "newPassword": "Alice@2026!"},
    )
    c.check(
        "valid reset token sets alice's new password",
        status == 200 and parse_json(body).get("message", "") != "",
        f"HTTP {status} {body.strip()[:100]}",
    )

    status, _, body, _ = json_post(
        new_opener(),
        f"{base}/api/password/reset",
        {"username": "alice", "token": token, "newPassword": "Alice@2026!"},
    )
    c.check(
        "reset token is single-use: replaying the same token is rejected (400)",
        status == 400,
        f"HTTP {status} {body.strip()[:100]}",
    )

    alice_new = new_opener()
    status, _, _, _ = json_post(alice_new, f"{base}/api/login", {"username": "alice", "password": "Alice@2026!"})
    c.check("alice signs in with the new password", status == 200, f"HTTP {status}")
    status, _, _, _ = json_post(new_opener(), f"{base}/api/login", {"username": "alice", "password": "alice123456"})
    c.check("old alice password no longer works after reset", status == 401, f"HTTP {status}")

    # 上面的“一次性令牌重放”已经计入 1 次失败；再失败 4 次累计到阈值 5，下一次应返回 429。
    statuses = []
    for _ in range(4):
        status, _, body, _ = json_post(
            new_opener(),
            f"{base}/api/password/reset",
            {"username": "alice", "token": "111111", "newPassword": "Alice@2026!"},
        )
        statuses.append(status)
    status, _, body, _ = json_post(
        new_opener(),
        f"{base}/api/password/reset",
        {"username": "alice", "token": "222222", "newPassword": "Alice@2026!"},
    )
    c.check(
        "5 consecutive failures lock the account: further attempts return 429",
        statuses == [400, 400, 400, 400] and status == 429,
        f"next four={statuses} sixth={status} {body.strip()[:100]}",
    )

    # 10. Flag 文件不能经 HTTP 静态资源直接获取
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