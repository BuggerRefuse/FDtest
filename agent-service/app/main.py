from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from . import agent as agent_core
from .config import settings
from .deps import Actor, get_actor
from .llm import LLMError

app = FastAPI(title="FDtest agent-service", version="0.1.0")


def ok(data=None, message: str = "ok"):
    return {"code": 0, "message": message, "data": data}


def fail(code: int, message: str):
    return JSONResponse(status_code=code, content={"code": code, "message": message, "data": None})


def require_actor(request: Request) -> Actor:
    """从网关注入的身份头构造 Actor，直连调试时允许用 X-User-Id 兜底。"""
    try:
        return get_actor(
            request.headers.get("X-User-Id"),
            request.headers.get("X-Username"),
            request.headers.get("X-User-Role"),
            request.headers.get("Authorization"),
        )
    except ValueError as exc:
        raise PermissionError(str(exc)) from exc


class ChatRequest(BaseModel):
    sceneId: str = Field(..., description="场景 ID，如 sqli-java-spring")
    message: str = Field(..., min_length=1, max_length=2000)
    sessionId: str | None = None


class HintRequest(BaseModel):
    sceneId: str
    message: str | None = ""


class CompleteRequest(BaseModel):
    sceneId: str


@app.exception_handler(PermissionError)
async def _perm(_: Request, exc: PermissionError):
    return fail(403, str(exc))


@app.exception_handler(LLMError)
async def _llm(_: Request, exc: LLMError):
    return fail(502, f"大模型调用失败: {exc}")


@app.get("/agent/health")
async def health():
    return ok({"service": "agent-service", "llmMode": "mock" if agent_core.llm_client.mock else "real"})


@app.post("/agent/chat")
async def chat(req: ChatRequest, request: Request):
    actor = require_actor(request)
    data = await agent_core.chat(actor, req.sceneId, req.message, req.sessionId)
    return ok(data)


@app.post("/agent/hint")
async def hint(req: HintRequest, request: Request):
    actor = require_actor(request)
    data = await agent_core.hint(actor, req.sceneId, req.message or "")
    return ok(data)


@app.get("/agent/hint-state")
async def hint_state(sceneId: str, request: Request):
    actor = require_actor(request)
    data = await agent_core.hint_state(actor, sceneId)
    return ok(data)


@app.post("/agent/complete")
async def complete(req: CompleteRequest, request: Request):
    actor = require_actor(request)
    data = await agent_core.complete(actor, req.sceneId)
    return ok(data)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="0.0.0.0", port=settings.agent_port, reload=True)
