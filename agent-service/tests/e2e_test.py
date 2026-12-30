"""端到端测试：假 web-backend + 假大模型 + 真实 agent-service 进程。

运行：cd agent-service && python3 tests/e2e_test.py
覆盖：鉴权头校验、ReAct 多轮工具调用（8 个工具全走一遍）、会话记忆、分级提示状态机、
      代完成门槛与报告格式、事件上报（内部接口 / 本地 JSONL 降级）。
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import time
from contextlib import contextmanager
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tests"))

import fake_services as fs  # noqa: E402

AGENT_PORT = 28083
BASE = f"http://127.0.0.1:{AGENT_PORT}"
EVENT_FILE = ROOT / "data" / "agent_events.jsonl"

PASSED: list[str] = []


def check(cond: bool, label: str, detail: str = "") -> None:
    if not cond:
        print(f"[FAIL] {label} {detail}")
        raise SystemExit(1)
    PASSED.append(label)
    print(f"[PASS] {label}")


def reset_event_file() -> None:
    if EVENT_FILE.exists():
        EVENT_FILE.unlink()


@contextmanager
def isolated_event_file():
    backup = EVENT_FILE.read_bytes() if EVENT_FILE.exists() else None
    reset_event_file()
    try:
        yield
    finally:
        reset_event_file()
        if backup is not None:
            EVENT_FILE.parent.mkdir(parents=True, exist_ok=True)
            EVENT_FILE.write_bytes(backup)


def start_agent(event_mode: str) -> subprocess.Popen:
    env = os.environ.copy()
    env.update({
        "AGENT_PORT": str(AGENT_PORT),
        "WEB_BACKEND_URL": "http://127.0.0.1:28080",
        "ALGO_SERVICE_URL": "http://127.0.0.1:28080",
        "LLM_BASE_URL": "http://127.0.0.1:28081/v1",
        "LLM_API_KEY": "fake-key",
        "LLM_MODEL": "fake-model",
        "REDIS_URL": "redis://127.0.0.1:16399/0",  # 故意指向空端口，验证自动降级为内存
        "INTERNAL_EVENT_URL": "http://127.0.0.1:28080/internal/agent-events" if event_mode == "internal" else "",
    })
    proc = subprocess.Popen(
        [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", str(AGENT_PORT)],
        cwd=str(ROOT), env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    for _ in range(40):
        time.sleep(0.25)
        try:
            if httpx.get(f"{BASE}/agent/health", timeout=1).status_code == 200:
                return proc
        except httpx.HTTPError:
            continue
    proc.kill()
    raise SystemExit("agent-service failed to start")


def stop_agent(proc: subprocess.Popen) -> None:
    proc.terminate()
    try:
        proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        proc.kill()


def h(uid: int) -> dict:
    return {"X-User-Id": str(uid), "X-Username": f"tester{uid}", "X-User-Role": "USER",
            "Authorization": "Bearer fake-jwt"}


def post(path: str, payload: dict, uid: int | None = 2):
    headers = h(uid) if uid is not None else {}
    return httpx.post(f"{BASE}{path}", json=payload, headers=headers, timeout=15)


def phase_internal() -> None:
    print("\n========== 阶段一：事件上报到组员2内部接口 ==========")
    reset_event_file()
    fs.RECEIVED_EVENTS.clear()
    proc = start_agent("internal")
    try:
        r = httpx.get(f"{BASE}/agent/health")
        check(r.status_code == 200 and r.json()["data"]["llmMode"] == "real", "health 接口 / 真实LLM模式")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "你好"}, uid=None)
        check(r.status_code == 403, "缺少 X-User-Id 头被拒绝(403)")

        r = httpx.get(f"{BASE}/agent/hint-state", params={"sceneId": "sqli-java-spring"}, headers=h(2))
        state = r.json()["data"]
        check(r.status_code == 200 and state["hintCount"] == 0 and state["level"] == 1 and state["shouldComplete"] is False,
              "初始提示状态可按 sceneId 查询: " + str(state))

        r = post("/agent/hint", {"sceneId": "sqli-java-spring", "message": "LLM_FAIL"})
        check(r.status_code == 502, "LLM 失败时 hint 返回 502")
        r = httpx.get(f"{BASE}/agent/hint-state", params={"sceneId": "sqli-java-spring"}, headers=h(2))
        check(r.json()["data"]["hintCount"] == 0, "LLM 失败不消耗提示次数")

        # 1) ReAct 双轮工具调用
        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "我卡住了，怎么办", "sessionId": "s1"})
        body = r.json()["data"]
        names = [t["name"] for t in body["toolCalls"]]
        check(r.status_code == 200 and names == ["get_scene_activity", "get_hint_state"], "chat 触发两轮工具调用: " + str(names))
        check("behaviorLogs" in body["answer"] and "admin' --" in body["answer"], "工具读到了用户payload行为日志")
        check("FAKE-LLM" in body["answer"], "最终回答来自大模型汇总")

        # 2) 会话记忆：同一 sessionId 再问一次，模型上下文里应带上上一轮问答
        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "再说详细点", "sessionId": "s1"})
        check(r.status_code == 200, "同一 sessionId 第二轮对话成功")
        contents = [m.get("content") or "" for m in fs.LAST_LLM_MESSAGES]
        check(any("我卡住了，怎么办" in c for c in contents) and any("FAKE-LLM" in c for c in contents),
              "会话历史被带入大模型上下文(多轮记忆)")

        # 3) 其他工具
        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "接下来练什么", "sessionId": "s2"})
        check("get_recommendations" in [t["name"] for t in r.json()["data"]["toolCalls"]]
              and "xss-node-express" in r.json()["data"]["answer"], "推荐工具 get_recommendations")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "帮我启动环境", "sessionId": "s2"})
        check("sqli-java-spring" in fs.LAUNCH_CALLS, "启动工具 launch_scene_instance 调用了 /launch")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "帮我释放实例", "sessionId": "s2"})
        check("inst-001" in fs.DELETE_CALLS, "释放工具 stop_scene_instance 调用了 DELETE /api/instances/{id}")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "生成我的学习报告", "sessionId": "s2"})
        check("get_learning_report" in [t["name"] for t in r.json()["data"]["toolCalls"]]
              and "已完成 0 个场景" in r.json()["data"]["answer"], "学习报告工具 get_learning_report")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "平台有哪些场景", "sessionId": "s2"})
        check("list_my_scenarios" in [t["name"] for t in r.json()["data"]["toolCalls"]]
              and "xss-node-express" in r.json()["data"]["answer"], "场景列表工具 list_my_scenarios")

        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "提示次数还剩多少", "sessionId": "s2"})
        check("get_hint_state" in [t["name"] for t in r.json()["data"]["toolCalls"]], "提示状态工具 get_hint_state")

        # 4) 代完成门槛：未达 3 级提示，即使客户端传 force=true 也不能绕过
        r = post("/agent/complete", {"sceneId": "sqli-java-spring"}, uid=99)
        check(r.status_code == 403 and "需达到" in r.json()["message"], "未达提示门槛时代完成被拒(403)")
        r = post("/agent/complete", {"sceneId": "sqli-java-spring", "force": True}, uid=99)
        check(r.status_code == 403, "客户端 force=true 不能绕过代完成门槛(403)")

        # 5) 分级提示状态机：1 -> 2 -> 3
        levels = []
        for _ in range(3):
            r = post("/agent/hint", {"sceneId": "sqli-java-spring", "message": "为什么总报错"})
            d = r.json()["data"]
            levels.append((d["level"], d["hintCount"], d["shouldComplete"]))
        check(levels == [(1, 1, False), (2, 2, False), (3, 3, True)], "分级提示 1→2→3 且第3级提示引导代完成: " + str(levels))
        r = httpx.get(f"{BASE}/agent/hint-state", params={"sceneId": "sqli-java-spring"}, headers=h(2))
        state = r.json()["data"]
        check(r.status_code == 200 and state["hintCount"] == 3 and state["shouldComplete"] is True,
              "提示次数可通过 hint-state 恢复: " + str(state))
        r = post("/agent/hint", {"sceneId": "sqli-java-spring"})
        check(r.json()["data"]["level"] == 3 and r.json()["data"]["hintCount"] == 4, "超过3次提示等级封顶在3")

        # 6) 代完成报告
        r = post("/agent/complete", {"sceneId": "sqli-java-spring"})
        d = r.json()["data"]
        for heading in ("### 1. 漏洞原理", "### 2. 利用链拆解", "### 3. Payload 分析", "### 4. 修复建议"):
            check(heading in d["report"], f"代完成报告包含章节 {heading}")
        check(d["scorePenalty"] is True and d["hintCount"] == 4, "代完成返回扣分标记与提示次数")

        # 7) 事件上报校验
        time.sleep(0.3)
        types = [e.get("type") for e in fs.RECEIVED_EVENTS]
        check(types.count("hint_use") == 4 and types.count("agent_complete") == 1 and types.count("ai_chat") >= 7,
              "事件已上报组员2内部接口: " + str({t: types.count(t) for t in set(types)}))
        ev = [e for e in fs.RECEIVED_EVENTS if e.get("type") == "agent_complete"][0]
        check(ev["userId"] == 2 and ev["sceneId"] == "sqli-java-spring" and "report" in ev and "ts" in ev
              and ev.get("scorePenalty") is True and str(ev.get("eventId", "")).startswith("agt-"),
              "agent_complete 事件字段完整(userId/sceneId/report/ts/scorePenalty/eventId)")
        check(fs.RECEIVED_INTERNAL_TOKENS and all(t == "fdtest-internal-dev-token" for t in fs.RECEIVED_INTERNAL_TOKENS),
              "内部事件上报携带 X-Internal-Token")
    finally:
        stop_agent(proc)


def phase_fallback() -> None:
    print("\n========== 阶段二：无内部接口时事件落本地 JSONL ==========")
    reset_event_file()
    proc = start_agent("fallback")
    try:
        r = post("/agent/chat", {"sceneId": "sqli-java-spring", "message": "帮我看看日志", "sessionId": "s9"})
        check(r.status_code == 200, "降级模式 chat 正常")
        r = post("/agent/hint", {"sceneId": "sqli-java-spring"})
        check(r.status_code == 200, "降级模式 hint 正常")
        time.sleep(0.3)
        check(EVENT_FILE.exists(), "降级模式生成本地 data/agent_events.jsonl")
        events = [json.loads(line) for line in EVENT_FILE.read_text(encoding="utf-8").splitlines() if line.strip()]
        check({e["type"] for e in events} >= {"ai_chat", "hint_use"}, "JSONL 内含 ai_chat / hint_use 事件")
    finally:
        stop_agent(proc)


if __name__ == "__main__":
    fs.start_in_thread(fs.fake_web, 28080)
    fs.start_in_thread(fs.fake_llm, 28081)
    time.sleep(0.8)
    with isolated_event_file():
        phase_internal()
        phase_fallback()
    print(f"\n全部通过：{len(PASSED)} 项断言")
