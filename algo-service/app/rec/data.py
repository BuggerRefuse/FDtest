"""SASRec 训练/评估用的数据构造工具。

平台目前只有 15 个漏洞场景，真实用户也较少（admin / demo_student 等），
不足以直接训练深度序列模型，因此离线训练采用“按课程先易后难、同维度递进”
规则生成的模拟学习序列；模型评估也在模拟测试用户上做留一法（leave-one-out）。
在线推荐阶段会把真实用户的 learning_event / challenge_progress 序列喂给模型，
再结合用户画像做重排与解释，见 recommender.py。

所有随机过程都使用固定 seed，保证实验可复现。
"""
from __future__ import annotations

import random
from typing import Any

import torch

DIFFICULTY_ORDER = {"easy": 0, "medium": 1, "hard": 2}


def build_vocab(catalog: dict[str, dict[str, Any]]) -> list[str]:
    """固定场景词表顺序（按维度、难度、场景 ID 排序），索引从 1 开始，0 保留给 padding。"""
    return sorted(
        catalog.keys(),
        key=lambda sid: (
            catalog[sid].get("dimension", ""),
            DIFFICULTY_ORDER.get(catalog[sid].get("difficulty", ""), 9),
            sid,
        ),
    )


def _dimension_tracks(catalog: dict[str, dict[str, Any]]) -> dict[str, list[str]]:
    tracks: dict[str, list[str]] = {}
    for sid in sorted(
        catalog.keys(),
        key=lambda s: (DIFFICULTY_ORDER.get(catalog[s].get("difficulty", ""), 9), s),
    ):
        dim = catalog[sid].get("dimension", "其他")
        tracks.setdefault(dim, []).append(sid)
    return tracks


def generate_synthetic_sequences(
    catalog: dict[str, dict[str, Any]],
    num_users: int = 320,
    seed: int = 42,
    min_len: int = 4,
    max_len_sequence: int = 12,
) -> list[list[int]]:
    """生成模拟学习序列（物品索引从 1 开始）。

    生成逻辑：
    - 每个学习者有 1~2 个偏好能力维度，按“同维度先易后难”推进；
    - 30% 的学习者按全局推荐课程顺序（所有维度按难度交错）推进；
    - 少量（约 12%）随机跳到一个未学过的场景，模拟探索行为；
    - 序列内不重复出现同一个场景。
    """
    rng = random.Random(seed)
    ids = build_vocab(catalog)
    id_to_idx = {sid: i + 1 for i, sid in enumerate(ids)}
    tracks = _dimension_tracks(catalog)
    dims = list(tracks.keys())

    # 全局课程顺序：按难度分层，同层内按固定维度顺序交错
    global_order: list[str] = []
    for diff in ("easy", "medium", "hard"):
        layer = [s for s in sorted(catalog) if catalog[s].get("difficulty") == diff]
        if diff == "medium":
            # 按维度轮转，让中等难度场景在维度间交错，贴近平台推荐路径
            grouped: dict[str, list[str]] = {}
            for s in layer:
                grouped.setdefault(catalog[s].get("dimension", "其他"), []).append(s)
            while any(grouped.values()):
                for dim in dims:
                    bucket = grouped.get(dim) or []
                    if bucket:
                        global_order.append(bucket.pop(0))
        else:
            global_order.extend(layer)

    sequences: list[list[int]] = []
    for _ in range(num_users):
        target_len = rng.randint(min_len, max_len_sequence)
        seq_ids: list[str] = []

        if rng.random() < 0.30:
            # 全局课程路径：从随机前半段开始，按序推进，偶尔跳过 1 个场景
            start = rng.randint(0, max(0, len(global_order) - target_len))
            pool = global_order[start:]
            for sid in pool:
                if len(seq_ids) >= target_len:
                    break
                if rng.random() < 0.08:
                    continue
                seq_ids.append(sid)
            while len(seq_ids) < target_len:
                candidate = rng.choice(ids)
                if candidate not in seq_ids:
                    seq_ids.append(candidate)
        else:
            # 维度聚焦路径：先学完偏好维度，再学第二个维度
            preferred = rng.sample(dims, k=min(len(dims), rng.choice([1, 2])))
            for dim in preferred:
                track = tracks[dim]
                # 30% 从中间开始（已有一点基础），否则从 easy 开始
                start = 1 if len(track) > 1 and rng.random() < 0.30 else 0
                for sid in track[start:]:
                    if len(seq_ids) >= target_len:
                        break
                    if rng.random() < 0.10:
                        continue
                    seq_ids.append(sid)
                if len(seq_ids) >= target_len:
                    break
            # 探索：随机跳到一个未学过的场景
            if len(seq_ids) < target_len and rng.random() < 0.12:
                remaining = [s for s in ids if s not in seq_ids]
                if remaining:
                    seq_ids.append(rng.choice(remaining))
            # 不够长度时从其他场景补齐，保证序列至少有 min_len 个不同场景
            remaining = [s for s in ids if s not in seq_ids]
            rng.shuffle(remaining)
            for sid in remaining:
                if len(seq_ids) >= max(min_len, target_len):
                    break
                seq_ids.append(sid)

        seq_ids = seq_ids[:max_len_sequence]
        if len(seq_ids) >= 2:
            sequences.append([id_to_idx[s] for s in seq_ids])
    return sequences


def pad_left(sequence: list[int], max_len: int) -> list[int]:
    seq = sequence[-max_len:]
    return [0] * (max_len - len(seq)) + seq


class SASRecDataset(torch.utils.data.Dataset):
    """把变长序列转成左 padding 的定长张量，用于训练。"""

    def __init__(self, sequences: list[list[int]], max_len: int):
        self.sequences = [s for s in sequences if len(s) >= 2]
        self.max_len = max_len

    def __len__(self) -> int:
        return len(self.sequences)

    def __getitem__(self, index: int):
        seq = self.sequences[index]
        # 训练时最多使用最近 max_len + 1 个物品，输入与目标错一位
        seq = seq[-(self.max_len + 1):]
        inp = pad_left(seq[:-1], self.max_len)
        tgt = pad_left(seq[1:], self.max_len)
        return torch.tensor(inp, dtype=torch.long), torch.tensor(tgt, dtype=torch.long)


def sample_negatives(
    seq: torch.Tensor,
    targets: torch.Tensor,
    vocab_size: int,
    generator: torch.Generator,
    attempts: int = 6,
) -> torch.Tensor:
    """为每个位置采样一个不在用户历史序列中、且不等于目标物品的负样本。"""
    if vocab_size <= 1:
        raise ValueError("vocab_size 至少为 2")
    neg = torch.randint(1, vocab_size, targets.shape, generator=generator)
    for _ in range(attempts):
        in_history = (neg.unsqueeze(-1) == seq.unsqueeze(1)).any(dim=-1)
        bad = (neg == targets) | in_history | (targets == 0)
        if not bad.any():
            break
        fresh = torch.randint(1, vocab_size, targets.shape, generator=generator)
        neg = torch.where(bad, fresh, neg)
    # 极端情况下仍冲突：退化为任意非目标物品
    still_bad = (neg == targets) | (targets == 0)
    fallback = (targets % (vocab_size - 1)) + 1
    neg = torch.where(still_bad, fallback, neg)
    return neg