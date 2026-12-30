"""SASRec（Self-Attentive Sequential Recommendation）PyTorch 复现。

论文：Wenjie Kang, Julian McAuley.
      Self-Attentive Sequential Recommendation. ICDM 2018.

本文件只实现模型结构，训练、评估和在线推荐分别在 train.py / recommender.py 中。
结构要点：
1. 物品嵌入 + 可学习位置嵌入（左 padding，0 为 padding 物品）；
2. 多层因果自注意力块（LayerNorm -> Multi-Head Attention -> 残差；
   LayerNorm -> PointWise FeedForward -> 残差），因果 mask 防止看到未来；
3. 输出隐藏状态与物品嵌入矩阵做点积，得到下一个物品的 logits；
4. 训练目标为逐位置二元交叉熵（正样本=真实下一物品，负样本=随机负采样），
   并带物品嵌入 L2 正则，与论文一致。
"""
from __future__ import annotations

import math

import torch
from torch import nn


class PointWiseFeedForward(nn.Module):
    """逐位置前馈网络：两层 1x1 卷积 + GELU，等价于每个位置独立的两层 MLP。"""

    def __init__(self, hidden_dim: int, dropout: float):
        super().__init__()
        self.conv1 = nn.Conv1d(hidden_dim, hidden_dim * 4, kernel_size=1)
        self.conv2 = nn.Conv1d(hidden_dim * 4, hidden_dim, kernel_size=1)
        self.activation = nn.GELU()
        self.dropout = nn.Dropout(dropout)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        # x: [B, L, D] -> Conv1d 需要 [B, D, L]
        y = x.transpose(1, 2)
        y = self.dropout(self.activation(self.conv1(y)))
        y = self.conv2(y)
        y = self.dropout(y)
        return y.transpose(1, 2)


class SASRecBlock(nn.Module):
    """Pre-LN 的 Transformer 块：因果自注意力 + 逐位置前馈。"""

    def __init__(self, hidden_dim: int, num_heads: int, dropout: float):
        super().__init__()
        self.norm1 = nn.LayerNorm(hidden_dim)
        self.attn = nn.MultiheadAttention(
            hidden_dim, num_heads, dropout=dropout, batch_first=True
        )
        self.dropout1 = nn.Dropout(dropout)
        self.norm2 = nn.LayerNorm(hidden_dim)
        self.ffn = PointWiseFeedForward(hidden_dim, dropout)

    def forward(self, x: torch.Tensor, attn_mask: torch.Tensor) -> torch.Tensor:
        h = self.norm1(x)
        attended, _ = self.attn(h, h, h, attn_mask=attn_mask, need_weights=False)
        x = x + self.dropout1(attended)
        x = x + self.ffn(self.norm2(x))
        return x


class SASRec(nn.Module):
    def __init__(
        self,
        vocab_size: int,
        max_len: int = 20,
        hidden_dim: int = 32,
        num_heads: int = 2,
        num_layers: int = 2,
        dropout: float = 0.2,
    ):
        super().__init__()
        if num_heads <= 0 or hidden_dim % num_heads != 0:
            raise ValueError("hidden_dim 必须能被 num_heads 整除")
        self.vocab_size = vocab_size
        self.max_len = max_len
        self.hidden_dim = hidden_dim
        self.num_heads = num_heads
        self.item_embedding = nn.Embedding(vocab_size, hidden_dim, padding_idx=0)
        self.position_embedding = nn.Embedding(max_len, hidden_dim)
        self.embedding_dropout = nn.Dropout(dropout)
        self.blocks = nn.ModuleList(
            [SASRecBlock(hidden_dim, num_heads, dropout) for _ in range(num_layers)]
        )
        self.final_norm = nn.LayerNorm(hidden_dim)
        self._init_weights()

    def _init_weights(self) -> None:
        nn.init.normal_(self.item_embedding.weight, mean=0.0, std=0.02)
        nn.init.normal_(self.position_embedding.weight, mean=0.0, std=0.02)
        with torch.no_grad():
            self.item_embedding.weight[0].fill_(0.0)

    def forward(self, seq: torch.Tensor) -> torch.Tensor:
        """返回序列每个位置的隐藏表示。

        seq: [B, L]，左 padding，0 表示 padding。
        """
        batch_size, seq_len = seq.shape
        if seq_len > self.max_len:
            raise ValueError(f"序列长度 {seq_len} 超过 max_len={self.max_len}")

        positions = torch.arange(seq_len, device=seq.device).unsqueeze(0).expand(batch_size, -1)
        x = self.item_embedding(seq) * math.sqrt(self.hidden_dim) + self.position_embedding(positions)
        x = self.embedding_dropout(x)

        # 因果 mask：位置 i 只能看到 <= i；True 表示屏蔽
        causal = torch.triu(
            torch.ones(seq_len, seq_len, dtype=torch.bool, device=seq.device), diagonal=1
        )
        # padding 作为 key 时屏蔽；但 padding 查询位置整行放开避免 softmax 全 -inf 产生 NaN
        key_pad = (seq == 0).unsqueeze(1).unsqueeze(2)  # [B,1,1,L]
        query_pad = (seq == 0).unsqueeze(1).unsqueeze(3)  # [B,1,L,1]
        attn_mask = (causal.unsqueeze(0).unsqueeze(0) | key_pad) & ~query_pad
        # PyTorch MultiheadAttention 的 3D bool mask 形状：[B*num_heads, L, L]
        attn_mask = attn_mask.expand(batch_size, self.num_heads, seq_len, seq_len).reshape(
            batch_size * self.num_heads, seq_len, seq_len
        )

        for block in self.blocks:
            x = block(x, attn_mask)
        return self.final_norm(x)

    def predict_scores(self, seq: torch.Tensor) -> torch.Tensor:
        """返回 [B, L, vocab_size] 的 logits（每个位置对下一个物品的打分）。"""
        hidden = self.forward(seq)
        return hidden @ self.item_embedding.weight.t()

    def score_next(self, seq: torch.Tensor) -> torch.Tensor:
        """只取序列最后一个位置对下一个物品的打分，返回 [B, vocab_size]。"""
        return self.predict_scores(seq)[:, -1, :]