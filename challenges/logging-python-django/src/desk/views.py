"""支持台首页、管理员应急恢复、控制台、安全日志与通关校验。"""

from __future__ import annotations

import hmac
import json

from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import redirect, render
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_safe

from . import security
from .flag import read_flag, verify_candidate
from .recovery import normalize_candidate, verify_recovery_pin

APP_NAME = "AegisDesk"
MAX_JSON_BODY_BYTES = 4096
MAX_VERIFY_BODY_BYTES = 8192

AGENT_USERNAME = "agent"
AGENT_PASSWORD = "aegis123456"
AGENT_DISPLAY_NAME = "值班专员 · 沈宁"

# 支持台待办工单（静态示例业务数据，与漏洞无关，不含任何秘密）。
TICKETS = [
    {
        "id": "TK-2041",
        "title": "VPN 客户端拨号后无法访问内网共享盘",
        "reporter": "市场部 · 王倩",
        "priority": "高",
        "status": "处理中",
        "updatedAt": "今天 09:42",
    },
    {
        "id": "TK-2042",
        "title": "财务部共享打印机显示脱机",
        "reporter": "财务部 · 周航",
        "priority": "中",
        "status": "待处理",
        "updatedAt": "今天 09:15",
    },
    {
        "id": "TK-2043",
        "title": "邮箱容量接近上限告警",
        "reporter": "研发部 · 李沐",
        "priority": "低",
        "status": "待处理",
        "updatedAt": "昨天 18:03",
    },
    {
        "id": "TK-2044",
        "title": "门禁卡权限同步延迟",
        "reporter": "行政部 · 陈可",
        "priority": "中",
        "status": "已解决",
        "updatedAt": "昨天 16:27",
    },
]


# ---------------------------------------------------------------------------
# 会话辅助
# ---------------------------------------------------------------------------
def _is_admin(request: HttpRequest) -> bool:
    return bool(request.session.get("is_admin"))


def _agent(request: HttpRequest) -> dict | None:
    info = request.session.get("agent")
    return info if isinstance(info, dict) else None


def _no_store(response: HttpResponse) -> HttpResponse:
    response["Cache-Control"] = "no-store"
    return response


def _json_error(message: str, status: int) -> JsonResponse:
    return _no_store(JsonResponse({"error": message}, status=status))


def _parse_json_body(request: HttpRequest) -> dict | None:
    """读取并解析 JSON 对象请求体；超限、非 UTF-8、非法 JSON、非对象一律返回 None。"""

    try:
        if len(request.body) > MAX_JSON_BODY_BYTES:
            return None
        payload = json.loads(request.body.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        return None
    return payload if isinstance(payload, dict) else None


# ---------------------------------------------------------------------------
# 页面路由
# ---------------------------------------------------------------------------
@require_safe
def index(request: HttpRequest) -> HttpResponse:
    """支持台首页：未登录展示登录表单，已登录展示待办工单。"""

    context = {
        "app_name": APP_NAME,
        "agent": _agent(request),
        "is_admin": _is_admin(request),
    }
    return _no_store(render(request, "desk/index.html", context))


@require_safe
def recovery_page(request: HttpRequest) -> HttpResponse:
    """管理员应急恢复页；已是管理员时直接进入控制台。"""

    if _is_admin(request):
        return redirect("/console/")
    return _no_store(render(request, "desk/recovery.html", {"app_name": APP_NAME}))


@require_safe
def console_page(request: HttpRequest) -> HttpResponse:
    """管理员控制台页面壳（数据由 JS 携会话 Cookie 调 /api/admin/flag 获取）。"""

    if not _is_admin(request):
        return redirect("/recovery/")
    context = {
        "app_name": APP_NAME,
        "admin_name": request.session.get("admin_name", "admin"),
    }
    return _no_store(render(request, "desk/console.html", context))


@require_safe
def audit_page(request: HttpRequest) -> HttpResponse:
    """安全日志与告警页：展示已写入安全日志的审计事件与告警。"""

    if not _is_admin(request):
        return redirect("/recovery/")
    context = {"app_name": APP_NAME}
    context.update(security.snapshot())
    return _no_store(render(request, "desk/audit.html", context))


# ---------------------------------------------------------------------------
# 认证接口
# ---------------------------------------------------------------------------
@csrf_exempt
def api_login(request: HttpRequest) -> JsonResponse:
    if request.method != "POST":
        response = JsonResponse({"error": "仅支持 POST 请求。"}, status=405)
        response["Allow"] = "POST"
        return _no_store(response)

    payload = _parse_json_body(request)
    if payload is None:
        return _json_error("请求格式不正确。", 400)
    username = payload.get("username")
    password = payload.get("password")
    if not isinstance(username, str) or not isinstance(password, str):
        return _json_error("请输入账号和密码。", 400)

    username_ok = hmac.compare_digest(
        username.strip().encode("utf-8"), AGENT_USERNAME.encode("utf-8")
    )
    password_ok = hmac.compare_digest(
        password.encode("utf-8"), AGENT_PASSWORD.encode("utf-8")
    )
    if not (username_ok and password_ok):
        # 登录失败同样没有写入安全日志（审计埋点只覆盖成功路径，见 README 第六节）。
        return _json_error("账号或密码不正确。", 401)

    agent = {"username": AGENT_USERNAME, "displayName": AGENT_DISPLAY_NAME}
    request.session["agent"] = agent
    security.record_success(
        "AGENT_LOGIN",
        AGENT_USERNAME,
        "支持专员登录支持台",
        security.client_key(request),
    )
    return _no_store(JsonResponse({"ok": True, "agent": agent}))


@csrf_exempt
def api_logout(request: HttpRequest) -> JsonResponse:
    if request.method != "POST":
        response = JsonResponse({"error": "仅支持 POST 请求。"}, status=405)
        response["Allow"] = "POST"
        return _no_store(response)
    request.session.flush()
    return _no_store(JsonResponse({"ok": True}))


@require_safe
def api_me(request: HttpRequest) -> JsonResponse:
    agent = _agent(request)
    is_admin = _is_admin(request)
    return _no_store(
        JsonResponse(
            {
                "authenticated": bool(agent) or is_admin,
                "agent": agent,
                "admin": is_admin,
            }
        )
    )


@require_safe
def api_tickets(request: HttpRequest) -> JsonResponse:
    if not (_agent(request) or _is_admin(request)):
        return _json_error("请先登录支持台。", 401)
    return _no_store(JsonResponse({"tickets": TICKETS}))


# ---------------------------------------------------------------------------
# 管理员应急恢复
# ---------------------------------------------------------------------------
@csrf_exempt
def api_recovery(request: HttpRequest) -> JsonResponse:
    """校验 4 位应急恢复 PIN；成功后签发管理员会话。

    ⚠ 故意保留的漏洞（A09:2025 / CWE-778）：
      PIN 校验失败的分支直接返回“恢复 PIN 不正确。”，没有调用
      ``security.record_failure(source)``，不写审计事件、不累计失败次数、不锁定、不告警。
      因此 ``security.is_locked()`` 恒为 False，攻击者可以无限次枚举 0000–9999，
      安全日志页（/audit/）也不会留下任何痕迹。
    """

    if request.method != "POST":
        response = JsonResponse({"ok": False, "message": "仅支持 POST 请求。"}, status=405)
        response["Allow"] = "POST"
        return _no_store(response)

    payload = _parse_json_body(request)
    if payload is None:
        return _no_store(JsonResponse({"ok": False, "message": "请求格式不正确。"}, status=400))

    source = security.client_key(request)

    # 策略上已接入锁定检查：但失败从未被记录，所以这里永远不会命中。
    if security.is_locked(source):
        return _no_store(
            JsonResponse(
                {
                    "ok": False,
                    "message": f"尝试次数过多，请 {security.lock_remaining_seconds(source) // 60 + 1} 分钟后再试。",
                },
                status=429,
            )
        )

    pin = payload.get("pin")
    if normalize_candidate(pin) is None:
        return _no_store(
            JsonResponse({"ok": False, "message": "请输入 4 位数字恢复 PIN。"}, status=400)
        )

    if not verify_recovery_pin(pin):
        # ⚠ 漏洞点：失败分支在此直接 return —— 未调用 security.record_failure(source)，
        #   没有审计事件、没有告警、没有锁定。
        return _no_store(JsonResponse({"ok": False, "message": "恢复 PIN 不正确。"}))

    # 只有成功路径才进入审计与告警体系（记录一条成功事件）。
    security.record_success(
        "RECOVERY_SUCCESS",
        "admin",
        "管理员应急恢复成功，签发管理员会话",
        source,
    )
    request.session["is_admin"] = True
    request.session["admin_name"] = "admin"
    return _no_store(JsonResponse({"ok": True, "redirect": "/console/"}))


@require_safe
def api_admin_flag(request: HttpRequest) -> JsonResponse:
    if not _is_admin(request):
        return _json_error("仅管理员可访问管理控制台。", 403)
    flag = read_flag()
    if flag is None:
        return _json_error("实例 Flag 尚未就绪。", 503)
    return _no_store(JsonResponse({"flag": flag}))


# ---------------------------------------------------------------------------
# 健康检查 / 通关校验
# ---------------------------------------------------------------------------
@require_safe
def healthz(request: HttpRequest) -> JsonResponse:
    return _no_store(JsonResponse({"status": "UP", "app": APP_NAME}))


@csrf_exempt
def verify(request: HttpRequest) -> JsonResponse:
    if request.method != "POST":
        response = JsonResponse({"passed": False}, status=405)
        response["Allow"] = "POST"
        response["Cache-Control"] = "no-store"
        return response

    if len(request.body) > MAX_VERIFY_BODY_BYTES:
        return _no_store(JsonResponse({"passed": False}))

    try:
        payload = json.loads(request.body.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        payload = None

    candidate = payload.get("flag") if isinstance(payload, dict) else None
    passed = verify_candidate(candidate)
    if passed is None:
        response = JsonResponse({"passed": False}, status=503)
    else:
        response = JsonResponse({"passed": bool(passed)})
    response["Cache-Control"] = "no-store"
    return response