"""algo-service：FDtest 算法服务（用户画像 + 学习报告 + 推荐算法）。

对外经网关访问：/algo/** --(StripPrefix=1)--> 本服务 :8084/**
直接访问（同机其他微服务）：http://localhost:8084/**

路由（网关去掉 /algo 前缀后的实际路径）：
- GET  /health                                     健康检查
- GET  /profile/{user_id}                          获取用户画像（query: refresh=true 强制刷新）
- POST /profile/{user_id}/refresh                  强制重新生成画像
- GET  /profile/{user_id}/stats                    查看画像使用的原始统计特征（教学/调试用）
- GET  /profile/{user_id}/prompt                   查看渲染后的提示词（教学/调试用）
- GET  /report/{user_id}                           学习画像报告（供前端 ProfileReport 页面）
- GET  /recommendations?userId=&topK=3             Top-K 场景推荐（SASRec + 画像重排 + 理由）
- GET  /recommendations/{user_id}?topK=3           兼容路径形式
- GET  /recommend/{user_id}?topK=3                 兼容旧路径
- GET  /recommendations/metrics                    查看 SASRec 离线评估指标（HR@K/NDCG@K）

统一响应：{"code": 0, "message": "ok", "data": ...}
"""
from __future__ import annotations

from contextlib import asynccontextmanager

from fastapi import FastAPI, Query, Request
from fastapi.responses import JSONResponse

from . import db, llm_client
from .config import settings
from .data_collector import UserNotFoundError, collect_stats
from .profile_service import get_profile
from .prompts import PROMPT_VERSION, build_messages
from .recommender import get_model_status, get_offline_metrics, get_recommendations
from .report_service import build_report


def ok(data=None, message: str = "ok"):
    return {"code": 0, "message": message, "data": data}


def fail(code: int, message: str):
    return JSONResponse(status_code=code, content={"code": code, "message": message, "data": None})


@asynccontextmanager
async def lifespan(_: FastAPI):
    # 启动时自动建画像表（幂等）；MySQL 暂不可用时接口首次调用会再报错
    try:
        db.init_profile_table()
    except Exception as exc:  # pragma: no cover
        print(f"[algo-service] init user_profile table failed: {exc}")
    yield


app = FastAPI(title="FDtest algo-service (用户画像)", version="0.1.0", lifespan=lifespan)


@app.exception_handler(UserNotFoundError)
async def _not_found(_: Request, exc: UserNotFoundError):
    return fail(404, str(exc))


@app.exception_handler(PermissionError)
async def _forbidden(_: Request, exc: PermissionError):
    return fail(403, str(exc))


def _require_access(request: Request, user_id: int) -> None:
    """权限校验：网关会把 JWT 解析出的身份放进 X-User-* 请求头。

    - 经网关访问：普通用户只能看自己的画像，管理员可以看任意用户；
    - 内部服务调用 agent-service 时必须透传同样的 X-User-* 身份头，不再放行空身份。
    """
    raw_uid = request.headers.get("X-User-Id")
    if raw_uid is None or not raw_uid.strip():
        raise PermissionError("missing X-User-Id header")
    try:
        caller_id = int(raw_uid)
    except ValueError as exc:
        raise PermissionError("invalid X-User-Id header") from exc
    role = (request.headers.get("X-User-Role") or "").upper()
    if role != "ADMIN" and caller_id != user_id:
        raise PermissionError("只能查看自己的学习画像")


@app.get("/health")
def health():
    db_ok, redis_ok = True, True
    try:
        with db.get_connection() as conn:
            conn.ping(reconnect=False)
    except Exception:
        db_ok = False
    try:
        client = __import__("redis").from_url(settings.redis_url, protocol=2, socket_connect_timeout=2, socket_timeout=2)
        redis_ok = bool(client.ping())
        client.close()
    except Exception:
        redis_ok = False
    return ok({
        "service": "algo-service",
        "llmMode": "real" if llm_client.is_configured() else "fallback",
        "model": llm_client.model_name(),
        "promptVersion": PROMPT_VERSION,
        "database": db_ok,
        "redis": redis_ok,
        "recommendation": get_model_status(),
    })


@app.post("/profile/build")
def build_profile(request: Request, payload: dict | None = None):
    """兼容契约中的画像构建接口：POST {userId, force?}，等价于获取/刷新画像。"""
    payload = payload or {}
    raw_user_id = payload.get("userId", payload.get("user_id"))
    if raw_user_id is None:
        return fail(400, "userId is required")
    try:
        user_id = int(raw_user_id)
    except (TypeError, ValueError):
        return fail(400, "userId must be an integer")
    _require_access(request, user_id)
    force = bool(payload.get("force", False))
    return ok(get_profile(user_id, force_refresh=force))


@app.get("/profile/{user_id}")
def profile(user_id: int, request: Request, refresh: bool = False):
    _require_access(request, user_id)
    data = get_profile(user_id, force_refresh=refresh)
    return ok(data)


@app.post("/profile/{user_id}/refresh")
def refresh_profile(user_id: int, request: Request):
    _require_access(request, user_id)
    data = get_profile(user_id, force_refresh=True)
    return ok(data)


@app.get("/profile/{user_id}/stats")
def profile_stats(user_id: int, request: Request):
    _require_access(request, user_id)
    return ok(collect_stats(user_id))


@app.get("/profile/{user_id}/prompt")
def profile_prompt(user_id: int, request: Request):
    _require_access(request, user_id)
    stats = collect_stats(user_id)
    return ok({
        "promptVersion": PROMPT_VERSION,
        "messages": build_messages(stats),
    })


@app.get("/report/{user_id}")
def learning_report(user_id: int, request: Request):
    """学习画像报告（前端 ProfileReport 页面调用）。"""
    _require_access(request, user_id)
    return ok(build_report(user_id))


@app.get("/recommendations/metrics")
def recommendation_metrics(request: Request):
    """SASRec 离线评估指标（HR@K / NDCG@K / 流行度基线），教学与答辩展示用。"""
    return ok({
        "model": get_model_status(),
        "evaluation": get_offline_metrics(),
    })


@app.get("/recommendations")
def recommendations(
    request: Request,
    userId: int = Query(..., description="目标用户 ID"),
    topK: int = Query(3, ge=1, le=10, description="推荐场景数量"),
):
    """Top-K 漏洞场景推荐：SASRec 序列预测 + 画像重排 + 可解释理由。"""
    _require_access(request, userId)
    return ok(get_recommendations(userId, topK))


@app.get("/recommendations/{user_id}")
def recommendations_by_path(
    user_id: int,
    request: Request,
    topK: int = Query(3, ge=1, le=10),
):
    _require_access(request, user_id)
    return ok(get_recommendations(user_id, topK))


@app.get("/recommend/{user_id}")
def recommend_compat(
    user_id: int,
    request: Request,
    topK: int = Query(3, ge=1, le=10),
):
    _require_access(request, user_id)
    return ok(get_recommendations(user_id, topK))


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="0.0.0.0", port=settings.algo_port, reload=True)
