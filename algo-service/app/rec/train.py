"""SASRec 离线训练与评估入口。

用法（在 algo-service 目录下）：
    python -m app.rec.train
产物：
    models/sasrec.pt          模型权重 + 配置
    models/sasrec_meta.json   场景词表、配置、训练集统计
    models/sasrec_metrics.json 离线评估指标（HR@K / NDCG@K + 流行度基线）

评估协议（与 SASRec 论文一致）：
- 留一法（leave-one-out）：用用户序列前 n-1 个物品作为输入，预测最后一个物品；
- 已交互过的物品从候选中屏蔽，按模型打分排序；
- HR@K = 命中率（Top-K 是否包含目标）；NDCG@K = 归一化折损累计增益（命中时 1/log2(rank+1)）。
"""
from __future__ import annotations

import json
import math
import random
import time
from datetime import datetime
from pathlib import Path
from typing import Any, Iterable

import torch
from torch import nn
from torch.utils.data import DataLoader

from ..data_collector import load_scene_catalog
from .data import (
    SASRecDataset,
    build_vocab,
    generate_synthetic_sequences,
    pad_left,
    sample_negatives,
)
from .sasrec import SASRec

MODELS_DIR = Path(__file__).resolve().parents[2] / "models"
CHECKPOINT_PATH = MODELS_DIR / "sasrec.pt"
META_PATH = MODELS_DIR / "sasrec_meta.json"
METRICS_PATH = MODELS_DIR / "sasrec_metrics.json"

DEFAULT_CONFIG = {
    "max_len": 20,
    "hidden_dim": 32,
    "num_heads": 2,
    "num_layers": 2,
    "dropout": 0.2,
}


def _seed_everything(seed: int) -> None:
    random.seed(seed)
    torch.manual_seed(seed)


def evaluate_sequences(
    model: SASRec,
    sequences: Iterable[list[int]],
    max_len: int,
    k_values: tuple[int, ...] = (1, 3, 5, 10),
) -> dict[str, Any]:
    """留一法评估：返回 HR@K / NDCG@K（K 从 1 开始）。"""
    model.eval()
    sequences = [s for s in sequences if len(s) >= 2]
    hits = {k: 0.0 for k in k_values}
    ndcgs = {k: 0.0 for k in k_values}
    ranks: list[int] = []

    with torch.no_grad():
        for seq in sequences:
            history = seq[:-1][-max_len:]
            target = seq[-1]
            padded = pad_left(history, max_len)
            scores = model.score_next(torch.tensor([padded], dtype=torch.long))[0]
            scores[0] = float("-inf")
            for item in set(history):
                if 1 <= item < scores.shape[0]:
                    scores[item] = float("-inf")
            target_score = scores[target]
            rank = int((scores > target_score).sum().item()) + 1
            ranks.append(rank)
            for k in k_values:
                if rank <= k:
                    hits[k] += 1.0
                    ndcgs[k] += 1.0 / math.log2(rank + 1)

    n = max(1, len(sequences))
    result: dict[str, Any] = {"evaluatedUsers": len(sequences)}
    for k in k_values:
        result[f"HR@{k}"] = round(hits[k] / n, 4)
        result[f"NDCG@{k}"] = round(ndcgs[k] / n, 4)
    result["MRR"] = round(sum(1.0 / r for r in ranks) / n, 4)
    result["averageRank"] = round(sum(ranks) / n, 2)
    return result


def popularity_baseline(
    train_sequences: list[list[int]],
    eval_sequences: list[list[int]],
    vocab_size: int,
    k_values: tuple[int, ...] = (1, 3, 5, 10),
) -> dict[str, Any]:
    """流行度基线：按训练集中物品出现次数排序，已交互物品屏蔽。"""
    counts = torch.zeros(vocab_size, dtype=torch.float32)
    for seq in train_sequences:
        for item in seq:
            if item > 0:
                counts[item] += 1.0
    hits = {k: 0.0 for k in k_values}
    ndcgs = {k: 0.0 for k in k_values}
    eval_sequences = [s for s in eval_sequences if len(s) >= 2]
    for seq in eval_sequences:
        history, target = seq[:-1], seq[-1]
        scores = counts.clone()
        scores[0] = float("-inf")
        for item in set(history):
            scores[item] = float("-inf")
        rank = int((scores > scores[target]).sum().item()) + 1
        for k in k_values:
            if rank <= k:
                hits[k] += 1.0
                ndcgs[k] += 1.0 / math.log2(rank + 1)
    n = max(1, len(eval_sequences))
    result: dict[str, Any] = {"evaluatedUsers": len(eval_sequences)}
    for k in k_values:
        result[f"HR@{k}"] = round(hits[k] / n, 4)
        result[f"NDCG@{k}"] = round(ndcgs[k] / n, 4)
    return result


def train_sasrec(
    epochs: int = 35,
    batch_size: int = 32,
    learning_rate: float = 1e-3,
    num_users: int = 320,
    seed: int = 42,
    config: dict[str, Any] | None = None,
    catalog: dict[str, dict[str, Any]] | None = None,
    save: bool = True,
    verbose: bool = False,
) -> dict[str, Any]:
    """训练 SASRec 并返回训练/评估结果；save=True 时写模型和指标文件。"""
    _seed_everything(seed)
    cfg = {**DEFAULT_CONFIG, **(config or {})}
    catalog = catalog or load_scene_catalog()
    if not catalog:
        raise RuntimeError("无法读取 challenges/*/meta.json，场景目录为空")

    scene_ids = build_vocab(catalog)
    vocab_size = len(scene_ids) + 1  # 0 为 padding
    sequences = generate_synthetic_sequences(catalog, num_users=num_users, seed=seed)
    rng = random.Random(seed)
    rng.shuffle(sequences)
    n_eval = max(1, int(len(sequences) * 0.2))
    eval_sequences = sequences[:n_eval]
    train_sequences = sequences[n_eval:]

    dataset = SASRecDataset(train_sequences, cfg["max_len"])
    loader_generator = torch.Generator().manual_seed(seed)
    loader = DataLoader(
        dataset, batch_size=batch_size, shuffle=True, generator=loader_generator
    )

    model = SASRec(
        vocab_size=vocab_size,
        max_len=cfg["max_len"],
        hidden_dim=cfg["hidden_dim"],
        num_heads=cfg["num_heads"],
        num_layers=cfg["num_layers"],
        dropout=cfg["dropout"],
    )
    optimizer = torch.optim.Adam(model.parameters(), lr=learning_rate)
    bce = nn.BCEWithLogitsLoss()
    neg_generator = torch.Generator().manual_seed(seed + 1)

    started = time.time()
    final_loss = 0.0
    for epoch in range(1, epochs + 1):
        model.train()
        total_loss = 0.0
        batches = 0
        for inp, pos in loader:
            optimizer.zero_grad()
            neg = sample_negatives(inp, pos, vocab_size, neg_generator)

            logits = model.predict_scores(inp)
            pos_logits = logits.gather(-1, pos.unsqueeze(-1)).squeeze(-1)
            neg_logits = logits.gather(-1, neg.unsqueeze(-1)).squeeze(-1)

            # 每个批次里不同的序列长度不同；只计算有历史前缀且目标非 padding 的位置
            has_prefix = (inp != 0).cumsum(dim=1) > 0
            valid = (pos != 0) & has_prefix
            if not valid.any():
                continue

            loss = bce(pos_logits[valid], torch.ones_like(pos_logits[valid]))
            loss = loss + bce(neg_logits[valid], torch.zeros_like(neg_logits[valid]))
            # 物品嵌入与位置嵌入的 L2 正则（SASRec 论文中的 reg）
            reg = (
                model.item_embedding(inp).pow(2).mean()
                + model.item_embedding(neg).pow(2).mean()
                + model.position_embedding.weight.pow(2).mean()
            )
            loss = loss + 0.001 * reg
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            optimizer.step()
            total_loss += float(loss.item())
            batches += 1
        final_loss = total_loss / max(1, batches)
        if verbose and (epoch == 1 or epoch % 5 == 0 or epoch == epochs):
            metrics_now = evaluate_sequences(model, eval_sequences[:32], cfg["max_len"], (3, 5))
            print(
                f"[epoch {epoch:02d}] loss={final_loss:.4f} "
                f"HR@5={metrics_now['HR@5']:.4f} NDCG@5={metrics_now['NDCG@5']:.4f}"
            )

    metrics = evaluate_sequences(model, eval_sequences, cfg["max_len"])
    baseline = popularity_baseline(train_sequences, eval_sequences, vocab_size)
    trained_at = datetime.now().astimezone().isoformat(timespec="seconds")

    meta = {
        "model": "SASRec",
        "paper": "Self-Attentive Sequential Recommendation (ICDM 2018)",
        "trainedAt": trained_at,
        "sceneIds": scene_ids,
        "vocabSize": vocab_size,
        "config": cfg,
        "training": {
            "epochs": epochs,
            "batchSize": batch_size,
            "learningRate": learning_rate,
            "seed": seed,
            "syntheticUsers": len(sequences),
            "trainUsers": len(train_sequences),
            "evalUsers": len(eval_sequences),
            "finalLoss": round(final_loss, 4),
            "trainSeconds": round(time.time() - started, 2),
        },
    }
    report = {
        "model": "SASRec(PyTorch)",
        "trainedAt": trained_at,
        "dataset": {
            "name": "synthetic-learning-sequences",
            "description": "按课程先易后难、同维度递进规则生成的模拟学习序列（固定随机种子）",
            "users": len(sequences),
            "trainUsers": len(train_sequences),
            "evalUsers": len(eval_sequences),
            "items": len(scene_ids),
            "maxSequenceLength": max(len(s) for s in sequences),
        },
        "hyperparameters": {
            **cfg,
            "epochs": epochs,
            "batchSize": batch_size,
            "learningRate": learning_rate,
            "loss": "BCE with negative sampling + L2 regularization",
            "evaluation": "leave-one-out",
        },
        "metrics": metrics,
        "popularityBaseline": baseline,
        "finalLoss": round(final_loss, 4),
        "trainSeconds": round(time.time() - started, 2),
    }

    if save:
        MODELS_DIR.mkdir(parents=True, exist_ok=True)
        torch.save(
            {"state_dict": model.state_dict(), "config": cfg, "vocabSize": vocab_size},
            CHECKPOINT_PATH,
        )
        META_PATH.write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        METRICS_PATH.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    return {"model": model, "meta": meta, "metrics": metrics, "baseline": baseline, "report": report}


def main() -> None:
    result = train_sasrec(verbose=True)
    print(json.dumps(result["report"], ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()