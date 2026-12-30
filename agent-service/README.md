# agent-service（组员3：AI 助手与 Agent 服务）

FDtest 安全实训平台的智能助手微服务：FastAPI + OpenAI 兼容大模型 + Function Calling（ReAct）。
可直接合并进 `FDtest/agent-service/` 一起提交。

## 1. 与现有仓库的对齐点（已核对 FDtest 网关配置）

| 项 | 仓库现状 | 本服务对应 |
|---|---|---|
| 监听端口 | 网关 `AGENT_SERVICE_URI` 默认 `http://localhost:8083` | `AGENT_PORT=8083` |
| 对外路径 | `/api/assistant/**` → RewritePath → `/agent/**`；`/agent/**` 也直通 8083 | 只实现 `/agent/**` |
| 鉴权 | 网关校验 JWT 后注入 `X-User-Id` / `X-Username` / `X-User-Role` | 只从这三个头取身份，不收前端传的 userId；缺头 403 |
| 响应格式 | `{code, message, data}` | 统一 `ok()/fail()` |
| 契约预留接口 | `POST /api/assistant/chat` | 落到 `POST /agent/chat` |

## 2. 已实现接口

| 方法 | 路径（网关外） | 说明 |
|---|---|---|
| GET | `/agent/health` | 健康检查，返回真实/ mock 大模型模式 |
| POST | `/agent/chat` | ReAct 对话：多轮工具调用 + 会话记忆（同 sessionId 保留最近 12 条，6 小时过期） |
| POST | `/agent/hint` | 分级提示：第 1 次=方向引导，第 2 次=关键点纠错，第 3 次=引导代完成（等级封顶 3，次数继续计数） |
| POST | `/agent/complete` | 代完成：提示次数 <3 返回 403；输出四段报告并上报 `agent_complete`（`scorePenalty=true`） |

经网关调用示例：

```bash
TOKEN=$(curl -s -X POST http://localhost:8088/api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"tester01","password":"test123456"}' | python -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")

curl -s -X POST http://localhost:8088/api/assistant/chat \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"sceneId":"sqli-java-spring","message":"这个注入我怎么老是报错","sessionId":"s1"}'
```

## 3. Agent 工具清单（7 个）

| 工具 | 作用 | 下游 |
|---|---|---|
| `get_scene_activity` | 进度 + 实例状态 + 行为日志(payload) + Agent 历史事件 | `GET /api/progress`、`/api/instances`、`/api/agent/behavior-logs` |
| `list_my_scenarios` | 全部场景与通关情况 | `GET /api/scenarios` |
| `launch_scene_instance` | 启动当前场景靶场 | `POST /api/scenarios/{id}/launch` |
| `stop_scene_instance` | 释放当前场景实例 | `DELETE /api/instances/{id}` |
| `get_recommendations` | 下一步练习推荐 | algo-service `/recommendations` |
| `get_learning_report` | 学习报告 | algo-service `/report/{userId}` |
| `get_hint_state` | 当前提示次数与等级 | Redis / 内存 |

## 4. 启动

```bash
cd agent-service
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env      # 填 LLM_API_KEY（DeepSeek 等任意 OpenAI 兼容接口）
python3 -m uvicorn app.main:app --host 0.0.0.0 --port 8083
```

未填 `LLM_API_KEY` 时走 mock 模式：接口结构、首轮工具调用、提示等级、事件落盘均真实生效，回答文本为占位。

## 5. 测试

```bash
python3 tests/e2e_test.py     # 27 项断言，无需 MySQL/Redis/大模型 key
```

假 web-backend + 假大模型 + 真实 agent-service 进程，覆盖鉴权、7 个工具、多轮记忆、分级提示状态机、代完成门槛、事件上报与降级。详见 `docs/testing.md`。

## 6. 目录

```
agent-service/
├── app/
│   ├── main.py            FastAPI 入口与四个接口
│   ├── deps.py            从 X-User-* 请求头解析当前用户
│   ├── config.py          环境变量
│   ├── llm.py             OpenAI 兼容客户端 + mock
│   ├── agent.py           ReAct 循环、7 个工具、提示与代完成
│   ├── platform_client.py 对 web-backend / algo-service 的 HTTP 调用 + 行为日志适配器
│   ├── knowledge.py       读取场景 meta.json 与 knowledge/<id>.md
│   ├── prompts.py         全部 Prompt 模板
│   └── store.py           提示等级 + 会话历史（Redis/内存）+ 事件上报/JSONL 降级
├── knowledge/             15 个场景教学知识 md（6 个按已落地代码校准，9 个按 meta.json 预判）+ README 索引
├── tests/                 fake_services.py + e2e_test.py
├── docs/
│   ├── architecture.md            架构图/时序图/状态机/接口与契约
│   ├── prompts-and-sample-report.md  Prompt 全文与代完成报告样例
│   ├── testing.md                 测试记录（27 项实测输出）
│   └── 答辩学习指南.md             学习清单 + 高频追问答案骨架
├── data/                  事件 JSONL 降级落盘目录
├── requirements.txt / .env.example / Dockerfile
```

## 7. 与队友的契约（已按"自动适配 + 降级"处理）

1. **行为日志查询**：服务会自动探测 `GET /api/agent/behavior-logs?sceneId=` 与 `GET /internal/behavior-logs?userId=&sceneId=`；都不存在时 `behaviorLogs=null`，模型据此说明暂时读不到。组员2 上线后无需改 Agent 代码，返回数组元素含 `payload / passed / submitTime / instanceId` 即可。
2. **Agent 事件上报**：配 `INTERNAL_EVENT_URL` 则 POST（`{ts,type,userId,sceneId,...}`，`type ∈ ai_chat/hint_use/agent_complete`）；未配置或失败写 `data/agent_events.jsonl`，供组员4 画像合并。
3. **推荐/报告接口**：暂按 `GET {ALGO_SERVICE_URL}/recommendations?userId=&topK=`、`GET {ALGO_SERVICE_URL}/report/{userId}` 调用；若走网关 `/algo/**`（StripPrefix=1），把 `ALGO_SERVICE_URL` 设为网关地址即可。
4. **场景教学知识**：`knowledge/<id>.md` 已覆盖全部 15 个场景（sqli/cmdi/deserialize/file-upload/ssrf/xss 已按组员1 落地代码与 README 校准；其余 9 个为基于 `meta.json` 的预判，场景落地后按同格式校准）。