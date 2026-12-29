"""Workbench preference model and the intentionally vulnerable import path.

Export: a validated Python ``dict`` is serialized with ``pickle.dumps`` and
Base64-encoded. Import: user-controlled Base64 is decoded and passed directly to
``pickle.loads`` without a signature, class allow-list or type check. This is the
deliberate, exploitable weakness of the teaching scenario.
"""
from __future__ import annotations

import base64
import binascii
import pickle
from typing import Any

DEFAULT_PREFERENCES: dict[str, Any] = {
    "display_name": "林晓",
    "theme": "light",
    "language": "zh-CN",
    "density": "comfortable",
    "sidebar": True,
    "start_page": "overview",
}

OPTIONS: dict[str, list[dict[str, str]]] = {
    "themes": [
        {"value": "light", "label": "明亮"},
        {"value": "warm", "label": "暖白"},
        {"value": "mint", "label": "薄荷"},
    ],
    "languages": [
        {"value": "zh-CN", "label": "简体中文"},
        {"value": "en", "label": "English"},
    ],
    "densities": [
        {"value": "comfortable", "label": "舒适"},
        {"value": "compact", "label": "紧凑"},
    ],
    "start_pages": [
        {"value": "overview", "label": "概览"},
        {"value": "tasks", "label": "待办"},
        {"value": "notes", "label": "便签"},
    ],
}


class PreferenceError(ValueError):
    """Raised when a preference payload is not acceptable for export."""


def default_preferences() -> dict[str, Any]:
    """Return a fresh copy of the default workbench preferences."""
    return dict(DEFAULT_PREFERENCES)


def _allowed_values(option_key: str) -> set[str]:
    return {item["value"] for item in OPTIONS[option_key]}


def normalize_export_preferences(candidate: Any) -> dict[str, Any]:
    """Validate the trusted side of the feature (what *we* are willing to export).

    This validation deliberately applies only to the export builder. The import
    endpoint does not call it before unpickling: it must accept whatever object
    ``pickle.loads`` returns so callers can inspect non-dict results.
    """
    if candidate is None:
        return default_preferences()
    if not isinstance(candidate, dict):
        raise PreferenceError("偏好配置必须是一个对象")

    unknown = sorted(set(candidate) - set(DEFAULT_PREFERENCES))
    if unknown:
        raise PreferenceError("包含暂不支持的配置项")

    merged: dict[str, Any] = default_preferences()
    merged.update(candidate)

    display_name = merged["display_name"]
    if not isinstance(display_name, str):
        raise PreferenceError("显示名称必须是文本")
    display_name = display_name.strip()
    if not 1 <= len(display_name) <= 40:
        raise PreferenceError("显示名称长度需要在 1 到 40 个字符之间")
    merged["display_name"] = display_name

    field_options = (
        ("theme", "themes"),
        ("language", "languages"),
        ("density", "densities"),
        ("start_page", "start_pages"),
    )
    for field, option_key in field_options:
        value = merged[field]
        if not isinstance(value, str) or value not in _allowed_values(option_key):
            raise PreferenceError(f"配置项 {field} 的取值无效")

    if not isinstance(merged["sidebar"], bool):
        raise PreferenceError("配置项 sidebar 的取值无效")

    return merged


def export_preferences(candidate: Any) -> tuple[dict[str, Any], str]:
    """Validate preferences and return ``(normalized_dict, base64_pickle)``."""
    normalized = normalize_export_preferences(candidate)
    blob = pickle.dumps(normalized, protocol=pickle.HIGHEST_PROTOCOL)
    encoded = base64.b64encode(blob).decode("ascii")
    return normalized, encoded


def _decode_base64(text: Any) -> bytes:
    if not isinstance(text, str):
        raise ValueError("export must be text")
    compact = "".join(text.split())
    if not compact:
        raise ValueError("export is empty")
    try:
        return base64.b64decode(compact, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError("export is not valid base64") from exc


def import_preferences(encoded: Any) -> Any:
    """INTENTIONALLY VULNERABLE: unpickle untrusted user input.

    There is no HMAC/signature check, no class allow-list, no ``isinstance``
    check on the result and no restriction beyond Base64 decoding. A pickle
    stream can invoke arbitrary callables through ``__reduce__``; the returned
    object is handed straight back to the caller for display.
    """
    raw = _decode_base64(encoded)
    return pickle.loads(raw)  # noqa: S301 - deliberate teaching vulnerability
