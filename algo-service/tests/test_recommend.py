"""推荐算法单元测试（不依赖数据库/网络，CPU 可跑）。

运行：在 algo-service 目录执行
    python tests\test_recommend.py

覆盖：
1. SASRec 前向输出形状、padding 位置不产生 NaN；
2. 因果 mask 正确性：修改未来物品不影响前面位置的表示；
3. 负采样不落在用户历史序列或目标物品上；
4. 离线评估函数、流行度基线输出 HR@K / NDCG@K 且取值合法；
5. 小规模训练流程可跑通（不写模型文件）；
6. 推荐解释辅助函数（序列去重、雷达映射、难度契合度）。
"""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import torch  # noqa: E402

from app.rec.data import (  # noqa: E402
    build_vocab,
    generate_synthetic_sequences,
    pad_left,
    sample_negatives,
)
from app.rec.sasrec import SASRec  # noqa: E402
from app.rec.train import evaluate_sequences, popularity_baseline, train_sasrec  # noqa: E402
from app.recommender import (  # noqa: E402
    _difficulty_fit,
    _radar_map,
    _tail_unique,
)


def _tiny_model(vocab_size: int = 16, max_len: int = 8) -> SASRec:
    torch.manual_seed(0)
    return SASRec(vocab_size=vocab_size, max_len=max_len, hidden_dim=16, num_heads=2,
                  num_layers=2, dropout=0.1).eval()


def test_forward_shape_and_no_nan():
    model = _tiny_model()
    seq = torch.tensor([[0, 0, 1, 2, 3], [4, 5, 6, 7, 8]], dtype=torch.long)
    logits = model.predict_scores(seq)
    assert logits.shape == (2, 5, 16), logits.shape
    assert torch.isfinite(logits).all(), "forward 输出不能有 NaN/Inf"
    scores = model.score_next(seq)
    assert scores.shape == (2, 16)
    print("[ok] SASRec 前向输出形状与数值正常")


def test_causal_mask():
    model = _tiny_model()
    base = [1, 2, 3, 4, 5]
    changed_last = [1, 2, 3, 4, 6]
    with torch.no_grad():
        h1 = model(torch.tensor([base]))[0]
        h2 = model(torch.tensor([changed_last]))[0]
    # 前 4 个位置看不到第 5 个物品，表示必须完全一致
    assert torch.allclose(h1[:4], h2[:4], atol=1e-6), "因果 mask 失效：未来物品影响了历史位置"
    assert not torch.allclose(h1[4], h2[4], atol=1e-6), "最后一个位置应能感知输入差异"
    print("[ok] 因果 mask 正确：未来物品不影响前面位置表示")


def test_negative_sampling():
    gen = torch.Generator().manual_seed(0)
    seq = torch.tensor([[0, 0, 1, 2, 3], [0, 4, 5, 6, 7]])
    tgt = torch.tensor([[0, 0, 2, 3, 4], [0, 5, 6, 7, 8]])
    neg = sample_negatives(seq, tgt, vocab_size=16, generator=gen)
    assert neg.shape == tgt.shape
    for b in range(seq.shape[0]):
        history = set(seq[b].tolist())
        for t in range(seq.shape[1]):
            if int(tgt[b, t]) == 0:
                continue
            value = int(neg[b, t])
            assert 1 <= value < 16
            assert value != int(tgt[b, t])
            assert value not in history
    print("[ok] 负采样避开了历史序列与目标物品")


def test_metrics_and_baseline():
    model = _tiny_model(vocab_size=6, max_len=6)
    eval_sequences = [[1, 2, 3], [2, 4, 5], [1, 3, 4, 5]]
    metrics = evaluate_sequences(model, eval_sequences, max_len=6, k_values=(1, 3, 5))
    assert metrics["evaluatedUsers"] == 3
    for k in (1, 3, 5):
        assert 0.0 <= metrics[f"HR@{k}"] <= 1.0
        assert 0.0 <= metrics[f"NDCG@{k}"] <= 1.0
        assert metrics[f"NDCG@{k}"] <= metrics[f"HR@{k}"] + 1e-9
    baseline = popularity_baseline(eval_sequences, eval_sequences, vocab_size=6, k_values=(1, 3, 5))
    assert baseline["evaluatedUsers"] == 3
    assert baseline["HR@5"] >= baseline["HR@1"]
    print("[ok] HR@K / NDCG@K 评估与流行度基线输出合法")


def test_small_training_pipeline():
    result = train_sasrec(epochs=2, num_users=24, seed=7, save=False)
    metrics = result["metrics"]
    assert metrics["evaluatedUsers"] >= 1
    assert "HR@5" in metrics and "NDCG@5" in metrics
    assert result["report"]["dataset"]["items"] == 15
    # 模拟序列由 15 个场景索引组成，且每条序列都无重复
    seqs = generate_synthetic_sequences(__import__("app.data_collector", fromlist=["load_scene_catalog"]).load_scene_catalog(),
                                        num_users=20, seed=42)
    assert all(len(s) >= 2 for s in seqs)
    assert all(len(s) == len(set(s)) for s in seqs)
    print(f"[ok] 小规模训练流程跑通：HR@5={metrics['HR@5']} NDCG@5={metrics['NDCG@5']}")


def test_recommend_helpers():
    assert build_vocab({"b": {"dimension": "X", "difficulty": "medium"},
                        "a": {"dimension": "X", "difficulty": "easy"}}) == ["a", "b"]
    assert pad_left([1, 2, 3], 5) == [0, 0, 1, 2, 3]
    assert _tail_unique(["a", "b", "a", "c"], 5) == ["b", "a", "c"]
    assert _tail_unique(["a", "b", "c", "d"], 2) == ["c", "d"]
    radar = _radar_map({"abilityRadar": [{"dimension": "访问控制", "score": 20}]})
    assert radar["访问控制"] == 20
    assert _difficulty_fit({"difficultyPreference": {"preferred": "medium"}}, "medium") == 1.0
    assert _difficulty_fit({"difficultyPreference": {"preferred": "medium"}}, "hard") < 1.0
    print("[ok] 推荐辅助函数（词表、padding、序列去重、雷达映射、难度契合）正常")


if __name__ == "__main__":
    test_forward_shape_and_no_nan()
    test_causal_mask()
    test_negative_sampling()
    test_metrics_and_baseline()
    test_small_training_pipeline()
    test_recommend_helpers()
    print("推荐算法单元测试全部通过")