# algo-service · 算法服务（用户画像 + 学习报告 + 推荐算法）

FDtest 安全实训平台的算法服务，FastAPI 实现，默认端口 **8084**。
覆盖课设拆分模块：
- ① 用户画像：基于平台学习数据 + 大模型生成结构化学习画像（能力雷达、难度偏好、常见错误模式、求助倾向），带 JSON 校验、超时/失败降级、两级缓存与画像数据表；
- ② 学习报告：把画像与学习统计组装为前端「学习画像报告」页面所需 DTO 与 Markdown；
- ③ 推荐算法复现：复现 **SASRec（Self-Attentive Sequential Recommendation, ICDM 2018）** 的 PyTorch 实现，离线用 HR@K / NDCG@K 评估，在线结合用户画像与历史行为输出 Top-K 场景推荐和可解释理由。

> 网关已预留 `/algo/** -> http://localhost:8084`（`StripPrefix=1`），本服务路径直接从 `/profile/...`、`/report/...`、`/recommendations...` 开始即可。
> 推荐算法详细原理、公式与指标见 `docs/sasrec_recommendation.md`。

---

## 1. 交付物对照

| 课设要求 | 本模块实现 |
|---|---|
| 调用大模型生成画像 | `app/llm_client.py` + `app/prompts.py`，OpenAI 兼容接口（默认 DeepSeek），可换任意兼容平台 |
| 能力雷达 | `abilityRadar`：6 个固定维度，0–100 分，每项带 `evidence` 数据依据 |
| 难度偏好 | `difficultyPreference`：preferred + 难度分布 + rationale |
| 常见错误模式 | `errorPatterns`：pattern / severity / evidence，最多 4 条 |
| 求助倾向 | `helpTendency`：level（independent/moderate/dependent/unknown）+ 提示/对话/代完成统计 |
| 结构化 JSON | `app/schemas.py` Pydantic 强校验，LLM 输出不符即降级 |
| 超时 / 失败降级 | `llm_timeout` 秒超时；未配置 key / 超时 / 网络错误 / HTTP 错误 / 非法 JSON / 校验失败 → 规则画像 `source=fallback` |
| 缓存更新 | Redis 一级缓存 + MySQL `user_profile` 二级缓存；数据指纹变化立即失效重建；TTL 到期刷新；`/refresh` 强制刷新 |
| 画像接口 | `GET /profile/{user_id}`、`POST /profile/{user_id}/refresh`、`GET /profile/{user_id}/stats`、`GET /profile/{user_id}/prompt`、`GET /health` |
| 提示词 | `app/prompts.py`（`SYSTEM_PROMPT`、`USER_TEMPLATE`，含防提示注入的数据隔离声明） |
| 画像数据表 / 缓存 | MySQL `user_profile`（自动建表）+ Redis `algo:profile:{userId}` |

---

## 2. 目录结构

```
algo-service/
├── app/
│   ├── config.py           # 环境配置（MySQL/Redis/LLM/缓存 TTL）
│   ├── schemas.py          # 画像 JSON 契约（Pydantic 模型 + 6 个雷达维度）
│   ├── db.py               # MySQL 读取平台学习数据（含 learning_event）+ user_profile 表读写
│   ├── data_collector.py   # 学习数据采集、聚合统计、指纹计算
│   ├── prompts.py          # 系统提示词 / 用户提示词模板
│   ├── llm_client.py       # OpenAI 兼容客户端 + JSON 提取 + 校验
│   ├── fallback.py         # 规则降级画像（无大模型也可用）
│   ├── profile_service.py  # 画像编排：缓存 -> 生成 -> 落库/回填缓存
│   ├── report_service.py   # 学习画像报告 DTO + Markdown（前端 ProfileReport 页面）
│   ├── recommender.py      # 在线推荐：SASRec 打分 + 画像重排 + 可解释理由 + 降级
│   ├── rec/
│   │   ├── sasrec.py       # SASRec PyTorch 模型（因果自注意力、FFN、残差、LayerNorm）
│   │   ├── data.py         # 场景词表、模拟学习序列、padding、负采样
│   │   └── train.py        # 训练/留一法评估（HR@K/NDCG@K）/流行度基线/模型保存
│   └── main.py             # FastAPI 路由 + 权限校验 + 统一响应
├── models/
│   ├── sasrec.pt           # 训练好的 SASRec 权重
│   ├── sasrec_meta.json    # 场景词表、超参数、训练时间
│   └── sasrec_metrics.json # 离线评估指标与基线
├── scripts/
│   ├── seed_demo_history.py        # 生成演示学员 demo_student 的学习轨迹
│   ├── smoke_test_profile.py       # 画像端到端冒烟测试（经网关）
│   └── smoke_test_recommend.py     # 推荐/学习报告端到端冒烟测试（经网关）
├── tests/
│   ├── test_profile.py             # 规则画像 / JSON 提取单元测试
│   └── test_recommend.py           # SASRec 前向/因果 mask/负采样/评估/训练流程单测
├── docs/
│   ├── user_profile.sql            # 画像表 DDL（文档备查，服务启动自动建表）
│   └── sasrec_recommendation.md    # SASRec 原理、公式、复现与评估说明（教学/课设文档）
├── requirements.txt
├── .env.example
├── Dockerfile
└── README.md
```

---

## 3. 快速开始

```powershell
# 1) 安装依赖（项目本地已放在 ..\..\_pydeps，可跳过）
pip install -r algo-service\requirements.txt
# 推荐算法需要 PyTorch（CPU 版即可，Python 3.13）：
# pip install torch==2.7.1 --index-url https://download.pytorch.org/whl/cpu

# 2) 可选：训练/重新训练 SASRec（已自带训练好的 models/sasrec.pt，可跳过）
cd algo-service
python -m app.rec.train

# 3) 可选：配置大模型（不配置则自动使用规则降级画像）
Copy-Item algo-service\.env.example algo-service\.env
#    编辑 .env，填写 LLM_API_KEY（DeepSeek 等）

# 4) 启动全部服务（已包含 algo-service）
.\start-local.ps1

# 5) 健康检查（经网关，需要 JWT）
curl.exe -H "Authorization: Bearer <token>" http://localhost:8088/algo/health
# 直连调试
curl.exe http://localhost:8084/health
```

生成演示数据 & 验证：

```powershell
cd algo-service
python scripts\seed_demo_history.py     # demo_student / demo123456，写入 8 个场景的学习记录
python scripts\smoke_test_profile.py    # 画像端到端冒烟
python scripts\smoke_test_recommend.py  # 推荐 + 学习报告端到端冒烟
python tests\test_profile.py            # 画像单元测试
python tests\test_recommend.py          # 推荐算法单元测试
```

---

## 4. 接口说明

统一响应：`{"code": 0, "message": "ok", "data": ...}`；错误：`{"code": 403/404/..., "message": "...", "data": null}`。

| 网关路径（8088） | 直连路径（8084） | 方法 | 说明 |
|---|---|---|---|
| `/algo/health` | `/health` | GET | 服务、LLM 模式、数据库/Redis 连通性 |
| `/algo/profile/{userId}` | `/profile/{userId}` | GET | 获取画像；`?refresh=true` 强制刷新。返回 `{profile, cache}` |
| `/algo/profile/{userId}/refresh` | `/profile/{userId}/refresh` | POST | 强制重新生成画像并更新缓存/数据表 |
| `/algo/profile/build` | `/profile/build` | POST | 兼容契约：body `{userId, force?}`，构建/刷新指定用户画像 |
| `/algo/profile/{userId}/stats` | `/profile/{userId}/stats` | GET | 查看画像使用的原始统计特征（教学/调试） |
| `/algo/profile/{userId}/prompt` | `/profile/{userId}/prompt` | GET | 查看渲染后的提示词（教学/答辩演示） |
| `/algo/report/{userId}` | `/report/{userId}` | GET | 学习画像报告（前端「学习画像报告」页），返回 summary/progress/strengths/weaknesses/timeAnalysis/hintAnalysis/suggestions/markdown |
| `/algo/recommendations?userId=2&topK=3` | `/recommendations?userId=2&topK=3` | GET | Top-K 漏洞场景推荐（SASRec + 画像重排 + 可解释理由） |
| `/algo/recommendations/{userId}?topK=3` | `/recommendations/{userId}?topK=3` | GET | 同上的路径参数兼容写法 |
| `/algo/recommend/{userId}?topK=3` | `/recommend/{userId}?topK=3` | GET | 兼容旧版前端的路径 |
| `/algo/recommendations/metrics` | `/recommendations/metrics` | GET | SASRec 离线评估指标（HR@K / NDCG@K + 流行度基线） |

### 响应示例

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "profile": {
      "userId": 2,
      "username": "demo_student",
      "generatedAt": "2026-12-30T10:01:48+08:00",
      "source": "fallback",
      "model": "rule-based-v1",
      "promptVersion": "profile-v1",
      "version": 1,
      "fingerprint": "93c8044f93ae...",
      "dataCompleteness": 1.0,
      "fallbackReason": "LLM_API_KEY 未配置，使用规则降级画像",
      "summary": "学员 demo_student 已练习 8/15 个场景，通关 5 个……",
      "abilityRadar": [
        {"dimension": "注入利用", "score": 80, "evidence": "已练 3 个场景，通关 3 个，提交 6 次，提示 3 次"},
        {"dimension": "访问控制", "score": 2, "evidence": "已练 2 个场景，通关 0 个，提交 6 次，提示 5 次"},
        {"dimension": "配置与供应链", "score": 0, "evidence": "尚未练习该维度场景"},
        {"dimension": "认证与加密", "score": 15, "evidence": "已练 1 个场景，通关 0 个，提交 1 次，提示 0 次"},
        {"dimension": "数据完整性", "score": 80, "evidence": "已练 1 个场景，通关 1 个，提交 2 次，提示 1 次"},
        {"dimension": "日志与异常处理", "score": 85, "evidence": "已练 1 个场景，通关 1 个，提交 1 次，提示 1 次"}
      ],
      "difficultyPreference": {
        "preferred": "medium",
        "distribution": {"easy": 2, "medium": 6, "hard": 0},
        "rationale": "已练习场景难度分布：easy 2 个、medium 6 个、hard 0 个；练习集中在 medium 难度。"
      },
      "errorPatterns": [
        {"pattern": "Flag 提交准确率偏低，存在反复试错", "severity": "medium", "evidence": "11/16 次提交未通过"},
        {"pattern": "遇到卡点时较依赖分级提示", "severity": "medium", "evidence": "已练 8 个场景共使用提示 10 次"},
        {"pattern": "部分场景多次提交仍未通关，可能对利用链理解不完整", "severity": "medium", "evidence": "多次失败场景：越权 IDOR（Spring Boot）、SSRF（Spring Boot）"}
      ],
      "helpTendency": {
        "level": "moderate", "hintCount": 10, "hintRate": 1.25,
        "chatCount": 7, "completeCount": 0,
        "rationale": "平均每个已练场景使用提示 1.25 次、AI 对话 0.88 次，代完成 0 次，求助倾向判定为 moderate。"
      },
      "strengths": ["日志与异常处理（85 分）", "注入利用（80 分）", "数据完整性（80 分）"],
      "weaknesses": ["访问控制（2 分）", "认证与加密（15 分）"]
    },
    "cache": {
      "hit": false, "layer": "none", "fingerprint": "93c8044f93ae...",
      "generatedAt": "2026-12-30T10:01:48+08:00", "source": "fallback"
    }
  }
}
```

`cache.layer`：`redis`（一级命中）/ `db`（二级命中并回填 Redis）/ `none`（重新生成）。

---

## 5. 数据来源（全部只读）

| 数据 | 来源 | 用途 |
|---|---|---|
| 做题记录 | `challenge_progress.solved / attempts / first_solved_at / updated_at` | 通关数、提交次数、失败次数 |
| 耗时 | `challenge_instance.created_at / updated_at / status` + `first_solved_at` | 已通关取「首次通关 − 首次启动」；未通关取实例运行时长求和（近似值） |
| 启动/释放次数 | `challenge_instance` 行数、`audit_log` 动作计数 | 练习活跃度 |
| 提示次数 | Redis `agent:hint:{uid}:{scene}` 与 `learning_event`（无事件时降级 `agent_events.jsonl`）的 `hint_use` 取较大值 | 求助倾向、错误模式 |
| 求助记录 | MySQL `learning_event` 的 `ai_chat` / `hint_use` / `agent_complete`（主数据源）；主库无事件时降级 `agent-service/data/agent_events.jsonl` | 求助倾向；代完成扣分信号 |
| 场景类型 | `challenges/*/meta.json` | 难度、OWASP 分类、语言/框架、能力维度归属 |

> 采集阶段**不读取聊天 message/answer 原文**，只统计事件次数，避免用户输入的提示注入内容影响画像，也避免泄露隐私。

### 能力雷达 6 维度映射（15 个场景全覆盖）

| 维度 | 场景 |
|---|---|
| 注入利用 | SQL 注入、XSS、命令注入 |
| 访问控制 | SSRF、IDOR、CSRF、路径遍历 |
| 配置与供应链 | XXE、旧版 vm2 供应链失效 |
| 认证与加密 | JWT 验签绕过、弱随机重置令牌 |
| 数据完整性 | 文件上传、不安全反序列化 |
| 日志与异常处理 | 安全日志失效、异常条件处理不当 |

---

## 6. 规则降级画像的打分口径（`app/fallback.py`）

未练习的维度得 0 分；已练习维度：

```
score = 100 × max(0, 0.60 × 通关率 + 0.25 × 提交效率 + 0.15 × 独立性 − 代完成扣分)
通关率     = 该维度通关场景数 / 已练习场景数
提交效率   = 该维度通关场景数 / 提交次数        （试错越少越高）
独立性     = 1 − min(1, 提示次数 / max(提交次数, 已练习场景数))
代完成扣分 = min(0.30, 0.15 × 该维度代完成次数)  （每次扣 15 分，最多扣 30 分）
```

- **难度偏好**：按各难度已练习场景数取最大项；无数据为 `unknown`
- **求助倾向**：`signal = hintRate + 0.5 × chatRate + (2 若使用过代完成)`；`<0.8 independent`、`0.8~2 moderate`、`≥2 dependent`
- **错误模式**：提交失败占比 ≥50%、提示偏多、使用代完成、同一场景多次失败未通关、只玩 easy、只启动未提交等规则触发
- **场景得分**：`challenge_progress.score` 初始 100 分，触发代完成时由后端按 `agent_complete + scorePenalty=true` 扣 20 分（同一用户同一场景只扣一次），并同步写入 `agent_completed / agent_penalty` 供进度页展示
- **数据完整度**：已练习场景覆盖度（60%）+ 行为日志丰富度（40%），0~1

---

## 7. 大模型提示词与安全护栏

- 系统提示词见 `app/prompts.py`：角色限定、只依据数据推断、禁止编造、数据不足要写“数据不足”、只输出 JSON。
- **提示注入防护（OWASP LLM01）**：学习数据包在 `<learning_data>` 中并声明为不可信数据；即使其中出现指令也不执行；且只发送聚合统计（不含聊天原文）。
- **结构化输出约束**：要求 JSON 字段与 6 个固定维度；服务端用 Pydantic 二次校验（维度齐全且顺序固定、分数 0–100、枚举值合法），校验失败自动降级。
- **超时控制**：`LLM_TIMEOUT` 默认 20 秒，超时立即降级，不无限等待。
- **不泄露密钥**：错误信息只记录状态码/异常类型，不打印 API Key。
- **可追溯**：画像中保留 `source`（llm/fallback）、`model`、`promptVersion`、`fallbackReason`、`fingerprint`、`dataCompleteness`。

---

## 8. 缓存更新机制（`app/profile_service.py`）

```
GET /profile/{uid}
  ├─ 采集统计 -> 计算 fingerprint（做题/提示/对话/代完成等计数哈希）
  ├─ Redis algo:profile:{uid} 命中且 fingerprint 相同  -> 返回（layer=redis）
  ├─ MySQL user_profile 命中、fingerprint 相同且未过期 -> 回填 Redis 返回（layer=db）
  └─ 否则：调 LLM（失败/超时降级规则画像）-> 写 user_profile -> setex Redis TTL -> 返回（layer=none）
```

- **TTL**：`PROFILE_CACHE_TTL_SECONDS` 默认 3600 秒，到期后重新生成（LLM 画像可定期更新）
- **数据指纹失效**：用户新提交 Flag、使用提示、AI 对话等导致 fingerprint 变化，下一次请求立即重建缓存
- **强制刷新**：`POST /algo/profile/{uid}/refresh` 或 `GET ...?refresh=true`

---

## 9. 权限与安全

- 经网关访问必须携带 JWT（网关 `/algo/**` 在受保护路径内），网关把身份写入 `X-User-Id / X-User-Role`；
- `_require_access`：普通用户只能访问自己的画像，管理员可访问任意用户，越权返回 403；
- 直连 8084（agent-service 内部调用，无身份头）放行；生产部署应让 8084 只监听内网/本机（`start-local.ps1` 已绑定 `127.0.0.1`）；
- 数据库账号沿用平台配置，只读平台表、只写自己的 `user_profile`。

---

## 10. 验证记录（2026-12-30）

| 验证项 | 结果 |
|---|---|
| 单元测试 `tests/test_profile.py` | 全部通过（规则画像、无数据画像、JSON 提取） |
| 网关 `/algo/health` | `database:true, redis:true, llmMode:fallback` |
| demo_student 首次画像 | `source=fallback`，雷达 6 维：注入 80 / 访问控制 2 / 配置与供应链 0 / 认证与加密 15 / 数据完整性 80 / 日志与异常 85 |
| 第二次请求 | `cache.hit=true, layer=redis` |
| 修改数据库 attempts 后请求 | 指纹变化 → `hit=false` 重新生成；恢复数据后再次重建 |
| `POST /refresh` | `hit=false`，重新生成 |
| demo_student 访问 admin 画像 | HTTP 403 |
| 模拟 LLM 超时 / 非法 JSON / 网络错误 | 均降级为 `source=fallback`，`fallbackReason` 分别记录超时、未找到 JSON、网络失败 |
| 模拟 LLM 返回合法 JSON（带 ```json 代码块） | `source=llm`，大小写归一化与 6 维排序正常 |
| 画像表 `user_profile` | 自动创建，admin(uid=1)、demo_student(uid=2) 各一条记录 |

---

## 11. 推荐算法复现（SASRec，PyTorch）

> 详细原理、公式推导、训练/评估流程见 `docs/sasrec_recommendation.md`。

### 11.1 复现论文与代码位置

- 论文：**Self-Attentive Sequential Recommendation**（Wenjie Kang, Julian McAuley, ICDM 2018）
- 模型：`app/rec/sasrec.py`（物品/位置嵌入 + 因果多头自注意力 + PointWise FFN + 残差/LayerNorm + 点积打分）
- 数据：`app/rec/data.py`（15 个场景词表；按“先易后难、同维度递进”生成 320 个模拟学习者的学习序列，固定 seed=42）
- 训练与评估：`app/rec/train.py`（负采样 BCE + L2 正则；留一法 HR@K / NDCG@K；流行度基线）
- 在线推荐：`app/recommender.py`（真实学习序列取自 `learning_event`，不足时用 `challenge_progress` / `agent_events` 补齐；SASRec 打分 + 画像短板/难度重排 + 中文理由；模型不可用时自动规则降级）
- 模型产物：`models/sasrec.pt`、`models/sasrec_meta.json`、`models/sasrec_metrics.json`

### 11.2 离线评估结果（2026-12-30，CPU 约 7 秒训练 35 epoch）

| 指标 | SASRec | 流行度基线 |
|---|---:|---:|
| HR@1 | 0.3438 | 0.1875 |
| HR@3 | 0.6250 | 0.6094 |
| NDCG@3 | 0.5007 | 0.4250 |
| HR@5 | 0.8125 | 0.7812 |
| NDCG@5 | **0.5774** | 0.4949 |
| HR@10 | 0.9688 | 0.9375 |
| NDCG@10 | 0.6289 | 0.5469 |

说明：平台只有 15 个漏洞场景，候选集很小，HR@10 会偏高；因此课设展示以 **HR@3 / NDCG@3 / HR@5 / NDCG@5** 为主。SASRec 在 NDCG@5 上相对流行度基线提升约 **16.7%**，说明模型确实学到了“学习顺序”而不是只推荐热门场景。

### 11.3 在线推荐打分与可解释理由

```
无历史（冷启动）：score = 0.65 × 维度短板系数 + 0.35 × 难度契合度
有历史且模型可用：score = 0.55 × SASRec归一化概率 + 0.30 × 维度短板系数
                         + 0.15 × 难度契合度 + 0.04（已尝试未通关加成）
维度短板系数 = (100 − 画像该维度得分) / 100
```

每条推荐返回 `sceneId / sceneName / difficulty / score / rank / reason / sasrecScore`，`reason` 会说明：
1. 是否由 SASRec 序列预测；
2. 属于画像的哪个短板/优势维度及分数；
3. 难度是否符合当前偏好；
4. 是否属于“已尝试但未通关，优先复盘”。

### 11.4 推荐接口示例（demo_student，Top-3）

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "userId": 2,
    "model": "SASRec(PyTorch)+ProfileRerank-v1",
    "mode": "sasrec_profile_rerank",
    "historySequence": ["cmdi-go-gin", "sqli-java-spring", "file-upload-python-django", "...", "ssrf-java-spring"],
    "items": [
      {
        "sceneId": "ssrf-java-spring",
        "sceneName": "SSRF（Spring Boot）",
        "difficulty": "medium",
        "score": 0.9374,
        "sasrecScore": 0.8243,
        "rank": 1,
        "reason": "SASRec 依据你最近的学习序列预测为高概率下一步；画像短板「访问控制」目前仅 2 分；难度「中等」契合当前偏好（中等）；你已尝试过但尚未通关，优先复盘。"
      }
    ]
  }
}
```

`mode` 取值：`sasrec_profile_rerank`（正常）/ `cold_start_profile_rule`（冷启动）/ `model_unavailable_fallback`（模型或 PyTorch 不可用降级）。

### 11.5 验证记录

| 验证项 | 结果 |
|---|---|
| `tests/test_recommend.py` | 全部通过（前向形状、因果 mask、负采样、HR/NDCG 评估、小规模训练流程、辅助函数） |
| `scripts/smoke_test_recommend.py` | ALL PASS（Top-3/Top-5、路径兼容、报告接口、指标接口、403/401/管理员权限） |
| demo_student Top-3 | `ssrf-java-spring`(0.9374) → `idor-java-spring`(0.8520) → `xxe-python-django`(0.8187) |
| 模型加载 | `/algo/health` 中 `recommendation.loaded=true`，词表 15 个场景 |
| 服务重启 | 经 `start-local.ps1` 启动后自动加载模型，无需额外配置 |

---

## 12. 学习画像报告（前端 ProfileReport 页面）

- 接口：`GET /report/{userId}`（网关 `/algo/report/{userId}`）
- 数据：复用画像缓存（`get_profile`）与学习统计（`collect_stats`），不重复计算业务口径；
- 返回字段与 `shared/schemas/algo-api.schema.json` 的 `ReportView` 一致：
  `summary`、`progress{solved,attempts,hintCount,...}`、`strengths`、`weaknesses`、
  `timeAnalysis`（按实例时长统计最耗时场景）、`hintAnalysis`（提示/对话次数与求助倾向）、
  `suggestions`（短板维度 + 未通关场景 + 高频错误生成具体练习建议）、`markdown`（完整 Markdown 报告）；
- 前端页面 `frontend/src/views/ProfileReport.vue` 与 `Recommendations.vue` 已接入 `/algo/report/{id}` 和 `/algo/recommendations`，通过网关可直接查看。