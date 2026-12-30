"""OpenAI 兼容 Chat Completions 客户端：用于生成用户画像。

- 配置 LLM_API_KEY 后调用真实大模型（默认 DeepSeek，可换成通义/智谱/豆包等任何 OpenAI 兼容网关）；
- 超时、网络错误、HTTP 错误、非法 JSON、字段校验失败统一抛出 LLMError，
  由 profile_service 捕获后降级为规则画像；
- 只发送聚合后的统计特征，不发送聊天原文、密码、flag 等敏感数据。
"""
from __future__ import annotations

import json
import re
from typing import Any

import httpx

from .config import settings
from .prompts import build_messages
from .schemas import ProfilePayload


class LLMError(RuntimeError):
    """大模型调用或输出解析失败（可降级）。"""


def is_configured() -> bool:
    return bool(settings.llm_api_key.strip())


def model_name() -> str:
    return settings.llm_model if is_configured() else "rule-based-v1"


def _extract_json_object(text: str) -> dict[str, Any]:
    """从模型输出中提取 JSON 对象（容忍 ```json 代码块和前后多余文字）。"""
    cleaned = text.strip()
    cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"\s*```$", "", cleaned)
    start, end = cleaned.find("{"), cleaned.rfind("}")
    if start == -1 or end == -1 or end <= start:
        raise LLMError("大模型输出中未找到 JSON 对象")
    try:
        data = json.loads(cleaned[start:end + 1])
    except json.JSONDecodeError as exc:
        raise LLMError(f"大模型输出不是合法 JSON: {exc.msg}") from exc
    if not isinstance(data, dict):
        raise LLMError("大模型输出的 JSON 顶层必须是对象")
    return data


def _normalize_raw(data: dict[str, Any]) -> dict[str, Any]:
    """对模型输出做轻量的归一化（大小写、空白），减少无意义的校验失败。"""
    if isinstance(data.get("difficultyPreference"), dict):
        pref = str(data["difficultyPreference"].get("preferred", "unknown")).lower()
        data["difficultyPreference"]["preferred"] = pref if pref in ("easy", "medium", "hard", "unknown") else "unknown"
    if isinstance(data.get("helpTendency"), dict):
        lvl = str(data["helpTendency"].get("level", "unknown")).lower()
        data["helpTendency"]["level"] = lvl if lvl in ("independent", "moderate", "dependent", "unknown") else "unknown"
    for item in data.get("errorPatterns") or []:
        if isinstance(item, dict) and isinstance(item.get("severity"), str):
            item["severity"] = item["severity"].lower()
    for item in data.get("abilityRadar") or []:
        if isinstance(item, dict) and isinstance(item.get("dimension"), str):
            item["dimension"] = item["dimension"].strip()
    return data


def call_for_profile(stats: dict[str, Any]) -> ProfilePayload:
    """调用大模型生成画像并校验为 ProfilePayload；任何失败都抛 LLMError。"""
    if not is_configured():
        raise LLMError("LLM_API_KEY 未配置")

    payload = {
        "model": settings.llm_model,
        "messages": build_messages(stats),
        "temperature": 0.2,
        "max_tokens": 1600,
    }
    headers = {
        "Authorization": f"Bearer {settings.llm_api_key}",
        "Content-Type": "application/json",
    }
    url = f"{settings.llm_base_url.rstrip('/')}/chat/completions"

    try:
        with httpx.Client(timeout=settings.llm_timeout) as client:
            resp = client.post(url, json=payload, headers=headers)
    except httpx.TimeoutException as exc:
        raise LLMError(f"大模型请求超时（>{settings.llm_timeout}s）") from exc
    except httpx.HTTPError as exc:
        raise LLMError(f"大模型网络请求失败: {exc}") from exc

    if resp.status_code >= 400:
        # 不把 API Key 或完整响应写进错误信息
        raise LLMError(f"大模型接口返回 HTTP {resp.status_code}")

    try:
        body = resp.json()
        content = body["choices"][0]["message"]["content"]
    except (ValueError, KeyError, IndexError, TypeError) as exc:
        raise LLMError("大模型响应结构异常") from exc
    if not isinstance(content, str) or not content.strip():
        raise LLMError("大模型返回内容为空")

    data = _normalize_raw(_extract_json_object(content))
    try:
        return ProfilePayload.model_validate(data)
    except Exception as exc:  # pydantic.ValidationError
        raise LLMError(f"大模型输出未通过结构化校验: {str(exc)[:200]}") from exc