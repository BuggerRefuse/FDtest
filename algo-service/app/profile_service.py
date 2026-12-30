"""用户画像业务流程：采集数据 -> 查缓存 -> 调模型/降级 -> 写库与缓存。

缓存更新策略（两级缓存 + 数据指纹）：
- 一级缓存：Redis `algo:profile:{userId}`，TTL 默认 1 小时；
- 二级缓存：MySQL `user_profile` 表（重启后仍在，缓存未过期也能命中）；
- 失效条件：
  1. TTL 到期（expires_at 过期）—— 触发重新生成，便于 LLM 画像定期刷新；
  2. 学习数据指纹（fingerprint）变化 —— 用户新提交 Flag / 用了提示 / 聊了天，
     下一次请求立即绕过旧缓存重新生成，保证画像跟得上学习行为；
  3. 显式刷新（POST /profile/{id}/refresh）。
"""
from __future__ import annotations

from datetime import datetime, timedelta
from typing import Any

from . import db, llm_client
from .config import settings
from .data_collector import collect_stats
from .fallback import build_rule_based_profile
from .llm_client import LLMError
from .prompts import PROMPT_VERSION


def _redis_client():
    try:
        import redis

        return redis.from_url(
            settings.redis_url,
            decode_responses=True,
            protocol=2,
            socket_connect_timeout=2,
            socket_timeout=2,
        )
    except Exception:
        return None


def _cache_key(user_id: int) -> str:
    return f"algo:profile:{user_id}"


def _redis_get_profile(user_id: int) -> dict[str, Any] | None:
    import json

    client = _redis_client()
    if client is None:
        return None
    try:
        raw = client.get(_cache_key(user_id))
        return json.loads(raw) if raw else None
    except Exception:
        return None
    finally:
        try:
            client.close()
        except Exception:
            pass


def _redis_set_profile(user_id: int, profile: dict[str, Any], ttl_seconds: int) -> bool:
    import json

    client = _redis_client()
    if client is None:
        return False
    try:
        client.setex(_cache_key(user_id), max(1, int(ttl_seconds)), json.dumps(profile, ensure_ascii=False))
        return True
    except Exception:
        return False
    finally:
        try:
            client.close()
        except Exception:
            pass


def _generate_profile(stats: dict[str, Any]) -> tuple[dict[str, Any], str | None]:
    """调用大模型生成；失败/未配置/超时/JSON 非法时降级为规则画像。返回 (画像, 降级原因)。"""
    fallback_reason: str | None = None
    source = "fallback"
    model = "rule-based-v1"

    if llm_client.is_configured():
        try:
            payload = llm_client.call_for_profile(stats)
            source = "llm"
            model = settings.llm_model
        except LLMError as exc:
            payload = build_rule_based_profile(stats)
            fallback_reason = str(exc)
    else:
        payload = build_rule_based_profile(stats)
        fallback_reason = "LLM_API_KEY 未配置，使用规则降级画像"

    now = datetime.now().astimezone()
    profile: dict[str, Any] = {
        "userId": int(stats["user"]["id"]),
        "username": stats["user"]["username"],
        "generatedAt": now.isoformat(timespec="seconds"),
        "source": source,
        "model": model,
        "promptVersion": PROMPT_VERSION,
        "version": 1,
        "fingerprint": stats["fingerprint"],
        "dataCompleteness": float(stats["totals"]["dataCompleteness"]),
        "fallbackReason": fallback_reason,
        **payload.model_dump(),
    }
    return profile, fallback_reason


def get_profile(user_id: int, force_refresh: bool = False) -> dict[str, Any]:
    """获取用户画像（优先缓存），返回 {profile, cache}。"""
    stats = collect_stats(user_id)
    fingerprint = stats["fingerprint"]

    if not force_refresh:
        # 一级缓存：Redis
        cached = _redis_get_profile(user_id)
        if cached and cached.get("fingerprint") == fingerprint:
            return {
                "profile": cached,
                "cache": {
                    "hit": True,
                    "layer": "redis",
                    "fingerprint": fingerprint,
                    "generatedAt": cached.get("generatedAt"),
                    "source": cached.get("source"),
                },
            }

        # 二级缓存：MySQL user_profile
        row = db.fetch_cached_profile(user_id)
        if row and row["fingerprint"] == fingerprint and row["expires_at"] > datetime.now():
            profile = row["profile"]
            remaining = int((row["expires_at"] - datetime.now()).total_seconds())
            _redis_set_profile(user_id, profile, remaining)
            return {
                "profile": profile,
                "cache": {
                    "hit": True,
                    "layer": "db",
                    "fingerprint": fingerprint,
                    "generatedAt": profile.get("generatedAt"),
                    "source": profile.get("source"),
                },
            }

    profile, _ = _generate_profile(stats)
    now = datetime.now()
    expires_at = now + timedelta(seconds=settings.profile_cache_ttl_seconds)
    try:
        db.upsert_profile(
            user_id=user_id,
            profile=profile,
            fingerprint=fingerprint,
            source=profile["source"],
            model=profile.get("model"),
            generated_at=now,
            expires_at=expires_at,
        )
    except Exception:
        # 画像表写入失败不阻断接口返回；Redis 仍作为可用缓存
        pass
    _redis_set_profile(user_id, profile, settings.profile_cache_ttl_seconds)
    return {
        "profile": profile,
        "cache": {
            "hit": False,
            "layer": "none",
            "fingerprint": fingerprint,
            "generatedAt": profile.get("generatedAt"),
            "source": profile.get("source"),
        },
    }