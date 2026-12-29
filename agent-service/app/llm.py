"""OpenAI 兼容的 Chat Completions 客户端，支持 function calling。

未配置 LLM_API_KEY 时自动走 mock 模式，保证前端/后端联调阶段接口可用。
"""
from __future__ import annotations

import json
from typing import Any

import httpx

from .config import settings


class LLMError(RuntimeError):
    pass


class LLMClient:
    def __init__(self) -> None:
        self.base_url = settings.llm_base_url.rstrip("/")
        self.api_key = settings.llm_api_key
        self.model = settings.llm_model

    @property
    def mock(self) -> bool:
        return not self.api_key

    async def chat(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        temperature: float = 0.3,
    ) -> dict[str, Any]:
        """返回 {"content": str | None, "tool_calls": list | None}"""
        if self.mock:
            return self._mock_reply(messages, tools)

        payload: dict[str, Any] = {
            "model": self.model,
            "messages": messages,
            "temperature": temperature,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"

        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        try:
            async with httpx.AsyncClient(timeout=settings.llm_timeout) as client:
                resp = await client.post(
                    f"{self.base_url}/chat/completions", json=payload, headers=headers
                )
        except httpx.HTTPError as exc:  # 网络失败
            raise LLMError(f"LLM request failed: {exc}") from exc

        if resp.status_code >= 400:
            raise LLMError(f"LLM http {resp.status_code}: {resp.text[:300]}")

        data = resp.json()
        message = data["choices"][0]["message"]
        return {
            "content": message.get("content"),
            "tool_calls": message.get("tool_calls"),
        }

    # ---- mock 模式：按调用阶段返回合理占位，方便联调 ----
    @staticmethod
    def _mock_reply(messages: list[dict[str, Any]], tools: list[dict[str, Any]] | None) -> dict[str, Any]:
        has_tool_result = any(m.get("role") == "tool" for m in messages)
        if tools and not has_tool_result:
            first = tools[0]["function"]["name"]
            return {
                "content": None,
                "tool_calls": [
                    {
                        "id": "mock-call-1",
                        "type": "function",
                        "function": {"name": first, "arguments": "{}"},
                    }
                ],
            }
        last_user = ""
        for m in reversed(messages):
            if m.get("role") == "user":
                last_user = m.get("content") or ""
                break
        return {
            "content": "[MOCK 模式：未配置 LLM_API_KEY]\n收到你的问题：" + last_user[:200]
            + "\n请配置 .env 中的 LLM_API_KEY 以获得真实回答。",
            "tool_calls": None,
        }


llm_client = LLMClient()


def parse_tool_arguments(raw: str | dict | None) -> dict:
    if raw is None:
        return {}
    if isinstance(raw, dict):
        return raw
    try:
        value = json.loads(raw)
        return value if isinstance(value, dict) else {}
    except json.JSONDecodeError:
        return {}