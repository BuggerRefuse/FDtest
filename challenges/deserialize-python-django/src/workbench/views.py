"""HTTP views for the personal workbench preference-migration exercise."""
from __future__ import annotations

import base64
import hmac
import json
import math
from pathlib import Path
from typing import Any

from django.core.exceptions import RequestDataTooBig
from django.http import HttpRequest, HttpResponse, JsonResponse
from django.shortcuts import render
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_GET, require_POST

from .preferences import (
    OPTIONS,
    PreferenceError,
    default_preferences,
    export_preferences,
    import_preferences,
)

# The entrypoint writes the runtime flag here from the FLAG environment variable.
# This file lives outside any static/template directory and is never rendered.
FLAG_PATH = Path("/app/flag")


class Utf8JsonResponse(JsonResponse):
    """JSON response that keeps Chinese text readable instead of \\uXXXX escapes."""

    def __init__(self, data: Any, **kwargs: Any) -> None:
        kwargs.setdefault("json_dumps_params", {"ensure_ascii": False})
        super().__init__(data, **kwargs)


def _read_json_object(request: HttpRequest) -> dict[str, Any]:
    """Parse the request body as a JSON object; an empty body means ``{}``."""
    body = request.body
    if not body:
        return {}
    payload = json.loads(body.decode("utf-8"))
    if not isinstance(payload, dict):
        raise ValueError("JSON body must be an object")
    return payload


def _json_safe(value: Any, depth: int = 0) -> Any:
    """Convert an arbitrary unpickled object into a JSON-serializable value.

    Strings (including a flag string returned by a malicious pickle) pass
    through unchanged so the caller can display them. Unknown objects fall back
    to a truncated representation instead of breaking the response.
    """
    if value is None or isinstance(value, (str, bool, int)):
        return value
    if isinstance(value, float):
        return value if math.isfinite(value) else repr(value)
    if isinstance(value, bytes):
        return {"type": "bytes", "base64": base64.b64encode(value).decode("ascii")}
    if depth >= 5:
        return repr(value)[:500]
    if isinstance(value, dict):
        return {str(key): _json_safe(item, depth + 1) for key, item in value.items()}
    if isinstance(value, (list, tuple, set, frozenset)):
        return [_json_safe(item, depth + 1) for item in value]
    return repr(value)[:500]


def home(request: HttpRequest) -> HttpResponse:
    """The single business page: personal workbench preferences."""
    return render(
        request,
        "workbench/index.html",
        {"options": OPTIONS, "defaults": default_preferences()},
    )


@require_GET
def healthz(request: HttpRequest) -> JsonResponse:
    """Liveness probe only. It never touches the flag file."""
    return Utf8JsonResponse({"status": "UP", "app": "UP"})


@require_GET
def preferences_api(request: HttpRequest) -> JsonResponse:
    """Return the default preference profile and the selectable options."""
    return Utf8JsonResponse({"preferences": default_preferences(), "options": OPTIONS})


@csrf_exempt
@require_POST
def export_view(request: HttpRequest) -> JsonResponse:
    """Build a Base64 pickle export string from the submitted preferences."""
    try:
        payload = _read_json_object(request)
    except (ValueError, UnicodeDecodeError, RequestDataTooBig):
        return Utf8JsonResponse({"ok": False, "error": "请求内容格式不正确"}, status=400)

    candidate = payload.get("preferences") if payload else None
    try:
        normalized, encoded = export_preferences(candidate)
    except PreferenceError as exc:
        return Utf8JsonResponse({"ok": False, "error": str(exc)}, status=400)

    return Utf8JsonResponse(
        {
            "ok": True,
            "export": encoded,
            "preferences": normalized,
        }
    )


@csrf_exempt
@require_POST
def import_view(request: HttpRequest) -> JsonResponse:
    """Restore preferences from a user-supplied Base64 export string.

    INTENTIONALLY VULNERABLE: the decoded bytes go straight into
    ``pickle.loads``. The unpickled object (dict or not) is returned as ``result``.
    """
    try:
        payload = _read_json_object(request)
    except (ValueError, UnicodeDecodeError, RequestDataTooBig):
        return Utf8JsonResponse({"ok": False, "error": "请求内容格式不正确"}, status=400)

    encoded = payload.get("export")
    if not isinstance(encoded, str) or not encoded.strip():
        return Utf8JsonResponse({"ok": False, "error": "请提供要导入的配置串"}, status=400)

    try:
        result = import_preferences(encoded)
    except ValueError:
        return Utf8JsonResponse(
            {"ok": False, "error": "导入串格式不正确，请检查后重试"}, status=400
        )
    except Exception:
        # Never echo exception details or stack traces to the client.
        return Utf8JsonResponse(
            {"ok": False, "error": "无法还原该配置，请检查导入串是否完整"},
            status=400,
        )

    return Utf8JsonResponse(
        {
            "ok": True,
            "resultType": type(result).__name__,
            "result": _json_safe(result),
            # The page tries to apply a mapping result; non-dict results are
            # still returned in full for inspection and display.
            "applied": isinstance(result, dict),
        }
    )


@csrf_exempt
@require_POST
def verify(request: HttpRequest) -> JsonResponse:
    """Platform-facing flag verification with a constant-time comparison."""
    try:
        payload = _read_json_object(request)
    except Exception:
        return Utf8JsonResponse({"passed": False})

    candidate = payload.get("flag")
    if not isinstance(candidate, str) or not candidate.strip():
        return Utf8JsonResponse({"passed": False})

    try:
        expected = FLAG_PATH.read_text(encoding="utf-8").strip()
    except OSError:
        return Utf8JsonResponse(
            {"passed": False, "error": "verification unavailable"}, status=503
        )
    if not expected:
        return Utf8JsonResponse(
            {"passed": False, "error": "verification unavailable"}, status=503
        )

    passed = hmac.compare_digest(
        candidate.strip().encode("utf-8"), expected.encode("utf-8")
    )
    return Utf8JsonResponse({"passed": passed})
