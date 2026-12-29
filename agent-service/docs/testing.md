# 测试记录（组员3 模块）

## 1. 测试策略

没有 MySQL / Redis / Docker / 真实大模型 key 的情况下，用**测试替身（Test Double）**完成离线端到端验证：

| 真实依赖 | 测试替身 | 说明 |
|---|---|---|
| web-backend（组员2） | `tests/fake_services.py` 中的 `fake_web`（端口 28080） | 按 `shared/api-contract.md` 的统一响应格式返回 scenarios/progress/instances/behavior-logs，并记录收到的 `/launch`、`DELETE`、`/internal/agent-events` 调用 |
| algo-service（组员4） | 同上（同端口挂 `/recommendations`、`/report/{uid}`） | 验证推荐与学习报告两个工具 |
| 大模型 API | `fake_llm`（端口 28081，OpenAI 兼容 `/v1/chat/completions`） | 按脚本返回 `tool_calls`，两轮工具调用后汇总观察结果；对提示/代完成返回固定文案 |
| Redis | 指向空端口 `redis://127.0.0.1:16399/0` | 验证连接失败自动降级进程内存 |

被测对象是**真实启动的 agent-service 进程**（uvicorn，端口 28083），通过 HTTP 黑盒调用，和网关调用方式一致（手动带 `X-User-Id` 头模拟网关注入）。

## 2. 执行方式

```bash
cd agent-service
python3 tests/e2e_test.py
```

## 3. 实测结果（2026-12-29，全部通过 27 项）

```text
========== 阶段一：事件上报到组员2内部接口 ==========
[PASS] health 接口 / 真实LLM模式
[PASS] 缺少 X-User-Id 头被拒绝(403)
[PASS] chat 触发两轮工具调用: ['get_scene_activity', 'get_hint_state']
[PASS] 工具读到了用户payload行为日志
[PASS] 最终回答来自大模型汇总
[PASS] 同一 sessionId 第二轮对话成功
[PASS] 会话历史被带入大模型上下文(多轮记忆)
[PASS] 推荐工具 get_recommendations
[PASS] 启动工具 launch_scene_instance 调用了 /launch
[PASS] 释放工具 stop_scene_instance 调用了 DELETE /api/instances/{id}
[PASS] 学习报告工具 get_learning_report
[PASS] 场景列表工具 list_my_scenarios
[PASS] 提示状态工具 get_hint_state
[PASS] 未达提示门槛时代完成被拒(403)
[PASS] 分级提示 1→2→3 且第3级提示引导代完成: [(1, 1, False), (2, 2, False), (3, 3, True)]
[PASS] 超过3次提示等级封顶在3
[PASS] 代完成报告包含章节 ### 1. 漏洞原理
[PASS] 代完成报告包含章节 ### 2. 利用链拆解
[PASS] 代完成报告包含章节 ### 3. Payload 分析
[PASS] 代完成报告包含章节 ### 4. 修复建议
[PASS] 代完成返回扣分标记与提示次数
[PASS] 事件已上报组员2内部接口: {'agent_complete': 1, 'hint_use': 4, 'ai_chat': 8}
[PASS] agent_complete 事件字段完整(userId/sceneId/report/ts)

========== 阶段二：无内部接口时事件落本地 JSONL ==========
[PASS] 降级模式 chat 正常
[PASS] 降级模式 hint 正常
[PASS] 降级模式生成本地 data/agent_events.jsonl
[PASS] JSONL 内含 ai_chat / hint_use 事件

全部通过：27 项断言
```

## 4. 测试结论

| 需求点 | 验证方式 | 结果 |
|---|---|---|
| 只信任网关注入身份 | 不带 `X-User-Id` 调 chat → 403 | 通过 |
| ReAct 多轮工具调用 | 一次对话内连续 2 个 tool_call，final answer 基于观察结果 | 通过 |
| 解题状态判断依赖真实数据 | 工具返回的 progress + behaviorLogs 出现在模型上下文 | 通过 |
| 多轮会话记忆 | 同 sessionId 第二次请求的 messages 含上一轮问答（fake_llm 记录） | 通过 |
| 7 个工具均可用 | 逐条触发并断言下游调用发生 | 通过 |
| 分级提示 | 1→2→3 递增，第 3 级 `shouldComplete=true`，超出封顶 | 通过 |
| 代完成门槛 | 未到 3 级 → 403；到达后 → 四段报告 + `scorePenalty=true` | 通过 |
| 事件上报 | 内部接口收到 `hint_use×4 / agent_complete×1 / ai_chat×8`；无接口时落 JSONL | 通过 |
| Redis 不可用降级 | 测试进程用空端口，提示计数与会话仍工作 | 通过 |

## 5. 尚未覆盖（需要联调时补测）

1. **经网关 8088 走一遍**：需要组员2 启动 gateway + web-backend + MySQL/Redis；重点确认 `/api/assistant/chat` 的 RewritePath 与 `X-User-Id` 透传（网关代码已核对，但未实际跑）。
2. **真实大模型**：填写 `LLM_API_KEY` 后用真实场景跑一遍，检查提示是否越级、回答是否引用日志（本测试只验证调用链与格式）。
3. **真实 web-backend 的 `/api/agent/behavior-logs`**：该接口目前仓库里不存在，属于与组员2 待对齐项；上线后重跑本脚本应自动生效。
4. **并发**：多用户同时对话时 Redis 计数隔离（key 含 userId，逻辑上已隔离，未压测）。