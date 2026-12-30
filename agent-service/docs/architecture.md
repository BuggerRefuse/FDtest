# Agent 模块设计说明（组员3）

本文是课程设计报告「AI 助手与 Agent 服务」章节的素材，含架构图、时序图、状态机、接口与工具清单、与队友的契约。

## 1. 模块定位

agent-service 是平台内的独立微服务（Python / FastAPI，端口 8083），只做三件事：
1. **理解**：把用户问题、当前场景元数据与用户在平台上的真实数据组装成上下文；
2. **调用工具**：通过 Function Calling 让大模型按需调用平台已有接口（查进度、查行为日志、启停容器、取推荐、取学习报告）；
3. **生成**：按"对话 / 分级提示 / 代完成报告"三种模式产出受约束的内容，并把行为事件上报给日志与画像模块。

它**不直接访问 MySQL、不直接调 Docker、不实现推荐算法**，全部通过 HTTP 与其它微服务交互。

```mermaid
flowchart LR
    U[浏览器<br/>Vue 前端] -->|JWT| GW[FDgateway :8088]
    GW -->|/api/**| WB[web-backend :8080<br/>Spring Boot]
    GW -->|/api/assistant/** 重写为 /agent/**| AS[agent-service :8083<br/>FastAPI 本模块]
    GW -->|/agent/**| AS
    GW -->|/algo/**| AL[algo-service :8084<br/>画像/推荐 - 组员4]
    GW -->|/instance/**, /scheduler/**| SC[scheduler-service :8082<br/>容器调度 - 组员2]
    AS -->|/api/progress /api/instances /api/scenarios<br/>/api/agent/behavior-logs| WB
    AS -->|/recommendations /report/{uid}| AL
    AS -->|HTTPS /chat/completions| LLM[(大模型 API)]
    AS -->|事件上报 / 降级 JSONL| WB
```

## 2. 一次对话的时序（ReAct 循环）

```mermaid
sequenceDiagram
    participant 前端
    participant 网关 as FDgateway
    participant Agent as agent-service
    participant LLM as 大模型
    participant 平台 as web-backend / algo-service

    前端->>网关: POST /api/assistant/chat {sceneId, message, sessionId}
    网关->>网关: 校验 JWT，注入 X-User-Id / X-Username / X-User-Role
    网关->>Agent: POST /agent/chat
    Agent->>Agent: 取会话历史 + 读取场景知识 knowledge/<sceneId>.md
    Agent->>LLM: system(场景上下文+纪律) + 历史 + 用户问题 + 工具定义
    LLM-->>Agent: tool_call get_scene_activity
    Agent->>平台: GET /api/progress、/api/instances、/api/agent/behavior-logs
    平台-->>Agent: 进度、实例、payload 日志
    Agent->>LLM: role=tool 观察结果
    LLM-->>Agent: tool_call get_hint_state
    Agent-->>LLM: 提示次数/等级
    LLM-->>Agent: 最终回答（禁止直接给 payload）
    Agent->>Agent: 写会话历史、上报 ai_chat 事件
    Agent-->>网关: {code:0, data:{answer, toolCalls, sessionId}}
    网关-->>前端: JSON
```

最多循环 `MAX_TOOL_ROUNDS = 4` 轮，防止模型空转。

## 3. 分级提示状态机

```mermaid
stateDiagram-v2
    [*] --> 正常对话
    正常对话 --> L1: 调用 /agent/hint 第1次
    L1: 第一级·方向引导<br/>hintCount=1<br/>只给思路，无 payload 细节
    L1 --> L2: 第2次
    L2: 第二级·关键点纠错<br/>hintCount=2<br/>指出 payload 具体错误
    L2 --> L3: 第3次
    L3: 第三级·引导代完成<br/>hintCount>=3, shouldComplete=true<br/>仍不输出完整 payload
    L3 --> 代完成: POST /agent/complete
    代完成: 四段报告<br/>漏洞原理/利用链/Payload分析/修复建议<br/>scorePenalty=true, 上报 agent_complete
    代完成 --> [*]
```

- 计数存 Redis（key `agent:hint:{userId}:{sceneId}`），Redis 不可用自动降级进程内存（单机演示可用）。
- 提示等级封顶在 3：第 4 次及以后仍返回 level=3，但 `hintCount` 继续计数供画像统计。
- 代完成有门槛：`hintCount < 3` 返回 403；服务端不再接受客户端 `force` 绕过。
- 页面刷新后由 `GET /api/assistant/hint-state` 恢复提示次数，清空对话不会重置计数。

## 4. 接口契约（全部对外走网关 8088）

请求头统一：`Authorization: Bearer <jwt>`（网关校验后附加 `X-User-Id` 等三个头，agent-service 只认这三个头）。
响应统一：`{"code":0,"message":"ok","data":...}`；401/403/404/500 语义与平台一致。

| 网关路径 | 方法 | 请求体 | data 字段 |
|---|---|---|---|
| `/api/assistant/hint-state` | GET | query `sceneId` | `hintCount`, `level`, `shouldComplete` |
| `/api/assistant/chat` | POST | `{sceneId, message, sessionId?}` | `answer`, `toolCalls[{name,args,ok}]`, `sessionId` |
| `/api/assistant/hint` | POST | `{sceneId, message?}` | `level`, `hintCount`, `hint`, `shouldComplete` |
| `/api/assistant/complete` | POST | `{sceneId}` | `report`(Markdown), `hintCount`, `scorePenalty` |
| `/api/assistant/health` | GET | — | `service`, `llmMode` |

> 网关规则：`/api/assistant/**` 经 `RewritePath` 变为 `/agent/**` 打到 8083，与 `/agent/**` 直通等价；`/agent/**` 在网关的受保护路径内，所以必须带 JWT。

## 5. 工具清单（Function Calling）

| # | 工具 | 触发场景 | 下游接口 | 失败兜底 |
|---|---|---|---|---|
| 1 | `get_scene_activity` | 几乎每次对话第一步 | `GET /api/progress`、`GET /api/instances`、`GET /api/agent/behavior-logs`、本服务事件 | 字段返回 error 文本，模型据此说明"暂时读不到" |
| 2 | `list_my_scenarios` | "有哪些场景/我还没做哪个" | `GET /api/scenarios` | 同上 |
| 3 | `launch_scene_instance` | "帮我启动环境" | `POST /api/scenarios/{id}/launch` | 同上 |
| 4 | `stop_scene_instance` | "释放/关掉实例" | 先查实例，再 `DELETE /api/instances/{id}` | 无实例时返回 `stopped:false` |
| 5 | `get_recommendations` | "接下来练什么" | `GET {algo}/recommendations?userId=&topK=` | 服务未上线返回 error，模型自然语言说明 |
| 6 | `get_hint_state` | "我还能提示几次" | 本地 Redis/内存计数 | — |
| 7 | `get_learning_report` | "生成/看看我的学习报告" | `GET {algo}/report/{userId}` | 同上 |

## 6. 会话与状态

| 数据 | 存储 | Key | 过期 |
|---|---|---|---|
| 会话历史（最近 12 条 user/assistant） | Redis List / 内存 | `agent:session:{uid}:{sceneId}:{sessionId}` | 6 小时 |
| 提示计数 | Redis String / 内存 | `agent:hint:{uid}:{sceneId}` | 永久（场景重置时清） |
| 代完成标记 | Redis String / 内存 | `agent:completed:{uid}:{sceneId}` | 永久 |
| 行为事件 | web-backend 内部接口，失败落 `data/agent_events.jsonl` | — | — |

## 7. 与队友的契约与当前缺口

| 项 | 现状 | 约定 |
|---|---|---|
| 行为日志查询 `GET /api/agent/behavior-logs?sceneId=` | 仓库暂无，服务会先探测该路径与 `/internal/behavior-logs`，都 404 则 `behaviorLogs=null` | 组员2 上线后无需改 Agent 代码，自动生效；返回数组元素含 `payload / passed / submitTime / instanceId` |
| 事件上报 `POST /internal/agent-events` | 请求头携带 `X-Internal-Token`（环境变量 `INTERNAL_TOKEN`）；未配置/失败时写本地 JSONL | 配 `INTERNAL_EVENT_URL` 即切换；事件体：`{ts,type,userId,sceneId,message,answer?,toolCalls?,level?,hintCount?,hint?,report?,sessionId?}`，`type ∈ {ai_chat, hint_use, agent_complete}` |
| 推荐 / 报告接口（组员4） | 按 `GET /recommendations` 与 `GET /report/{uid}` 调用 | 若走网关 `/algo/**`（StripPrefix=1），把 `ALGO_SERVICE_URL` 指向网关即可对齐 `/recommendations` |
| 场景教学知识 | `knowledge/<id>.md` 覆盖 15 个场景：6 个已按组员1 落地代码校准，9 个按 `meta.json` 预判（状态见 `knowledge/README.md`） | 剩余 9 个场景代码落地后按同格式校准 |

## 8. 安全设计点（答辩常问）

- **身份不可伪造**：不接收前端传的 userId；只信任网关注入的 `X-User-*`。直连 8083 没带头直接 403。
- **工具即边界**：所有写操作（启动/释放实例）走用户自己的 JWT 透传，权限仍是用户本人，Agent 无法越权。
- **Prompt 约束分层**：系统提示 + 分级模板双重约束，禁止 L1/L2 阶段输出完整 payload；知识文件明确标注"仅给 AI 参考，禁止整段输出"。
- **可观测**：每次对话/提示/代完成都落事件，含工具调用轨迹，便于画像与审计。
- **降级可用**：无 LLM key → mock；无 Redis → 内存；无内部事件接口 → JSONL；无 algo-service → 工具返回 error 由模型兜底。