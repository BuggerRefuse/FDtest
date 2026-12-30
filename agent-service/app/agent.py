"""ReAct 风格 Agent：思考 → 调用工具 → 观察结果 → 生成回答。"""
from __future__ import annotations

import json
import uuid
from typing import Any

from . import platform_client as pc
from . import store
from .config import settings
from .deps import Actor
from .knowledge import format_scene_context, load_scene_knowledge
from .llm import LLMError, llm_client, parse_tool_arguments
from .prompts import CHAT_SYSTEM, COMPLETE_REPORT_PROMPT, HINT_PROMPTS

MAX_TOOL_ROUNDS = 4


# ---------------- 工具实现 ----------------

async def _activity_summary(actor: Actor, scene_id: str) -> dict:
    """聚合用户在该场景的状态：进度 + 实例 + 本地记录的 Agent 交互事件。"""
    result: dict[str, Any] = {"sceneId": scene_id, "progress": None, "instance": None, "agentEvents": []}

    try:
        progress = await pc.get_progress(actor)
        for item in progress:
            if scene_id in (item.get("sceneId"), item.get("scene_id"), item.get("id")):
                result["progress"] = item
                break
    except pc.PlatformError as exc:
        result["progressError"] = str(exc)

    try:
        instances = await pc.list_instances(actor)
        for inst in instances:
            if inst.get("sceneId") == scene_id or inst.get("scene_id") == scene_id:
                result["instance"] = inst
                break
    except pc.PlatformError as exc:
        result["instanceError"] = str(exc)

    # 用户在本场景的每次提交记录（组员2 的接口上线后自动生效；未上线为 null）
    try:
        logs = await pc.get_behavior_logs(actor, scene_id)
        result["behaviorLogs"] = logs[-30:] if logs else logs
    except pc.PlatformError as exc:
        result["behaviorLogsError"] = str(exc)

    # 读取本地事件（同用户、同场景，最多最近 20 条）
    try:
        from .store import EVENT_FILE
        if EVENT_FILE.is_file():
            events = []
            for line in EVENT_FILE.read_text(encoding="utf-8").splitlines():
                try:
                    ev = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if ev.get("userId") == actor.user_id and ev.get("sceneId") == scene_id:
                    events.append(ev)
            result["agentEvents"] = events[-20:]
    except OSError:
        pass
    return result


TOOL_DEFS: list[dict[str, Any]] = [
    {
        "type": "function",
        "function": {
            "name": "get_scene_activity",
            "description": "获取当前用户在当前场景的进度（attempts/是否通关）、运行中的靶场实例、以及之前的 Agent 交互记录",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_my_scenarios",
            "description": "列出平台所有靶场场景以及当前用户的通关状态",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "launch_scene_instance",
            "description": "为用户启动当前场景的专属靶场容器实例（若已有实例会复用）",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "stop_scene_instance",
            "description": "释放当前用户在当前场景运行中的靶场实例",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_recommendations",
            "description": "获取推荐算法服务给出的下一步练习场景推荐",
            "parameters": {
                "type": "object",
                "properties": {"topK": {"type": "integer", "description": "返回推荐数量，默认 3"}},
                "required": [],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_hint_state",
            "description": "查询用户在当前场景已使用的提示次数与当前提示等级",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_learning_report",
            "description": "获取该用户的学习报告（来自学习分析/推荐服务）",
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
]


async def _dispatch_tool(name: str, args: dict, actor: Actor, scene_id: str) -> dict:
    try:
        if name == "get_scene_activity":
            return await _activity_summary(actor, scene_id)
        if name == "list_my_scenarios":
            return {"scenarios": await pc.list_scenarios(actor)}
        if name == "launch_scene_instance":
            return {"instance": await pc.launch_scenario(actor, scene_id)}
        if name == "stop_scene_instance":
            act = await _activity_summary(actor, scene_id)
            inst = act.get("instance") or {}
            inst_id = inst.get("instanceId") or inst.get("id")
            if not inst_id:
                return {"stopped": False, "reason": "no running instance"}
            await pc.stop_instance(actor, str(inst_id))
            return {"stopped": True, "instanceId": inst_id}
        if name == "get_recommendations":
            top_k = int(args.get("topK") or 3)
            return await pc.list_algo_recommendations(actor, top_k)
        if name == "get_hint_state":
            return await hint_state(actor, scene_id)
        if name == "get_learning_report":
            return await pc.get_learning_report(actor)
        return {"error": f"unknown tool {name}"}
    except pc.PlatformError as exc:
        return {"error": str(exc)}


# ---------------- 对外用例 ----------------

async def chat(actor: Actor, scene_id: str, message: str, session_id: str | None = None) -> dict:
    session_id = session_id or uuid.uuid4().hex[:16]
    scene_context = format_scene_context(scene_id)
    history = await store.get_session_history(actor.user_id, scene_id, session_id)
    hint_count = await store.get_hint_count(actor.user_id, scene_id)
    messages: list[dict[str, Any]] = [
        {"role": "system", "content": CHAT_SYSTEM.format(user_id=actor.user_id, scene_id=scene_id, scene_context=scene_context)},
        *history,
        {"role": "user", "content": message},
    ]
    tool_trace: list[dict] = []

    for _ in range(MAX_TOOL_ROUNDS):
        reply = await llm_client.chat(messages, tools=TOOL_DEFS)
        tool_calls = reply.get("tool_calls") or []
        if not tool_calls:
            answer = reply.get("content") or ""
            await store.append_session_messages(
                actor.user_id, scene_id, session_id,
                {"role": "user", "content": message},
                {"role": "assistant", "content": answer},
            )
            await store.emit_event(
                {"type": "ai_chat", "userId": actor.user_id, "sceneId": scene_id,
                 "message": message, "answer": answer, "toolCalls": tool_trace,
                 "sessionId": session_id, "hintCount": hint_count}
            )
            return {"answer": answer, "toolCalls": tool_trace, "hintLevel": None, "sessionId": session_id}

        messages.append({"role": "assistant", "content": reply.get("content"), "tool_calls": tool_calls})
        for call in tool_calls:
            fn_name = call["function"]["name"]
            fn_args = parse_tool_arguments(call["function"].get("arguments"))
            observation = await _dispatch_tool(fn_name, fn_args, actor, scene_id)
            tool_trace.append({"name": fn_name, "args": fn_args, "ok": "error" not in observation})
            messages.append({
                "role": "tool",
                "tool_call_id": call.get("id", "call"),
                "content": json.dumps(observation, ensure_ascii=False)[:4000],
            })

    return {"answer": "抱歉，本次分析步骤过多，请换一种问法再试一次。", "toolCalls": tool_trace, "hintLevel": None, "sessionId": session_id}


async def hint_state(actor: Actor, scene_id: str) -> dict:
    count = await store.get_hint_count(actor.user_id, scene_id)
    return {
        "sceneId": scene_id,
        "hintCount": count,
        "level": min(count + 1, settings.max_hint_level),
        "shouldComplete": count >= settings.max_hint_level,
    }


async def hint(actor: Actor, scene_id: str, message: str = "") -> dict:
    current_count = await store.get_hint_count(actor.user_id, scene_id)
    next_level = min(current_count + 1, settings.max_hint_level)
    activity = await _activity_summary(actor, scene_id)
    knowledge = load_scene_knowledge(scene_id).get("knowledge", "") or "（暂无）"

    prompt = HINT_PROMPTS[next_level].format(
        scene_id=scene_id,
        message=message or "（用户未输入问题，直接请求提示）",
        activity=json.dumps(activity, ensure_ascii=False)[:3000],
        knowledge=knowledge[:3000],
    )
    reply = await llm_client.chat([
        {"role": "system", "content": "你是网络安全实训平台的助教，严格按要求输出提示，不得越级给出答案。"},
        {"role": "user", "content": prompt},
    ])
    text = reply.get("content") or ""
    count = await store.incr_hint_count(actor.user_id, scene_id)
    level = min(count, settings.max_hint_level)

    await store.emit_event(
        {"type": "hint_use", "userId": actor.user_id, "sceneId": scene_id,
         "level": level, "hintCount": count, "message": message, "hint": text}
    )
    return {
        "sceneId": scene_id,
        "level": level,
        "hintCount": count,
        "hint": text,
        "shouldComplete": count >= settings.max_hint_level,
    }


async def complete(actor: Actor, scene_id: str) -> dict:
    count = await store.get_hint_count(actor.user_id, scene_id)
    if count < settings.max_hint_level:
        raise PermissionError(
            f"当前提示次数 {count}/{settings.max_hint_level}，需达到第 {settings.max_hint_level} 级提示后才能使用代完成"
        )
    activity = await _activity_summary(actor, scene_id)
    scene_context = format_scene_context(scene_id)
    prompt = COMPLETE_REPORT_PROMPT.format(
        scene_id=scene_id,
        scene_context=scene_context,
        activity=json.dumps(activity, ensure_ascii=False)[:4000],
    )
    reply = await llm_client.chat([
        {"role": "system", "content": "你是网络安全实训平台的讲解老师，输出结构清晰、可直接用于学习的中文 Markdown 报告。"},
        {"role": "user", "content": prompt},
    ], temperature=0.2)
    report = reply.get("content") or ""

    await store.mark_completed(actor.user_id, scene_id)
    await store.emit_event(
        {"type": "agent_complete", "userId": actor.user_id, "sceneId": scene_id,
         "hintCount": count, "scorePenalty": True, "report": report}
    )
    return {"sceneId": scene_id, "hintCount": count, "report": report, "scorePenalty": True}
