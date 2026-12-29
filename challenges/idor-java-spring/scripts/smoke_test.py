#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
CNS-A 靶场场景 7（idor-java-spring）端到端冒烟测试。

仅依赖 Python 3 标准库，使用真实的表单登录、JSESSIONID CookieJar 与受保护会话请求，覆盖：
  1. /healthz 健康检查且不泄露 Flag；
  2. 浅色「云订单中心」登录页、样式、脚本与 favicon 可访问，不含题面/Hint/Flag 等收敛信息；
  3. 未登录时订单 API 返回 401，订单页重定向到登录页，私有文件与框架端点不可直接访问；
  4. 错误密码、SQL 注入式用户名均不能登录；正确凭据通过 BCrypt 校验并下发真实会话 Cookie；
  5. 登录后 /api/me、订单列表只返回 Alice 自己的 2 笔订单，列表不含备注字段；
  6. 订单详情正常功能：Alice 可读取自己的订单 1001；
  7. 核心 IDOR：Alice 会话修改路径为 /api/orders/1003，读取 Bob 的订单与备注中的运行时 Flag；
  8. 还可读取 Bob 的另一笔订单 1004（无 Flag）；非法编号/不存在编号返回 400/404，不泄露信息；
  9. /verify 对错误、缺失、空值、空白、非字符串、畸形 JSON、缺失请求体均返回 passed=false，
     对 IDOR 提取到的 Flag 返回 passed=true，且响应始终只有 passed 布尔字段、不回显 Flag；
 10. Flag 不出现在首页、静态资源、健康检查、登录页、订单页、订单列表、本人订单、错误响应等公共面；
 11. 漏洞利用后健康检查与主业务仍可用；登出后旧会话立即失效，无法再访问订单 API/页面。

用法：
  python scripts/smoke_test.py \\
      --base-url http://127.0.0.1:8080 \\
      --expected-flag "flag{dev_idor_java_spring_2026}"

退出码：0 全部通过；1 存在失败项。
"""

from __future__ import annotations

import argparse
import http.cookiejar
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

FLAG_PATTERN = re.compile(r"flag\{[^}\r\n]+\}")
FORM_HEADERS = {
    "Content-Type": "application/x-www-form-urlencoded",
    "Accept": "text/html,application/xhtml+xml",
}
JSON_HEADERS = {
    "Content-Type": "application/json; charset=utf-8",
    "Accept": "application/json",
}
# 正常业务页面/静态资源中不应出现的题面、Hint、实现提示或目标数据标识。
UI_FORBIDDEN_TOKENS = (
    "IDOR", "idor", "越权", "漏洞", "flag{", "Flag", "FLAG",
    "题目", "Hint", "提示", "分值", "答案", "提交",
    "bob", "Bob", "1003", "周明远", "上海澄星",
)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """禁止自动跟随 3xx，便于检查真实重定向语义。"""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


def make_opener(
    jar: http.cookiejar.CookieJar | None = None, follow_redirects: bool = True
) -> urllib.request.OpenerDirector:
    handlers: list[Any] = []
    if jar is not None:
        handlers.append(urllib.request.HTTPCookieProcessor(jar))
    if not follow_redirects:
        handlers.append(NoRedirect())
    return urllib.request.build_opener(*handlers)


def call(
    opener: urllib.request.OpenerDirector,
    method: str,
    url: str,
    data: bytes | None = None,
    headers: dict[str, str] | None = None,
    timeout: float = 20.0,
) -> tuple[int, dict[str, str], str, str]:
    """返回 (status, lower-case headers, body_text, final_url)；4xx/5xx 不抛异常。"""
    req = urllib.request.Request(url, data=data, method=method, headers=headers or {})
    try:
        with opener.open(req, timeout=timeout) as resp:
            resp_headers = {k.lower(): v for k, v in resp.headers.items()}
            body = resp.read().decode("utf-8", errors="replace")
            return resp.status, resp_headers, body, resp.geturl()
    except urllib.error.HTTPError as err:
        resp_headers = {k.lower(): v for k, v in err.headers.items()} if err.headers else {}
        body = err.read().decode("utf-8", errors="replace") if err.fp else ""
        return err.code, resp_headers, body, err.geturl()


def form_post(
    opener: urllib.request.OpenerDirector, url: str, fields: dict[str, str]
) -> tuple[int, dict[str, str], str, str]:
    data = urllib.parse.urlencode(fields).encode("utf-8")
    return call(opener, "POST", url, data=data, headers=FORM_HEADERS)


def json_post(
    opener: urllib.request.OpenerDirector, url: str, payload: Any
) -> tuple[int, dict[str, str], str, str]:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    return call(opener, "POST", url, data=data, headers=JSON_HEADERS)


def raw_json_post(
    opener: urllib.request.OpenerDirector, url: str, raw_body: str | None
) -> tuple[int, dict[str, str], str, str]:
    data = None if raw_body is None else raw_body.encode("utf-8")
    return call(opener, "POST", url, data=data, headers=JSON_HEADERS)


def parse_json(body: str) -> dict[str, Any]:
    try:
        value = json.loads(body)
        return value if isinstance(value, dict) else {}
    except (ValueError, TypeError):
        return {}


def passed_only(body: str, expected: bool) -> bool:
    """校验响应严格为 {"passed": <bool>}，不接受额外字段或非布尔值。"""
    payload = parse_json(body)
    return (
        set(payload.keys()) == {"passed"}
        and isinstance(payload.get("passed"), bool)
        and payload.get("passed") is expected
    )


def location_matches(headers: dict[str, str], path: str, query: str = "") -> bool:
    location = headers.get("location", "")
    parts = urllib.parse.urlsplit(location)
    return parts.path == path and parts.query == query


def has_no_public_flag(text: str, extracted: str, expected_flag: str = "") -> bool:
    if FLAG_PATTERN.search(text) is not None:
        return False
    if extracted and extracted in text:
        return False
    if expected_flag and expected_flag in text:
        return False
    return True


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

    parser = argparse.ArgumentParser(description="idor-java-spring end-to-end smoke test")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080", help="靶场实例访问地址")
    parser.add_argument(
        "--expected-flag",
        default="",
        help="可选：期望的 flag（调度器注入值）；不填则仅校验能从 IDOR 响应中提取 flag 并通过 /verify",
    )
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    expected_flag = args.expected_flag.strip()
    c = Checker()

    # 不保存 Cookie、不跟随重定向的匿名客户端，用于权限/重定向检查。
    anon = make_opener(None, follow_redirects=False)
    # 不保存 Cookie、可跟随重定向的匿名客户端，用于 /verify 等无会话接口。
    verify_client = make_opener(None, follow_redirects=True)

    print(f"=== idor-java-spring smoke test | base={base} ===")
    print(f"[INFO] expected flag check: {'enabled' if expected_flag else 'disabled'}")

    # ---------------------------------------------------------------- 1. 健康检查
    status, headers, health_body, _ = call(anon, "GET", f"{base}/healthz")
    health = parse_json(health_body)
    c.check(
        "healthz returns 200 UP with embedded H2 available",
        status == 200
        and health.get("status") == "UP"
        and health.get("db") == "UP"
        and "application/json" in headers.get("content-type", ""),
        f"HTTP {status} {health_body.strip()[:160]}",
    )
    c.check(
        "healthz leaks neither a flag pattern nor the expected flag",
        FLAG_PATTERN.search(health_body) is None
        and (not expected_flag or expected_flag not in health_body),
        f"HTTP {status} bytes={len(health_body.encode('utf-8'))}",
    )

    # ---------------------------------------------------------------- 2. 登录页与静态资源
    status, headers, login_html, _ = call(anon, "GET", f"{base}/")
    c.check(
        "home is the light cloud order center login page with demo account",
        status == 200
        and "text/html" in headers.get("content-type", "")
        and "<title>登录 · 云订单中心</title>" in login_html
        and 'id="login-form"' in login_html
        and 'action="/login"' in login_html
        and 'name="username"' in login_html
        and 'name="password"' in login_html
        and "alice" in login_html
        and "alice123" in login_html
        and 'href="/style.css"' in login_html
        and 'src="/app.js"' in login_html,
        f"HTTP {status} bytes={len(login_html.encode('utf-8'))}",
    )
    c.check(
        "login page hides challenge hints, target identifiers and flag material",
        has_no_public_flag(login_html, "", expected_flag)
        and all(token not in login_html for token in UI_FORBIDDEN_TOKENS),
        "no hint/implementation words, bob, 1003, or flag in HTML",
    )

    status_css, headers_css, style_css, _ = call(anon, "GET", f"{base}/style.css")
    status_js, headers_js, app_js, _ = call(anon, "GET", f"{base}/app.js")
    c.check(
        "style.css loads and contains the light blue card layout",
        status_css == 200
        and "text/css" in headers_css.get("content-type", "")
        and ".login-layout" in style_css
        and ".orders-table" in style_css
        and "--primary: #2563eb" in style_css
        and has_no_public_flag(style_css, "", expected_flag),
        f"HTTP {status_css} bytes={len(style_css.encode('utf-8'))}",
    )
    c.check(
        "app.js loads and contains session-aware order and detail logic",
        status_js == 200
        and "javascript" in headers_js.get("content-type", "")
        and "initOrdersPage" in app_js
        and "fetchJson" in app_js
        and "/api/orders" in app_js
        and "openDetail" in app_js
        and has_no_public_flag(app_js, "", expected_flag)
        and all(token not in app_js for token in UI_FORBIDDEN_TOKENS),
        f"HTTP {status_js} bytes={len(app_js.encode('utf-8'))}",
    )
    status_favicon, _, favicon_body, _ = call(anon, "GET", f"{base}/favicon.svg")
    c.check(
        "favicon asset is reachable and valid SVG",
        status_favicon == 200 and favicon_body.lstrip().startswith("<svg") and "viewBox=\"0 0 64 64\"" in favicon_body,
        f"HTTP {status_favicon} bytes={len(favicon_body.encode('utf-8'))}",
    )

    # ---------------------------------------------------------------- 3. 未认证访问控制
    status, headers, unauth_list_body, _ = call(anon, "GET", f"{base}/api/orders")
    unauth_list = parse_json(unauth_list_body)
    c.check(
        "unauthenticated GET /api/orders is rejected with 401 JSON",
        status == 401
        and "application/json" in headers.get("content-type", "")
        and "error" in unauth_list
        and "orders" not in unauth_list
        and has_no_public_flag(unauth_list_body, "", expected_flag),
        f"HTTP {status} {unauth_list_body.strip()[:160]}",
    )

    status, headers, unauth_detail_body, _ = call(anon, "GET", f"{base}/api/orders/1003")
    unauth_detail = parse_json(unauth_detail_body)
    c.check(
        "unauthenticated GET /api/orders/1003 is rejected with 401 and no order data",
        status == 401
        and "application/json" in headers.get("content-type", "")
        and "error" in unauth_detail
        and "remark" not in unauth_detail
        and has_no_public_flag(unauth_detail_body, "", expected_flag),
        f"HTTP {status} {unauth_detail_body.strip()[:160]}",
    )

    status, headers, unauth_orders_body, _ = call(anon, "GET", f"{base}/orders")
    c.check(
        "unauthenticated GET /orders redirects to login and never renders orders",
        status == 302
        and location_matches(headers, "/", "error=login_required")
        and "我的订单" not in unauth_orders_body
        and has_no_public_flag(unauth_orders_body, "", expected_flag),
        f"HTTP {status} location={headers.get('location', '')}",
    )

    status, headers, unauth_me_body, _ = call(anon, "GET", f"{base}/api/me")
    c.check(
        "unauthenticated GET /api/me is rejected with 401",
        status == 401
        and "error" in parse_json(unauth_me_body)
        and has_no_public_flag(unauth_me_body, "", expected_flag),
        f"HTTP {status} {unauth_me_body.strip()[:160]}",
    )

    private_paths = ("/flag", "/flag.txt", "/app/flag", "/orders.html", "/login.html", "/h2-console", "/actuator/env")
    private_probe_bodies: list[str] = []
    private_ok = True
    private_summary: list[str] = []
    for path in private_paths:
        p_status, _, p_body, _ = call(anon, "GET", f"{base}{path}")
        private_probe_bodies.append(p_body)
        private_summary.append(f"{path}={p_status}")
        if p_status < 400 or not has_no_public_flag(p_body, "", expected_flag):
            private_ok = False
    c.check(
        "private flag paths, raw HTML templates and framework endpoints are not exposed",
        private_ok,
        ", ".join(private_summary),
    )

    # ---------------------------------------------------------------- 4. 登录失败与认证安全
    failed_jar = http.cookiejar.CookieJar()
    failed_client = make_opener(failed_jar, follow_redirects=False)
    status, headers, _, _ = form_post(
        failed_client, f"{base}/login", {"username": "alice", "password": "definitely-wrong-password"}
    )
    c.check(
        "wrong password is rejected with 302 to the login error page",
        status == 302 and location_matches(headers, "/", "error=1"),
        f"HTTP {status} location={headers.get('location', '')}",
    )
    status_after_bad, _, _, _ = call(failed_client, "GET", f"{base}/api/orders")
    c.check(
        "failed password login does not establish an authenticated session",
        status_after_bad == 401,
        f"subsequent GET /api/orders -> HTTP {status_after_bad}",
    )

    injection_jar = http.cookiejar.CookieJar()
    injection_client = make_opener(injection_jar, follow_redirects=False)
    status, headers, _, _ = form_post(
        injection_client,
        f"{base}/login",
        {"username": "alice' OR '1'='1", "password": "whatever"},
    )
    injection_api_status, _, _, _ = call(injection_client, "GET", f"{base}/api/orders")
    c.check(
        "SQL-injection-style username cannot bypass form login",
        status == 302
        and location_matches(headers, "/", "error=1")
        and injection_api_status == 401,
        f"login HTTP {status}, subsequent /api/orders HTTP {injection_api_status}",
    )

    # 单独验证 302 目标与 Cookie 属性（不打印 Cookie 值）。
    probe_jar = http.cookiejar.CookieJar()
    probe_client = make_opener(probe_jar, follow_redirects=False)
    status, headers, _, _ = form_post(
        probe_client, f"{base}/login", {"username": "alice", "password": "alice123"}
    )
    set_cookie = headers.get("set-cookie", "")
    set_cookie_lower = set_cookie.lower()
    cookie_attrs = []
    if "httponly" in set_cookie_lower:
        cookie_attrs.append("HttpOnly")
    if "samesite=lax" in set_cookie_lower:
        cookie_attrs.append("SameSite=Lax")
    c.check(
        "valid login redirects to /orders and issues an HttpOnly SameSite=Lax session cookie",
        status == 302
        and location_matches(headers, "/orders")
        and "jsessionid=" in set_cookie_lower
        and "httponly" in set_cookie_lower
        and "samesite=lax" in set_cookie_lower,
        f"HTTP {status} location={headers.get('location', '')} cookie={','.join(cookie_attrs) or 'missing attrs'}",
    )
    # 清理探针会话，避免无意义地多占一个服务端 session。
    call(probe_client, "POST", f"{base}/logout", data=b"", headers=FORM_HEADERS)

    # 主测试会话：真实表单 POST + 302 跟随 + CookieJar（JSESSIONID）。
    jar = http.cookiejar.CookieJar()
    browser = make_opener(jar, follow_redirects=True)
    status, headers, login_follow_body, final_url = form_post(
        browser, f"{base}/login", {"username": "alice", "password": "alice123"}
    )
    cookie_names = {cookie.name for cookie in jar}
    c.check(
        "demo account alice/alice123 logs in through the real form and keeps a JSESSIONID session",
        status == 200
        and final_url.endswith("/orders")
        and "我的订单" in login_follow_body
        and "JSESSIONID" in cookie_names,
        f"final HTTP {status} url={final_url} cookies={','.join(sorted(cookie_names)) or 'none'}",
    )

    # ---------------------------------------------------------------- 5. 正常业务功能
    status, headers, me_body, _ = call(browser, "GET", f"{base}/api/me")
    me = parse_json(me_body)
    c.check(
        "authenticated /api/me identifies Alice with no sensitive fields",
        status == 200
        and "application/json" in headers.get("content-type", "")
        and me.get("id") == 1
        and me.get("username") == "alice"
        and me.get("displayName") == "林晓雨"
        and me.get("role") == "USER"
        and "password" not in me_body.lower()
        and has_no_public_flag(me_body, "", expected_flag),
        f"HTTP {status} id={me.get('id')} username={me.get('username')} displayName={me.get('displayName')}",
    )

    status, headers, orders_page_body, _ = call(browser, "GET", f"{base}/orders")
    c.check(
        "authenticated /orders renders the light orders page with localized user data hooks",
        status == 200
        and "<title>我的订单 · 云订单中心</title>" in orders_page_body
        and 'data-page="orders"' in orders_page_body
        and 'id="orders-tbody"' in orders_page_body
        and 'id="detail-overlay"' in orders_page_body
        and "/app.js" in orders_page_body
        and "no-store" in headers.get("cache-control", ""),
        f"HTTP {status} bytes={len(orders_page_body.encode('utf-8'))}",
    )
    c.check(
        "orders page hides challenge hints, target identifiers and flag material",
        has_no_public_flag(orders_page_body, "", expected_flag)
        and all(token not in orders_page_body for token in UI_FORBIDDEN_TOKENS),
        "no hint/implementation words, bob, 1003, or flag in orders HTML",
    )

    status, headers, list_body, _ = call(browser, "GET", f"{base}/api/orders")
    list_payload = parse_json(list_body)
    orders = list_payload.get("orders") if isinstance(list_payload.get("orders"), list) else []
    order_ids = sorted(order.get("id") for order in orders if isinstance(order, dict) and isinstance(order.get("id"), int))
    c.check(
        "GET /api/orders returns only Alice's two seeded orders",
        status == 200
        and "application/json" in headers.get("content-type", "")
        and list_payload.get("count") == 2
        and order_ids == [1001, 1002],
        f"HTTP {status} count={list_payload.get('count')} ids={order_ids}",
    )
    c.check(
        "order list omits private remark fields and contains no flag",
        len(orders) == 2
        and all("remark" not in order and "note" not in order for order in orders if isinstance(order, dict))
        and has_no_public_flag(list_body, "", expected_flag),
        "all rows have no remark/note key; no flag pattern in response",
    )

    status, headers, own_detail_body, _ = call(browser, "GET", f"{base}/api/orders/1001")
    own_detail = parse_json(own_detail_body)
    c.check(
        "Alice can open her own order detail (normal read-only business flow)",
        status == 200
        and own_detail.get("id") == 1001
        and own_detail.get("orderNo") == "YD-2026-1001"
        and own_detail.get("customerName") == "林晓雨"
        and isinstance(own_detail.get("remark"), str)
        and len(own_detail.get("remark", "")) > 0
        and has_no_public_flag(own_detail_body, "", expected_flag),
        f"HTTP {status} id={own_detail.get('id')} orderNo={own_detail.get('orderNo')}",
    )

    # ---------------------------------------------------------------- 6. 核心 IDOR 漏洞链
    status, headers, bob_detail_body, _ = call(browser, "GET", f"{base}/api/orders/1003")
    bob_detail = parse_json(bob_detail_body)
    c.check(
        "IDOR: Alice's authenticated session reads Bob's order 1003 via the detail API",
        status == 200
        and bob_detail.get("id") == 1003
        and bob_detail.get("orderNo") == "YD-2026-1003"
        and bob_detail.get("customerName") == "周明远"
        and bob_detail.get("customerCompany") == "上海澄星贸易有限公司"
        and isinstance(bob_detail.get("remark"), str)
        and "remark" in bob_detail,
        f"HTTP {status} id={bob_detail.get('id')} orderNo={bob_detail.get('orderNo')} customer={bob_detail.get('customerName')}",
    )

    bob_remark = str(bob_detail.get("remark", ""))
    regex_match = FLAG_PATTERN.search(bob_remark)
    extracted_flag = regex_match.group(0) if regex_match else ""
    if expected_flag and expected_flag in bob_remark:
        extracted_flag = expected_flag
    c.check(
        "IDOR response exposes the runtime flag inside Bob's private remark",
        bool(extracted_flag) and extracted_flag in bob_remark,
        f"extracted={extracted_flag or '(none)'}",
    )
    if expected_flag:
        c.check(
            "flag extracted via IDOR equals the injected expected flag",
            extracted_flag == expected_flag,
            f"expected={expected_flag} extracted={extracted_flag or '(none)'}",
        )

    status, _, other_bob_body, _ = call(browser, "GET", f"{base}/api/orders/1004")
    other_bob = parse_json(other_bob_body)
    c.check(
        "Alice can also enumerate Bob's other order 1004, which carries no flag",
        status == 200
        and other_bob.get("id") == 1004
        and other_bob.get("customerName") == "周明远"
        and bool(other_bob.get("remark"))
        and FLAG_PATTERN.search(other_bob_body) is None
        and (not expected_flag or expected_flag not in other_bob_body),
        f"HTTP {status} id={other_bob.get('id')} orderNo={other_bob.get('orderNo')}",
    )

    status, headers, bad_id_body, _ = call(browser, "GET", f"{base}/api/orders/not-a-number")
    c.check(
        "non-numeric order id is rejected with 400 JSON and no data leak",
        status == 400
        and "application/json" in headers.get("content-type", "")
        and "error" in parse_json(bad_id_body)
        and has_no_public_flag(bad_id_body, "", expected_flag),
        f"HTTP {status} {bad_id_body.strip()[:140]}",
    )

    status, headers, missing_id_body, _ = call(browser, "GET", f"{base}/api/orders/999999")
    c.check(
        "unknown order id is rejected with 404 JSON and no data leak",
        status == 404
        and "application/json" in headers.get("content-type", "")
        and "error" in parse_json(missing_id_body)
        and has_no_public_flag(missing_id_body, "", expected_flag),
        f"HTTP {status} {missing_id_body.strip()[:140]}",
    )

    # ---------------------------------------------------------------- 7. /verify 仅返回布尔
    negative_bodies: list[str] = []
    status, _, body, _ = json_post(verify_client, f"{base}/verify", {"flag": "flag{this-is-definitely-not-the-flag}"})
    negative_bodies.append(body)
    c.check(
        "/verify rejects a wrong flag with exactly {passed:false}",
        status == 200 and passed_only(body, False),
        f"HTTP {status} {body.strip()}",
    )

    missing_status, _, missing_body, _ = json_post(verify_client, f"{base}/verify", {"not_flag": "x"})
    negative_bodies.append(missing_body)
    blank_ok = True
    blank_bodies: list[str] = []
    for raw in ('{"flag":""}', '{"flag":"   "}'):
        b_status, _, b_body, _ = raw_json_post(verify_client, f"{base}/verify", raw)
        blank_bodies.append(b_body)
        negative_bodies.append(b_body)
        if b_status != 200 or not passed_only(b_body, False):
            blank_ok = False
    c.check(
        "/verify treats missing, empty and whitespace-only flag values as not passed",
        missing_status == 200 and passed_only(missing_body, False) and blank_ok,
        f"missing={missing_body.strip()} empty/blank={','.join(item.strip() for item in blank_bodies)}",
    )

    non_string_ok = True
    non_string_bodies: list[str] = []
    for payload in ({"flag": 12345}, {"flag": True}, {"flag": None}, {"flag": ["x"]}, {"flag": {"value": "x"}}):
        ns_status, _, ns_body, _ = raw_json_post(verify_client, f"{base}/verify", json.dumps(payload))
        non_string_bodies.append(ns_body)
        negative_bodies.append(ns_body)
        if ns_status != 200 or not passed_only(ns_body, False):
            non_string_ok = False
    c.check(
        "/verify treats numeric, boolean, null, array and object flag values as not passed",
        non_string_ok,
        f"responses={','.join(item.strip() for item in non_string_bodies)}",
    )

    malformed_status, _, malformed_body, _ = raw_json_post(verify_client, f"{base}/verify", '{"flag": "unterminated')
    no_body_status, _, no_body_body, _ = raw_json_post(verify_client, f"{base}/verify", None)
    negative_bodies.extend([malformed_body, no_body_body])
    c.check(
        "/verify treats malformed JSON and a missing request body as not passed",
        malformed_status == 200
        and passed_only(malformed_body, False)
        and no_body_status == 200
        and passed_only(no_body_body, False),
        f"malformed HTTP {malformed_status} {malformed_body.strip()}; missing-body HTTP {no_body_status} {no_body_body.strip()}",
    )

    status, headers, correct_body, _ = json_post(verify_client, f"{base}/verify", {"flag": extracted_flag})
    c.check(
        "/verify accepts the flag extracted via IDOR, returns only a boolean and never echoes it",
        status == 200
        and "application/json" in headers.get("content-type", "")
        and passed_only(correct_body, True)
        and bool(extracted_flag)
        and extracted_flag not in correct_body
        and (not expected_flag or expected_flag not in correct_body),
        f"HTTP {status} {correct_body.strip()}",
    )

    status, _, get_verify_body, _ = call(anon, "GET", f"{base}/verify")
    c.check(
        "GET /verify is not a flag oracle (405) and contains no flag material",
        status == 405 and has_no_public_flag(get_verify_body, extracted_flag, expected_flag),
        f"HTTP {status}",
    )

    # ---------------------------------------------------------------- 8. 漏洞利用后主流程与公共面不泄露
    status, _, health_after_body, _ = call(anon, "GET", f"{base}/healthz")
    c.check(
        "healthz remains UP after the IDOR exploit and /verify checks",
        status == 200
        and parse_json(health_after_body).get("status") == "UP"
        and has_no_public_flag(health_after_body, extracted_flag, expected_flag),
        f"HTTP {status} {health_after_body.strip()[:120]}",
    )

    status_after, _, list_after_body, _ = call(browser, "GET", f"{base}/api/orders")
    list_after = parse_json(list_after_body)
    status_detail_after, _, own_after_body, _ = call(browser, "GET", f"{base}/api/orders/1001")
    after_ids = sorted(
        order.get("id") for order in list_after.get("orders", []) if isinstance(order, dict) and isinstance(order.get("id"), int)
    )
    c.check(
        "main order flow still works after exploitation (list + own detail)",
        status_after == 200
        and list_after.get("count") == 2
        and after_ids == [1001, 1002]
        and status_detail_after == 200
        and parse_json(own_after_body).get("id") == 1001
        and has_no_public_flag(list_after_body, extracted_flag, expected_flag)
        and has_no_public_flag(own_after_body, extracted_flag, expected_flag),
        f"list HTTP {status_after} ids={after_ids}; own detail HTTP {status_detail_after}",
    )

    leak_surfaces: list[tuple[str, str]] = [
        ("GET / (login page)", login_html),
        ("GET /style.css", style_css),
        ("GET /app.js", app_js),
        ("GET /favicon.svg", favicon_body),
        ("GET /healthz (before exploit)", health_body),
        ("GET /api/orders (unauthenticated)", unauth_list_body),
        ("GET /api/orders/1003 (unauthenticated)", unauth_detail_body),
        ("GET /api/me (unauthenticated)", unauth_me_body),
        ("GET /orders (unauthenticated redirect)", unauth_orders_body),
        ("direct private-path probes", "\n".join(private_probe_bodies)),
        ("GET /orders (Alice)", orders_page_body),
        ("GET /api/me (Alice)", me_body),
        ("GET /api/orders (Alice list)", list_body),
        ("GET /api/orders/1001 (Alice own detail)", own_detail_body),
        ("POST /verify negative responses", "\n".join(negative_bodies)),
        ("GET /verify (405 response)", get_verify_body),
        ("GET /healthz (after exploit)", health_after_body),
        ("GET /api/orders (after exploit)", list_after_body),
        ("GET /api/orders/1001 (after exploit)", own_after_body),
    ]
    c.check(
        "public pages, static assets, health, order list/own detail and error responses expose no flag",
        bool(extracted_flag)
        and all(has_no_public_flag(text, extracted_flag, "") for _, text in leak_surfaces),
        f"checked {len(leak_surfaces)} surfaces and {len(private_paths)} private paths; no flag pattern/substring",
    )
    if expected_flag:
        c.check(
            "the expected injected flag is absent from all public surfaces",
            all(expected_flag not in text for _, text in leak_surfaces),
            "checked 19 public surfaces",
        )

    # ---------------------------------------------------------------- 9. 登出与会话失效
    main_no_follow = make_opener(jar, follow_redirects=False)
    status, headers, logout_body, _ = call(
        main_no_follow, "POST", f"{base}/logout", data=b"", headers=FORM_HEADERS
    )
    c.check(
        "POST /logout destroys the session and redirects to the logged-out notice",
        status == 302
        and location_matches(headers, "/", "error=loggedout")
        and has_no_public_flag(logout_body, extracted_flag, expected_flag),
        f"HTTP {status} location={headers.get('location', '')}",
    )

    status, headers, api_after_logout_body, _ = call(main_no_follow, "GET", f"{base}/api/orders")
    c.check(
        "old JSESSIONID can no longer access the order API after logout",
        status == 401
        and "error" in parse_json(api_after_logout_body)
        and has_no_public_flag(api_after_logout_body, extracted_flag, expected_flag),
        f"HTTP {status} {api_after_logout_body.strip()[:140]}",
    )

    status, headers, page_after_logout_body, _ = call(main_no_follow, "GET", f"{base}/orders")
    c.check(
        "old JSESSIONID can no longer access the orders page after logout",
        status == 302
        and location_matches(headers, "/", "error=login_required")
        and has_no_public_flag(page_after_logout_body, extracted_flag, expected_flag),
        f"HTTP {status} location={headers.get('location', '')}",
    )

    # 把登出相关响应也纳入公共面检查（在输出前完成最终交叉检查）。
    extra_surfaces = [
        ("POST /logout response", logout_body),
        ("GET /api/orders (after logout)", api_after_logout_body),
        ("GET /orders (after logout)", page_after_logout_body),
    ]
    c.check(
        "logout and post-logout error responses also contain no flag material",
        all(has_no_public_flag(text, extracted_flag, expected_flag) for _, text in extra_surfaces),
        "checked 3 post-logout surfaces",
    )

    total = c.passed + c.failed
    print(f"=== RESULT: {c.passed}/{total} checks passed, {c.failed} failed ===")
    return 0 if c.failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
