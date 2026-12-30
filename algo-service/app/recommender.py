"""在线 Top-K 场景推荐：SASRec 序列打分 + 用户画像重排 + 可解释理由。

整体流程：
1. 取用户学习序列：优先 learning_event（新版 web-backend 统一学习日志），
   不足时用 challenge_progress（按更新时间）与 agent_events 补齐，按词表映射为物品索引；
2. 加载离线训练好的 SASRec（models/sasrec.pt），对未通关场景给出下一物品概率；
3. 结合用户画像（6 维能力雷达、难度偏好）做加权重排：
      score = 0.55 * SASRec概率 + 0.30 * 维度短板系数 + 0.15 * 难度契合度 + 尝试未通关加成
   无历史序列/模型不可用时自动降级为规则重排（画像短板 + 难度匹配）；
4. 为每个推荐场景生成可解释的中文理由（模型依据、画像短板、难度契合、是否已尝试未通过）；
5. 返回契约与 shared/schemas/algo-api.schema.json 的 RecommendationList 一致。

模型文件缺失或 PyTorch 不可用时服务不崩溃，降级为 rule-fallback，方便低配环境运行。
"""
from __future__ import annotations

import json
from datetime import datetime
from pathlib import Path
from typing import Any

from . import db
from .config import settings
from .data_collector import UserNotFoundError, _as_bool, collect_stats, load_scene_catalog
from .profile_service import get_profile
from .rec.data import pad_left
from .rec.train import CHECKPOINT_PATH, METRICS_PATH, META_PATH

DIFFICULTY_CN = {"easy": "简单", "medium": "中等", "hard": "困难", "unknown": "未知"}

DIFFICULTY_FIT = {
    "easy": {"easy": 1.0, "medium": 0.55, "hard": 0.20},
    "medium": {"easy": 0.75, "medium": 1.0, "hard": 0.55},
    "hard": {"easy": 0.40, "medium": 0.75, "hard": 1.0},
    "unknown": {"easy": 0.75, "medium": 0.90, "hard": 0.65},
}


class _ModelStore:
    """懒加载 SASRec 权重与元数据；加载失败时记录原因并走规则降级。"""

    def __init__(self) -> None:
        self.loaded = False
        self.model: Any = None
        self.scene_ids: list[str] = []
        self.scene_to_idx: dict[str, int] = {}
        self.max_len: int = 20
        self.trained_at: str | None = None
        self.load_error: str | None = None
        self._metrics: dict[str, Any] | None = None

    def load(self) -> None:
        if self.loaded:
            return
        self.loaded = True
        try:
            if not CHECKPOINT_PATH.is_file() or not META_PATH.is_file():
                raise FileNotFoundError("SASRec 模型文件不存在，请先运行 python -m app.rec.train")
            import torch
            from .rec.sasrec import SASRec

            meta = json.loads(META_PATH.read_text(encoding="utf-8"))
            checkpoint = torch.load(CHECKPOINT_PATH, map_location="cpu", weights_only=False)
            cfg = checkpoint.get("config") or meta.get("config") or {}
            vocab_size = int(checkpoint.get("vocabSize") or meta.get("vocabSize") or 1)
            model = SASRec(
                vocab_size=vocab_size,
                max_len=int(cfg.get("max_len", 20)),
                hidden_dim=int(cfg.get("hidden_dim", 32)),
                num_heads=int(cfg.get("num_heads", 2)),
                num_layers=int(cfg.get("num_layers", 2)),
                dropout=float(cfg.get("dropout", 0.2)),
            )
            model.load_state_dict(checkpoint["state_dict"])
            model.eval()

            scene_ids = list(meta.get("sceneIds") or [])
            catalog_ids = set(load_scene_catalog().keys())
            if not scene_ids or set(scene_ids) != catalog_ids:
                raise ValueError("模型词表与当前场景目录不一致，请重新训练")

            self.model = model
            self.scene_ids = scene_ids
            self.scene_to_idx = {sid: idx + 1 for idx, sid in enumerate(scene_ids)}
            self.max_len = int(cfg.get("max_len", 20))
            self.trained_at = meta.get("trainedAt")
        except Exception as exc:  # 模型缺失/损坏/PyTorch 未安装时降级
            self.model = None
            self.load_error = str(exc)

    def metrics(self) -> dict[str, Any]:
        if self._metrics is None:
            try:
                self._metrics = json.loads(METRICS_PATH.read_text(encoding="utf-8"))
            except Exception:
                self._metrics = {}
        return self._metrics


_MODEL_STORE = _ModelStore()


def reset_model_store() -> None:
    """测试/重新训练后重置单例。"""
    global _MODEL_STORE
    _MODEL_STORE = _ModelStore()


def _tail_unique(items: list[str], limit: int) -> list[str]:
    """保留去重后的最近 limit 个场景（按首次出现顺序保留最后一次出现位置）。"""
    seen: dict[str, int] = {}
    result: list[str] = []
    for item in items:
        if item not in seen:
            seen[item] = len(result)
            result.append(item)
        else:
            # 重复交互移到末尾，体现“最近学过”
            result.pop(seen[item])
            seen = {sid: idx for idx, sid in enumerate(result)}
            seen[item] = len(result)
            result.append(item)
    return result[-limit:]


def collect_user_sequence(user_id: int, catalog: dict[str, dict[str, Any]]) -> list[str]:
    """采集用户场景序列（场景 ID，按时间由旧到新）。

    来源优先级：
    1. MySQL.learning_event —— 新版平台统一学习事件（page_view/challenge_submit/flag_success/hint_use/ai_chat 等）；
    2. MySQL.challenge_progress —— 老数据/种子数据的练习进度（按 updated_at 排序）；
    3. agent-service/data/agent_events.jsonl —— AI 对话/提示/代完成事件顺序补齐。
    """
    valid = set(catalog.keys())
    ordered: list[str] = []

    try:
        for ev in db.fetch_learning_events(user_id, limit=200):
            sid = str(ev.get("scene_id") or "")
            if sid in valid:
                ordered.append(sid)
    except Exception:
        pass

    try:
        for row in db.fetch_progress(user_id):
            sid = str(row.get("scene_id") or "")
            if sid in valid and sid not in ordered:
                ordered.append(sid)
    except Exception:
        pass

    # agent_events 作为最后兜底（不读取对话原文，只看 sceneId 与 type）
    try:
        path: Path = settings.events_file
        if path.is_file():
            for line in path.read_text(encoding="utf-8").splitlines():
                line = line.strip()
                if not line:
                    continue
                try:
                    ev = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if ev.get("userId") != user_id:
                    continue
                sid = str(ev.get("sceneId") or "")
                if sid in valid and sid not in ordered:
                    ordered.append(sid)
    except Exception:
        pass

    max_len = _MODEL_STORE.max_len if _MODEL_STORE.loaded else 20
    return _tail_unique(ordered, max_len)


def _user_progress_map(stats: dict[str, Any]) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    for scene in stats.get("scenes", []):
        sid = str(scene.get("sceneId") or "")
        if sid:
            result[sid] = scene
    return result


def _sasrec_probabilities(sequence: list[str]) -> dict[str, float] | None:
    """返回所有场景的 SASRec 归一化分数（0~1）；无模型/无序列时返回 None。"""
    _MODEL_STORE.load()
    if _MODEL_STORE.model is None or not sequence:
        return None

    import torch

    history_indices = [
        _MODEL_STORE.scene_to_idx[sid]
        for sid in sequence
        if sid in _MODEL_STORE.scene_to_idx
    ]
    if not history_indices:
        return None
    padded = pad_left(history_indices[-_MODEL_STORE.max_len:], _MODEL_STORE.max_len)
    with torch.no_grad():
        logits = _MODEL_STORE.model.score_next(torch.tensor([padded], dtype=torch.long))[0]
        probs = torch.sigmoid(logits).tolist()

    raw = {sid: float(probs[idx]) for sid, idx in _MODEL_STORE.scene_to_idx.items()}
    values = list(raw.values())
    lo, hi = min(values), max(values)
    if hi - lo < 1e-9:
        return {sid: 0.5 for sid in raw}
    return {sid: round((val - lo) / (hi - lo), 6) for sid, val in raw.items()}


def _radar_map(profile: dict[str, Any]) -> dict[str, int]:
    radar: dict[str, int] = {}
    for item in profile.get("abilityRadar") or []:
        try:
            radar[str(item.get("dimension"))] = int(item.get("score", 0))
        except (TypeError, ValueError):
            continue
    return radar


def _difficulty_fit(profile: dict[str, Any], difficulty: str) -> float:
    preferred = (profile.get("difficultyPreference") or {}).get("preferred", "unknown")
    table = DIFFICULTY_FIT.get(preferred) or DIFFICULTY_FIT["unknown"]
    return float(table.get(difficulty, 0.6))


def _reason_for(
    scene: dict[str, Any],
    radar: dict[str, int],
    difficulty_fit: float,
    preferred_difficulty: str,
    has_history: bool,
    model_used: bool,
    attempted_unsolved: bool,
) -> str:
    parts: list[str] = []
    if model_used and has_history:
        parts.append("SASRec 依据你最近的学习序列预测为高概率下一步")
    elif not has_history:
        parts.append("冷启动：暂无足够历史序列，主要依据画像短板与难度偏好推荐")
    else:
        parts.append("SASRec 模型暂不可用，已降级为画像规则推荐")

    dim = str(scene.get("dimension") or "其他")
    dim_score = radar.get(dim)
    if dim_score is not None:
        if dim_score <= 50:
            parts.append(f"画像短板「{dim}」目前仅 {dim_score} 分")
        elif dim_score >= 75:
            parts.append(f"「{dim}」是你较强的维度（{dim_score} 分），可用来巩固综合能力")
        else:
            parts.append(f"「{dim}」维度当前 {dim_score} 分，仍有提升空间")
    else:
        parts.append(f"属于「{dim}」维度")

    difficulty = str(scene.get("difficulty") or "medium")
    diff_cn = DIFFICULTY_CN.get(difficulty, difficulty)
    pref_cn = DIFFICULTY_CN.get(preferred_difficulty, preferred_difficulty)
    if difficulty_fit >= 0.9:
        parts.append(f"难度「{diff_cn}」契合当前偏好（{pref_cn}）")
    elif difficulty_fit >= 0.7:
        parts.append(f"难度「{diff_cn}」接近当前偏好（{pref_cn}），可平稳提升")
    else:
        parts.append(f"难度「{diff_cn}」与当前偏好（{pref_cn}）有差距，适合作为进阶挑战")

    if attempted_unsolved:
        parts.append("你已尝试过但尚未通关，优先复盘")
    return "；".join(parts) + "。"


def get_recommendations(user_id: int, top_k: int = 3) -> dict[str, Any]:
    """生成 Top-K 推荐列表（含可解释理由）。"""
    top_k = max(1, min(int(top_k), 10))
    catalog = load_scene_catalog()
    if not catalog:
        raise RuntimeError("场景目录为空，无法推荐")

    # 顺便校验用户存在，并获取画像与统计（画像内部有缓存）
    stats = collect_stats(user_id)
    bundle = get_profile(user_id)
    profile = bundle["profile"]
    radar = _radar_map(profile)
    preferred = (profile.get("difficultyPreference") or {}).get("preferred", "unknown")
    progress_map = _user_progress_map(stats)

    solved = {
        sid for sid, row in progress_map.items() if _as_bool(row.get("solved", False))
    }
    candidates = [sid for sid in catalog if sid not in solved]
    all_solved = False
    if not candidates:
        # 所有场景都已通关：给复习列表（按 SASRec 概率/难度排序）
        all_solved = True
        candidates = list(catalog.keys())

    sequence = collect_user_sequence(user_id, catalog)
    _MODEL_STORE.load()
    sasrec_probs = _sasrec_probabilities(sequence)
    model_used = sasrec_probs is not None
    has_history = bool(sequence)

    # 单次画像里维度分数可能缺失：给 50 分中性值，避免 KeyError
    scored: list[dict[str, Any]] = []
    for sid in candidates:
        scene = catalog[sid]
        difficulty = str(scene.get("difficulty") or "unknown")
        dim = str(scene.get("dimension") or "其他")
        dim_score = radar.get(dim, 50)
        weakness = max(0.0, min(1.0, (100 - dim_score) / 100.0))
        diff_fit = _difficulty_fit(profile, difficulty)
        progress = progress_map.get(sid) or {}
        attempted = int(progress.get("attempts") or 0) > 0
        attempted_unsolved = attempted and not _as_bool(progress.get("solved", False))

        sasrec_score = sasrec_probs.get(sid, 0.0) if (model_used and has_history) else 0.0
        if model_used and has_history:
            total = 0.55 * sasrec_score + 0.30 * weakness + 0.15 * diff_fit
        else:
            total = 0.65 * weakness + 0.35 * diff_fit
        if attempted_unsolved:
            total += 0.04
        total = max(0.0, min(1.0, total))

        reason = _reason_for(
            scene, radar, diff_fit, preferred, has_history, model_used, attempted_unsolved
        )
        if all_solved:
            reason = "你已完成全部场景，可回顾该场景巩固： " + reason
        scored.append({
            "sceneId": sid,
            "sceneName": scene.get("name") or sid,
            "difficulty": difficulty,
            "dimension": dim,
            "score": round(total, 4),
            "sasrecScore": round(sasrec_score, 4) if model_used and has_history else None,
            "reason": reason,
            "_solved": sid in solved,
        })

    scored.sort(key=lambda item: (-item["score"], item["sceneId"]))
    items: list[dict[str, Any]] = []
    for rank, item in enumerate(scored[:top_k], start=1):
        item = dict(item)
        item.pop("_solved", None)
        item["rank"] = rank
        items.append(item)

    model_name = "SASRec(PyTorch)+ProfileRerank-v1" if model_used and has_history else "rule-fallback"
    if model_used and has_history:
        mode = "sasrec_profile_rerank"
    elif not has_history:
        mode = "cold_start_profile_rule"
    else:
        mode = "model_unavailable_fallback"

    return {
        "userId": int(user_id),
        "username": stats["user"]["username"],
        "model": model_name,
        "mode": mode,
        "generatedAt": datetime.now().astimezone().isoformat(timespec="seconds"),
        "profileSource": profile.get("source"),
        "historySequence": sequence,
        "items": items,
    }


def get_model_status() -> dict[str, Any]:
    _MODEL_STORE.load()
    return {
        "loaded": _MODEL_STORE.model is not None,
        "loadError": _MODEL_STORE.load_error,
        "trainedAt": _MODEL_STORE.trained_at,
        "vocabSize": len(_MODEL_STORE.scene_ids),
        "metricsAvailable": METRICS_PATH.is_file(),
    }


def get_offline_metrics() -> dict[str, Any]:
    return _MODEL_STORE.metrics()