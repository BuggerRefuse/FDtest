"""提示等级状态 + Agent 行为事件落盘。

- 提示等级：优先 Redis，连不上时退化为进程内存字典。
- 事件：优先 POST 到组员2提供的内部接口，失败/未配置时追加写本地 JSONL，
  后续交给组员4做画像时直接合并该文件即可。
"""
from __future__ import annotations

import datetime as dt
import json
import os
import uuid
from pathlib import Path
from typing import Any

import httpx

from .config import settings

DATA_DIR = Path(__file__).resolve().parent.parent / "data"
DATA_DIR.mkdir(exist_ok=True)
EVENT_FILE = DATA_DIR / "agent_events.jsonl"

_memory_hint: dict[str, int] = {}
_memory_completed: set[str] = set()

try:
    import redis.asyncio as aioredis
except Exception:  # pragma: no cover
    aioredis = None

_redis = aioredis.from_url(settings.redis_url, decode_responses=True) if aioredis else None


def _hint_key(user_id: int, scene_id: str) -> str:
    return f"agent:hint:{user_id}:{scene_id}"


def _done_key(user_id: int, scene_id: str) -> str:
    return f"agent:completed:{user_id}:{scene_id}"


async def get_hint_count(user_id: int, scene_id: str) -> int:
    key = _hint_key(user_id, scene_id)
    if _redis is not None:
        try:
            val = await _redis.get(key)
            return int(val or 0)
        except Exception:
            pass
    return _memory_hint.get(key, 0)


async def incr_hint_count(user_id: int, scene_id: str) -> int:
    key = _hint_key(user_id, scene_id)
    if _redis is not None:
        try:
            return int(await _redis.incr(key))
        except Exception:
            pass
    _memory_hint[key] = _memory_hint.get(key, 0) + 1
    return _memory_hint[key]


async def reset_hint_count(user_id: int, scene_id: str) -> None:
    key = _hint_key(user_id, scene_id)
    if _redis is not None:
        try:
            await _redis.delete(key)
            await _redis.delete(_done_key(user_id, scene_id))
            return
        except Exception:
            pass
    _memory_hint.pop(key, None)
    _memory_completed.discard(_done_key(user_id, scene_id))


async def mark_completed(user_id: int, scene_id: str) -> None:
    key = _done_key(user_id, scene_id)
    if _redis is not None:
        try:
            await _redis.set(key, "1")
            return
        except Exception:
            pass
    _memory_completed.add(key)


async def is_completed(user_id: int, scene_id: str) -> bool:
    key = _done_key(user_id, scene_id)
    if _redis is not None:
        try:
            return bool(await _redis.get(key))
        except Exception:
            pass
    return key in _memory_completed


# ---------------- 多轮对话历史（同一用户+场景+sessionId 共享上下文） ----------------

_memory_sessions: dict[str, list[dict]] = {}
SESSION_TTL_SECONDS = 6 * 3600
MAX_SESSION_MESSAGES = 12


def _sess_key(user_id: int, scene_id: str, session_id: str | None) -> str:
    return f"agent:session:{user_id}:{scene_id}:{session_id or 'default'}"


async def get_session_history(user_id: int, scene_id: str, session_id: str | None) -> list[dict]:
    key = _sess_key(user_id, scene_id, session_id)
    if _redis is not None:
        try:
            raw = await _redis.lrange(key, -MAX_SESSION_MESSAGES, -1)
            if raw:
                return [json.loads(item) for item in raw]
        except Exception:
            pass
    return list(_memory_sessions.get(key, []))


async def append_session_messages(
    user_id: int, scene_id: str, session_id: str | None, *messages: dict
) -> None:
    key = _sess_key(user_id, scene_id, session_id)
    if _redis is not None:
        try:
            await _redis.rpush(key, *[json.dumps(m, ensure_ascii=False) for m in messages])
            await _redis.ltrim(key, -MAX_SESSION_MESSAGES, -1)
            await _redis.expire(key, SESSION_TTL_SECONDS)
            return
        except Exception:
            pass
    bucket = _memory_sessions.setdefault(key, [])
    bucket.extend(messages)
    del bucket[:-MAX_SESSION_MESSAGES]


async def emit_event(event: dict[str, Any]) -> None:
    """写入一条 Agent 行为事件（用户提问/提示/代完成），供日志与画像模块消费。

    配置 INTERNAL_EVENT_URL 且上报成功时只写后端 learning_event（MySQL），
    画像服务（algo-service）会优先从 MySQL 聚合这些事件；上报失败或未配置时
    才降级追加 JSONL，避免同一事件被重复计数。
    """
    event = {
        "eventId": f"agt-{uuid.uuid4().hex[:16]}",
        "ts": dt.datetime.now(dt.timezone.utc).isoformat(),
        **event,
    }
    if settings.internal_event_url:
        try:
            async with httpx.AsyncClient(timeout=5) as client:
                resp = await client.post(
                    settings.internal_event_url,
                    json=event,
                    headers={"X-Internal-Token": settings.internal_token},
                )
            if resp.status_code < 400:
                return
        except httpx.HTTPError:
            pass
    with EVENT_FILE.open("a", encoding="utf-8") as fh:
        fh.write(json.dumps(event, ensure_ascii=False) + "\n")
