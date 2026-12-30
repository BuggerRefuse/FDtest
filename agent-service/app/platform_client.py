"""平台现有能力的 HTTP 封装（只调用组员2/4已提供的接口，不直接碰数据库和 Docker）。

所有对 web-backend 的调用都透传用户自己的 Authorization，因此权限边界与用户本人一致。
"""
from __future__ import annotations

import json
from typing import Any

import httpx

from .config import settings
from .deps import Actor


class PlatformError(RuntimeError):
    pass


def _headers(actor: Actor) -> dict[str, str]:
    h = {
        "X-User-Id": str(actor.user_id),
        "X-Username": actor.username,
        "X-User-Role": actor.role,
        "X-Internal-Token": settings.internal_token,
    }
    if actor.authorization:
        h["Authorization"] = actor.authorization
    return h


async def _get(actor: Actor, path: str, params: dict | None = None) -> Any:
    url = f"{settings.web_backend_url}{path}"
    try:
        async with httpx.AsyncClient(timeout=8) as client:
            resp = await client.get(url, params=params, headers=_headers(actor))
    except httpx.HTTPError as exc:
        raise PlatformError(f"web-backend unreachable: {exc}") from exc
    if resp.status_code >= 400:
        raise PlatformError(f"GET {path} -> {resp.status_code}: {resp.text[:200]}")
    try:
        body = resp.json()
    except ValueError as exc:
        raise PlatformError(f"GET {path} -> non-JSON response: {resp.text[:120]}") from exc
    # 统一响应 {code, message, data}
    if isinstance(body, dict) and "data" in body:
        if body.get("code") not in (0, None):
            raise PlatformError(f"GET {path} -> {body.get('message')}")
        return body["data"]
    return body


async def _post(actor: Actor, path: str, payload: dict | None = None) -> Any:
    url = f"{settings.web_backend_url}{path}"
    try:
        async with httpx.AsyncClient(timeout=15) as client:
            resp = await client.post(url, json=payload or {}, headers=_headers(actor))
    except httpx.HTTPError as exc:
        raise PlatformError(f"web-backend unreachable: {exc}") from exc
    if resp.status_code >= 400:
        raise PlatformError(f"POST {path} -> {resp.status_code}: {resp.text[:200]}")
    body = resp.json()
    if isinstance(body, dict) and "data" in body:
        return body["data"]
    return body


async def _delete(actor: Actor, path: str) -> Any:
    url = f"{settings.web_backend_url}{path}"
    try:
        async with httpx.AsyncClient(timeout=15) as client:
            resp = await client.delete(url, headers=_headers(actor))
    except httpx.HTTPError as exc:
        raise PlatformError(f"web-backend unreachable: {exc}") from exc
    if resp.status_code >= 400:
        raise PlatformError(f"DELETE {path} -> {resp.status_code}: {resp.text[:200]}")
    body = resp.json()
    return body.get("data") if isinstance(body, dict) else body


async def list_scenarios(actor: Actor) -> list[dict]:
    data = await _get(actor, "/api/scenarios")
    if isinstance(data, dict):
        data = data.get("items") or data.get("scenarios") or []
    return [x for x in (data or []) if isinstance(x, dict)]


async def get_progress(actor: Actor) -> list[dict]:
    """web-backend 返回 {solvedCount,totalScenarios,items:[...]}，这里统一成 list[dict]。"""
    data = await _get(actor, "/api/progress")
    if isinstance(data, dict):
        data = data.get("items") or data.get("progress") or []
    return [x for x in (data or []) if isinstance(x, dict)]


async def list_instances(actor: Actor) -> list[dict]:
    data = await _get(actor, "/api/instances")
    if isinstance(data, dict):
        data = data.get("items") or data.get("instances") or []
    return [x for x in (data or []) if isinstance(x, dict)]


async def launch_scenario(actor: Actor, scene_id: str) -> dict:
    return await _post(actor, f"/api/scenarios/{scene_id}/launch")


async def stop_instance(actor: Actor, instance_id: str) -> Any:
    return await _delete(actor, f"/api/instances/{instance_id}")


async def get_behavior_logs(actor: Actor, scene_id: str) -> list[dict] | None:
    """行为日志适配器：组员2 的接口一旦上线就自动生效，未上线返回 None 由上层降级。

    约定优先级：
    1. GET /api/agent/behavior-logs?sceneId=   （网关 /api/** 转发到 web-backend）
    2. GET /internal/behavior-logs?userId=&sceneId=
    返回字段约定：payload / passed / submitTime / instanceId
    """
    candidates = [
        ("/api/agent/behavior-logs", {"sceneId": scene_id}),
        ("/internal/behavior-logs", {"userId": actor.user_id, "sceneId": scene_id}),
    ]
    for path, params in candidates:
        try:
            data = await _get(actor, path, params)
        except PlatformError:
            continue
        if isinstance(data, list):
            return data
        if isinstance(data, dict) and isinstance(data.get("items"), list):
            return data["items"]
    return None


async def list_algo_recommendations(actor: Actor, top_k: int = 3) -> dict:
    """组员4 的推荐服务（/algo/** 经网关转发到 8084）。未上线时抛出 PlatformError 由上层兜底。"""
    url = f"{settings.algo_service_url}/recommendations"
    try:
        async with httpx.AsyncClient(timeout=8) as client:
            resp = await client.get(url, params={"userId": actor.user_id, "topK": top_k},
                                    headers=_headers(actor))
        if resp.status_code >= 400:
            raise PlatformError(f"algo -> {resp.status_code}")
        body = resp.json()
        return body.get("data") if isinstance(body, dict) and "data" in body and "code" in body else body
    except httpx.HTTPError as exc:
        raise PlatformError(f"algo-service unreachable: {exc}") from exc

async def get_learning_report(actor: Actor) -> dict:
    """组员4 的学习报告接口（未上线时抛 PlatformError，由工具层返回 error 给模型兜底）。"""
    url = f"{settings.algo_service_url}/report/{actor.user_id}"
    try:
        async with httpx.AsyncClient(timeout=10) as client:
            resp = await client.get(url, headers=_headers(actor))
        if resp.status_code >= 400:
            raise PlatformError(f"algo report -> {resp.status_code}")
        body = resp.json()
        return body.get("data") if isinstance(body, dict) and "data" in body and "code" in body else body
    except httpx.HTTPError as exc:
        raise PlatformError(f"algo-service unreachable: {exc}") from exc
