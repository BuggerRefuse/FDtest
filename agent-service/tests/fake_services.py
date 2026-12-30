"""本地假服务：模拟 web-backend(组员2) 与 OpenAI 兼容大模型，用于离线端到端测试。

不依赖真实 MySQL / Redis / 大模型 API，直接 python3 tests/fake_services.py 可单独启动。
"""
from __future__ import annotations

import json
import os
import threading
import time
from typing import Any

import uvicorn
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

fake_web = FastAPI(title="fake web-backend")
fake_llm = FastAPI(title="fake llm")

RECEIVED_EVENTS: list[dict] = []
RECEIVED_INTERNAL_TOKENS: list[str] = []
RECEIVED_PAYLOADS: list[dict] = []
LAUNCH_CALLS: list[str] = []
DELETE_CALLS: list[str] = []
LAST_LLM_MESSAGES: list[dict] = []


def _ok(data: Any):
    return {"code": 0, "message": "ok", "data": data}


def _not_found():
    return JSONResponse(status_code=404, content={"code": 404, "message": "not found", "data": None})


@fake_web.get("/api/scenarios")
async def scenarios():
    return _ok([
        {"id": "sqli-java-spring", "name": "SQL注入（Spring Boot）", "solved": False},
        {"id": "xss-node-express", "name": "存储型XSS（Node.js）", "solved": False},
    ])


@fake_web.get("/api/progress")
async def progress():
    return _ok([{"sceneId": "sqli-java-spring", "solved": False, "attempts": 2, "firstSolvedAt": None}])


@fake_web.get("/api/instances")
async def instances():
    return _ok([{"instanceId": "inst-001", "sceneId": "sqli-java-spring", "status": "RUNNING"}])


@fake_web.get("/api/agent/behavior-logs")
async def behavior_logs(sceneId: str = ""):
    return _ok([
        {"payload": "admin", "passed": False, "submitTime": "2026-12-29T10:00:00Z"},
        {"payload": "admin' --", "passed": False, "submitTime": "2026-12-29T10:02:00Z"},
    ])


@fake_web.post("/api/scenarios/{scene_id}/launch")
async def launch(scene_id: str):
    LAUNCH_CALLS.append(scene_id)
    return _ok({"instanceId": "inst-002", "sceneId": scene_id, "status": "STARTING"})


@fake_web.delete("/api/instances/{instance_id}")
async def release(instance_id: str):
    DELETE_CALLS.append(instance_id)
    return _ok({"released": True})


@fake_web.post("/internal/agent-events")
async def receive_event(request: Request):
    body = await request.json()
    RECEIVED_EVENTS.append(body)
    RECEIVED_INTERNAL_TOKENS.append(request.headers.get("X-Internal-Token", ""))
    RECEIVED_PAYLOADS.append(body)
    return {"ok": True}


@fake_web.get("/recommendations")
async def recommendations(userId: int = 0, topK: int = 3):
    return {"items": [{"sceneId": "xss-node-express", "reason": "SQL注入基础已掌握，建议练习XSS"}]}


@fake_web.get("/report/{user_id}")
async def report(user_id: int):
    return {"userId": user_id, "summary": "已完成 0 个场景，建议从 SQL注入 开始"}


@fake_web.api_route("/{path:path}", methods=["GET", "POST", "DELETE"])
async def fallback(path: str):
    return _not_found()


# ------------------------- 假大模型 -------------------------

def _choose_tool(user_text: str) -> tuple[str, dict]:
    if "推荐" in user_text or "练什么" in user_text:
        return "get_recommendations", {"topK": 2}
    if "学习报告" in user_text:
        return "get_learning_report", {}
    if "启动" in user_text:
        return "launch_scene_instance", {}
    if "释放" in user_text or "关闭实例" in user_text:
        return "stop_scene_instance", {}
    if "提示次数" in user_text:
        return "get_hint_state", {}
    if "有哪些场景" in user_text:
        return "list_my_scenarios", {}
    return "get_scene_activity", {}


@fake_llm.post("/v1/chat/completions")
async def chat_completions(request: Request):
    body = await request.json()
    messages = body.get("messages", [])
    LAST_LLM_MESSAGES.clear()
    LAST_LLM_MESSAGES.extend(messages)
    tools = body.get("tools")
    user_text = ""
    for m in reversed(messages):
        if m.get("role") == "user":
            user_text = m.get("content") or ""
            break
    tool_messages = [m for m in messages if m.get("role") == "tool"]

    if "LLM_FAIL" in user_text:
        return JSONResponse(status_code=500, content={"error": "simulated upstream failure"})

    # ---- 带工具：ReAct 两轮 ----
    if tools:
        if not tool_messages:
            name, args = _choose_tool(user_text)
            return {
                "choices": [{
                    "message": {
                        "role": "assistant", "content": None,
                        "tool_calls": [{
                            "id": "call-1", "type": "function",
                            "function": {"name": name, "arguments": json.dumps(args)},
                        }],
                    }
                }]
            }
        if len(tool_messages) == 1 and json.loads(tool_messages[0].get("content") or "{}").get("behaviorLogs") is not None:
            # 第一轮拿到行为日志后，第二轮再查提示次数（验证多轮工具调用）
            return {
                "choices": [{
                    "message": {
                        "role": "assistant", "content": None,
                        "tool_calls": [{
                            "id": "call-2", "type": "function",
                            "function": {"name": "get_hint_state", "arguments": "{}"},
                        }],
                    }
                }]
            }
        # 汇总观察结果给出最终回答
        obs = []
        for tm in tool_messages:
            try:
                obs.append(json.loads(tm.get("content") or "{}"))
            except json.JSONDecodeError:
                pass
        merged = json.dumps(obs, ensure_ascii=False)[:500]
        return {
            "choices": [{
                "message": {
                    "role": "assistant",
                    "content": f"[FAKE-LLM] 我已读取平台数据（共{len(tool_messages)}次工具调用）。观察结果摘要：{merged}。"
                               "建议：你提交的 `admin' --` 里 `--` 后面缺少空格，MySQL 不会把它当注释，先修正这一点再尝试。",
                }
            }]
        }

    # ---- 无工具：提示 / 代完成 / 纯问答 ----
    if "第一级提示" in user_text:
        content = "【第一级·方向】先观察登录框的输入是否被原样带进了数据库查询语句，留意输入里的特殊字符会不会改变语句结构。"
    elif "第二级提示" in user_text:
        content = "【第二级·纠错】你提交的 `admin' --` 中，`--` 后没有空格，MySQL 的注释必须写成 `-- `（带空白）；另外确认用户名处的单引号已闭合，让注释符能吞掉后面的密码判断。"
    elif "第三级提示" in user_text:
        content = "【第三级·总结】你已经很接近了，根本原因是注释符格式和引号闭合没有配合好。已为你开启「代完成讲解」，点击代完成可查看完整利用步骤与 Payload 分析。"
    elif "### 1. 漏洞原理" in user_text:
        content = (
            "### 1. 漏洞原理\n登录接口把 username/password 直接拼接进 SQL 字符串，输入的单引号会跳出字符串字面量，从而改变 SQL 语义。属于 OWASP A03:2021 注入。\n\n"
            "### 2. 利用链拆解\n1. 正常输入 admin / 123456，观察返回“密码错误”。\n2. 用户名输入 `admin' -- ` 并补一个空格。\n3. 注释符吞掉后面的密码判断，语句只剩 `username = 'admin'`，直接以管理员身份登录。\n"
            "对比：你之前提交的 `admin' --` 缺少空格，`--` 被 MySQL 当成减号，因此报语法错误。\n\n"
            "### 3. Payload 分析\n`admin' -- `：`admin` 是目标用户名；`'` 闭合字符串；`-- `（横线横线空格）是 MySQL 行注释，后续内容被忽略。\n\n"
            "### 4. 修复建议\n1. 使用 PreparedStatement 参数化查询，禁止字符串拼接。\n2. 对用户名做白名单校验。\n3. 数据库账号最小权限，错误信息不返回给前端。"
        )
    else:
        content = "[FAKE-LLM] 已收到你的问题：" + user_text[:80]
    return {"choices": [{"message": {"role": "assistant", "content": content}}]}


def start_in_thread(app: FastAPI, port: int):
    config = uvicorn.Config(app, host="127.0.0.1", port=port, log_level="warning")
    server = uvicorn.Server(config)
    t = threading.Thread(target=server.run, daemon=True)
    t.start()
    return server


if __name__ == "__main__":
    start_in_thread(fake_web, 28080)
    start_in_thread(fake_llm, 28081)
    print("fake web-backend :28080  fake llm :28081")
    while True:
        time.sleep(3600)
