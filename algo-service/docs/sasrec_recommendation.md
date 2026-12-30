# SASRec 推荐算法复现说明（课设模块 ③）

## 1. 为什么选 SASRec

课设要求：从 SASRec / BERT4Rec / LLM4Rec 等序列推荐论文中选一篇，用 PyTorch 复现，
实现 Top-K 推荐场景 + 可解释推荐理由，并用 HR@K、NDCG@K 做离线评估。

选择 **SASRec**（*Self-Attentive Sequential Recommendation*，Wenjie Kang & Julian McAuley，ICDM 2018）的原因：

1. 结构清晰：只有物品嵌入、位置嵌入、因果自注意力层和前馈层，适合在课程设计中完整手写 PyTorch 实现；
2. 单向因果注意力天然贴合“学习路径”：根据学生**已经学过的场景序列**预测下一个最合适的场景；
3. 训练和推理成本低：本平台 15 个场景，CPU 上 7 秒左右即可训练完成，答辩现场可重新训练；
4. 相比 BERT4Rec（双向 mask + 完形填空目标）实现更简单，相比 LLM4Rec 不依赖额外大模型 API 成本。

## 2. 论文核心思想

给定用户交互序列 \( (s_1, s_2, \ldots, s_n) \)，预测下一个物品 \( s_{n+1} \)。

### 2.1 输入表示

每个物品 \(i\) 有可学习嵌入 \(e_i \in \mathbb{R}^d\)，每个位置 \(t\) 有位置嵌入 \(p_t \in \mathbb{R}^d\)：

\[
x_t = e_{s_t} \cdot \sqrt{d} + p_t
\]

`0` 作为 padding 物品，其嵌入固定为 0。序列采用左 padding，保证最后一个位置始终是最近学习的场景。

### 2.2 因果自注意力（Causal Self-Attention）

每个 Transformer 块（Pre-LN）包含：

\[
h = \text{LayerNorm}(x)
\]

\[
\text{Attn}(h) = \text{softmax}\left(\frac{QK^T}{\sqrt{d_k}} + M\right)V,\quad Q=W_Qh,\ K=W_Kh,\ V=W_Vh
\]

其中 \(M\) 是上三角为 \(-\infty\) 的因果 mask：位置 \(t\) 只能看到 \(1 \ldots t\)，不能“偷看”未来物品。
随后做残差连接、LayerNorm、两层逐位置前馈网络（1×1 卷积 + GELU）和第二次残差连接。

### 2.3 预测与损失

最后一个位置的隐藏状态 \(h_n\) 与所有物品嵌入做点积，得到每个候选物品的得分：

\[
\text{score}(i) = h_n^T e_i
\]

训练时对每个位置采样一个负样本物品 \(j \notin\) 用户历史序列，使用二元交叉熵：

\[
\mathcal{L} = -\sum_{t}\left[\log \sigma(\text{score}(s_{t+1})) + \log(1-\sigma(\text{score}(j_t)))\right] + \lambda \|\Theta\|_2^2
\]

### 2.4 与标准 Transformer 的区别

| 项目 | 标准 Transformer | SASRec |
|---|---|---|
| 注意力方向 | Encoder 双向 / Decoder 因果 | **因果（只能看过去）** |
| 位置编码 | 正弦/可学习 | **可学习位置嵌入** |
| 预测目标 | 序列到序列 | **下一个物品分类/排序** |
| 训练损失 | 交叉熵 | **负采样 BCE + L2 正则** |

## 3. 代码结构与对应关系

| 论文模块 | PyTorch 实现 | 文件 |
|---|---|---|
| 物品嵌入 / 位置嵌入 | `nn.Embedding(vocab_size, d, padding_idx=0)`、`position_embedding` | `app/rec/sasrec.py` |
| 因果自注意力块 | `SASRecBlock`：`LayerNorm → MultiheadAttention(attn_mask) → 残差 → LayerNorm → FFN → 残差` | `app/rec/sasrec.py` |
| 前馈网络 | `PointWiseFeedForward`：1×1 Conv → GELU → 1×1 Conv | `app/rec/sasrec.py` |
| 点积打分 | `predict_scores` / `score_next` | `app/rec/sasrec.py` |
| 负采样 | `sample_negatives` | `app/rec/data.py` |
| 模拟学习序列 | `generate_synthetic_sequences` | `app/rec/data.py` |
| 训练循环 | `train_sasrec` | `app/rec/train.py` |
| 留一法评估 | `evaluate_sequences` | `app/rec/train.py` |
| 流行度基线 | `popularity_baseline` | `app/rec/train.py` |

### 因果 mask 的关键实现细节

PyTorch `nn.MultiheadAttention` 的布尔 `attn_mask` 规则：**True 表示该位置不允许被关注**。
因此：
- `causal = torch.triu(ones, diagonal=1)`：上三角为 True，屏蔽未来位置；
- `key_pad = (seq == 0)`：屏蔽 padding 作为 key；
- 对 padding 查询行放开 mask，避免整行都是 True 导致 softmax 出现 NaN；
- 最终形状展开为 `[batch_size * num_heads, L, L]`（PyTorch 要求 3D mask 的 batch 维乘以头数）。

单元测试 `tests/test_recommend.py::test_causal_mask` 专门验证：修改序列最后一个物品时，前面位置的隐藏表示完全不变。

## 4. 数据构造与评估协议

### 4.1 为什么不直接用真实日志训练

平台当前只有 2 个真实账号（admin、demo_student），且新版 `learning_event` 刚启用，真实序列不足以训练深度模型。
因此离线训练使用**固定随机种子（seed=42）生成的 320 个模拟学习者序列**：

- 15 个场景词表按“能力维度 → 难度 → 场景 ID”排序；
- 每个模拟学习者随机选择 1~2 个偏好维度，按“同维度先易后难”推进；
- 30% 学习者沿全局推荐课程顺序（按难度分层、维度轮转）推进；
- 约 12% 概率随机跳到一个未学场景，模拟自主探索；
- 每条序列长度 4~12，序列内不重复；
- 按 8:2 划分 256 个训练用户、64 个评估用户。

在线推荐时则使用**真实用户数据**：优先读 `learning_event` 的场景事件序列，
不足时用 `challenge_progress`（按更新时间）和 `agent_events.jsonl` 补齐。

### 4.2 留一法（Leave-One-Out）评估

对每个评估用户的序列 \( (s_1, \ldots, s_{n-1}, s_n) \)：

1. 输入 \( (s_1, \ldots, s_{n-1}) \) 给模型打分；
2. 屏蔽 padding（0）和用户已经交互过的物品；
3. 按得分从高到低排序，记目标 \(s_n\) 的排名为 \(r\)。

\[
\text{HR@K} = \frac{1}{N}\sum_{u=1}^{N}\mathbb{I}(r_u \le K)
\]

\[
\text{NDCG@K} = \frac{1}{N}\sum_{u=1}^{N}\frac{\mathbb{I}(r_u \le K)}{\log_2(r_u + 1)}
\]

- **HR@K**：Top-K 里是否包含真正下一个场景（命中率）；
- **NDCG@K**：不仅看是否命中，还看命中的位置越靠前得分越高。

### 4.3 实际指标（模型文件对应结果）

训练配置：`max_len=20, hidden_dim=32, num_heads=2, num_layers=2, dropout=0.2, epochs=35, batch_size=32, lr=0.001`，CPU 约 7 秒。

| 指标 | SASRec | 流行度基线 |
|---|---:|---:|
| HR@1 | 0.3438 | 0.1875 |
| HR@3 | 0.6250 | 0.6094 |
| NDCG@3 | 0.5007 | 0.4250 |
| HR@5 | 0.8125 | 0.7812 |
| NDCG@5 | **0.5774** | 0.4949 |
| HR@10 | 0.9688 | 0.9375 |
| NDCG@10 | 0.6289 | 0.5469 |
| MRR | 0.5252 | — |

结论：
- 只有 15 个候选场景，Top-10 容易偏高，因此重点看 Top-3 / Top-5；
- SASRec 的 NDCG@5 比流行度基线高约 16.7%，说明模型学到了学习顺序规律；
- 流行度基线只是按场景出现频率排序，不利用顺序信息，作为对照可证明序列建模有效。

## 5. 在线推荐：模型 + 用户画像重排

单纯用 SASRec 只利用了“下一个场景概率”，没有利用画像里的能力短板与难度偏好。
因此在线阶段采用混合打分：

```
有历史且模型可用：
score = 0.55 × SASRec概率 + 0.30 × 维度短板系数 + 0.15 × 难度契合度 + 0.04（尝试未通关加成）

无历史（冷启动）或模型不可用：
score = 0.65 × 维度短板系数 + 0.35 × 难度契合度 + 0.04（尝试未通关加成）

维度短板系数 = (100 − 画像中该场景所属维度得分) / 100
```

- SASRec 概率：模型对 15 个场景的 sigmoid 输出在候选集上做 min-max 归一化到 0~1；
- 候选集：排除已通关场景；若全部通关则给出复习列表；
- 难度契合度：按画像 `difficultyPreference.preferred` 与场景难度查表（1.0 最契合，0.2~0.4 差距较大）；
- 尝试未通关加成：鼓励先复盘做过但没过的场景；
- 最终按 score 降序取 Top-K，`rank = 1..K`。

### 可解释理由的生成

`_reason_for()` 会根据每条推荐的得分来源拼接中文解释，例如 demo_student 的第一条：

> SASRec 依据你最近的学习序列预测为高概率下一步；画像短板「访问控制」目前仅 2 分；
> 难度「中等」契合当前偏好（中等）；你已尝试过但尚未通关，优先复盘。

解释覆盖四个维度：模型依据（SASRec/冷启动/降级）、画像依据（维度得分）、难度依据、学习进度依据。

## 6. 离线评估与复现命令

在 `algo-service` 目录下：

```powershell
# 训练并评估（会更新 models/sasrec.pt 和两个 json）
python -m app.rec.train

# 推荐算法单元测试
python tests\test_recommend.py

# 端到端冒烟（需先启动全部服务）
python scripts\smoke_test_recommend.py
```

相关接口：
- `GET /algo/recommendations?userId=2&topK=3`
- `GET /algo/recommendations/metrics`
- 前端「推荐列表」页面 `/recommendations`（调用 `/algo/recommendations`）
- 前端「学习画像报告」页面 `/report`（调用 `/algo/report/{userId}`）

## 7. 局限性与可改进点（答辩/报告可用）

1. **离线数据是模拟的**：真实用户数量少，模拟序列按课程规则生成，指标不能完全代表真实学习行为；后续可用平台累积的真实 `learning_event` 重新训练并做时间切分评估；
2. **场景候选只有 15 个**：Top-K 指标偏高，已在报告中说明并重点展示 Top-3/5；
3. **冷启动**：新用户没有历史序列，仅靠画像规则推荐；后续可结合注册时选择的兴趣方向或场景浏览点击做初始化；
4. **可解释性**：当前解释是规则拼接的归因（模型分数 + 画像分数 + 难度），后续可尝试基于注意力权重的解释或 LLM 生成自然语言理由；
5. **SASRec 训练稳定性**：超参数（epoch、dropout）对模拟数据指标有影响，已通过小网格对比选定当前配置，并固定随机种子保证可复现。