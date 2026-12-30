"""规则降级画像（不依赖大模型）。

什么时候用：
- 未配置 LLM_API_KEY；
- 大模型请求超时、网络失败、返回 HTTP 错误；
- 大模型返回的不是合法 JSON，或字段校验不通过。

降级画像完全由统计数据确定性计算，结构与大模型输出完全一致，
因此接口在任何情况下都能返回可用的结构化 JSON（source=fallback）。
"""
from __future__ import annotations

from typing import Any

from .schemas import (
    RADAR_DIMENSIONS,
    DifficultyPreference,
    ErrorPattern,
    HelpTendency,
    ProfilePayload,
    RadarItem,
)

DIFFICULTY_ORDER = ("easy", "medium", "hard")


def _dimension_score(bucket: dict[str, Any]) -> tuple[int, str]:
    """单个能力维度的规则打分。

    score = 100 * max(0, 0.60 * 通关率 + 0.25 * 提交效率 + 0.15 * 独立性 - 代完成扣分)
    - 通关率     = 该维度通关场景数 / 已练习场景数
    - 提交效率   = 通关场景数 / 提交次数（越少试错越高）
    - 独立性     = 1 - min(1, 提示次数 / max(提交次数, 已练习场景数))
    - 代完成扣分 = min(0.30, 0.15 * 该维度代完成次数)，每次扣 15 分，最多扣 30 分
    """
    practiced = int(bucket.get("practiced", 0))
    if practiced == 0:
        return 0, "尚未练习该维度场景"

    solved = int(bucket.get("solved", 0))
    attempts = int(bucket.get("attempts", 0))
    hints = int(bucket.get("hints", 0))
    completes = int(bucket.get("completes", 0))
    pass_rate = solved / practiced
    submit_efficiency = (solved / attempts) if attempts > 0 else 0.0
    independence = max(0.0, 1.0 - hints / max(attempts, practiced, 1))
    complete_penalty = min(0.30, 0.15 * completes)
    score = round(100 * max(0.0, 0.60 * pass_rate + 0.25 * submit_efficiency
                            + 0.15 * independence - complete_penalty))
    score = max(0, min(100, score))
    evidence = f"已练 {practiced} 个场景，通关 {solved} 个，提交 {attempts} 次，提示 {hints} 次"
    if completes > 0:
        evidence += f"，代完成 {completes} 次（已按每次 15 分扣减，最多扣 30 分）"
    return score, evidence


def _difficulty_preference(stats: dict[str, Any]) -> DifficultyPreference:
    by_diff = stats["byDifficulty"]
    distribution: dict[str, int] = {}
    for diff in DIFFICULTY_ORDER:
        distribution[diff] = int((by_diff.get(diff) or {}).get("practiced", 0))
    unknown_practiced = int((by_diff.get("unknown") or {}).get("practiced", 0))
    if unknown_practiced:
        distribution["unknown"] = unknown_practiced

    nonzero = {d: c for d, c in distribution.items() if d in DIFFICULTY_ORDER and c > 0}
    if not nonzero:
        return DifficultyPreference(
            preferred="unknown",
            distribution=distribution,
            rationale="暂无已练习场景，无法判断难度偏好",
        )
    preferred = max(nonzero, key=lambda d: (nonzero[d], (by_diff.get(d) or {}).get("solved", 0)))
    detail = "、".join(f"{d} {distribution[d]} 个" for d in DIFFICULTY_ORDER)
    rationale = f"已练习场景难度分布：{detail}；练习集中在 {preferred} 难度。"
    return DifficultyPreference(preferred=preferred, distribution=distribution, rationale=rationale)


def _error_patterns(stats: dict[str, Any]) -> list[ErrorPattern]:
    totals = stats["totals"]
    patterns: list[ErrorPattern] = []
    attempts = int(totals["totalAttempts"])
    failed = int(totals["failedAttempts"])
    practiced = int(totals["practicedScenes"])
    hints = int(totals["totalHints"])
    completes = int(totals["totalCompletes"])

    if attempts > 0 and failed / attempts >= 0.5:
        severity = "high" if (failed >= 2 and failed / attempts >= 0.7) else "medium"
        patterns.append(ErrorPattern(
            pattern="Flag 提交准确率偏低，存在反复试错",
            severity=severity,
            evidence=f"{failed}/{attempts} 次提交未通过",
        ))

    if hints >= 2 and hints / max(practiced, 1) >= 1.0:
        severity = "high" if hints / max(practiced, 1) >= 2.0 else "medium"
        patterns.append(ErrorPattern(
            pattern="遇到卡点时较依赖分级提示",
            severity=severity,
            evidence=f"已练 {practiced} 个场景共使用提示 {hints} 次",
        ))

    if completes > 0:
        completed_names = [s["sceneId"] for s in stats["scenes"] if s["completeCount"] > 0]
        patterns.append(ErrorPattern(
            pattern="使用过代完成，相关场景的掌握度需要打折",
            severity="medium",
            evidence=f"代完成 {completes} 次：{', '.join(completed_names)}",
        ))

    stuck = [s for s in stats["scenes"] if s["attempts"] >= 2 and not s["solved"]]
    if stuck:
        names = "、".join(s["name"] for s in stuck[:3])
        patterns.append(ErrorPattern(
            pattern="部分场景多次提交仍未通关，可能对利用链理解不完整",
            severity="medium",
            evidence=f"多次失败场景：{names}",
        ))

    solved_scenes = [s for s in stats["scenes"] if s["solved"]]
    if solved_scenes and all(s["difficulty"] == "easy" for s in solved_scenes) and not any(
        s["practiced"] and s["difficulty"] in ("medium", "hard") for s in stats["scenes"]
    ):
        patterns.append(ErrorPattern(
            pattern="练习集中在 easy 难度，尚未向 medium/hard 迁移",
            severity="low",
            evidence=f"已通关 {len(solved_scenes)} 个场景均为 easy",
        ))

    if practiced > 0 and attempts == 0:
        patterns.append(ErrorPattern(
            pattern="仅启动了靶场环境但尚未提交 Flag，练习停留在环境搭建阶段",
            severity="low",
            evidence=f"已练习 {practiced} 个场景，提交 0 次",
        ))

    if not patterns:
        patterns.append(ErrorPattern(
            pattern="暂无足够做题记录，无法识别稳定错误模式",
            severity="low",
            evidence="学习记录较少",
        ))
    return patterns[:4]


def _help_tendency(stats: dict[str, Any]) -> HelpTendency:
    totals = stats["totals"]
    practiced = int(totals["practicedScenes"])
    hints = int(totals["totalHints"])
    chats = int(totals["totalChats"])
    completes = int(totals["totalCompletes"])
    hint_rate = round(hints / practiced, 2) if practiced else 0.0
    chat_rate = (chats / practiced) if practiced else float(chats)

    if practiced == 0 and hints == 0 and chats == 0:
        return HelpTendency(
            level="unknown", hintCount=hints, hintRate=hint_rate,
            chatCount=chats, completeCount=completes,
            rationale="暂无提示或求助记录",
        )

    signal = hint_rate + 0.5 * chat_rate + (2.0 if completes > 0 else 0.0)
    if signal >= 2.0:
        level = "dependent"
    elif signal >= 0.8:
        level = "moderate"
    else:
        level = "independent"
    rationale = (
        f"平均每个已练场景使用提示 {hint_rate} 次、AI 对话 {round(chat_rate, 2)} 次，"
        f"代完成 {completes} 次，求助倾向判定为 {level}。"
    )
    return HelpTendency(
        level=level, hintCount=hints, hintRate=hint_rate,
        chatCount=chats, completeCount=completes, rationale=rationale,
    )


def build_rule_based_profile(stats: dict[str, Any]) -> ProfilePayload:
    totals = stats["totals"]
    practiced = int(totals["practicedScenes"])
    solved = int(totals["solvedScenes"])
    attempts = int(totals["totalAttempts"])
    failed = int(totals["failedAttempts"])
    hints = int(totals["totalHints"])
    chats = int(totals["totalChats"])
    completes = int(totals["totalCompletes"])
    completeness = float(totals["dataCompleteness"])

    radar: list[RadarItem] = []
    practiced_radar: list[RadarItem] = []
    for dim in RADAR_DIMENSIONS:
        bucket = stats["byDimension"].get(dim) or {}
        score, evidence = _dimension_score(bucket)
        item = RadarItem(dimension=dim, score=score, evidence=evidence)
        radar.append(item)
        if int(bucket.get("practiced", 0)) > 0:
            practiced_radar.append(item)

    difficulty = _difficulty_preference(stats)
    errors = _error_patterns(stats)
    help_tendency = _help_tendency(stats)

    strengths: list[str] = []
    weaknesses: list[str] = []
    if practiced_radar:
        ranked = sorted(practiced_radar, key=lambda r: r.score, reverse=True)
        strengths = [f"{r.dimension}（{r.score} 分）" for r in ranked if r.score >= 70][:3]
        weaknesses = [f"{r.dimension}（{r.score} 分）" for r in sorted(practiced_radar, key=lambda r: r.score) if r.score < 60][:3]
        if not strengths:
            strengths = ["暂未形成明显优势维度"]
        if not weaknesses:
            weaknesses = ["暂无明显薄弱维度"]
    else:
        strengths = ["暂无"]
        weaknesses = ["暂无（尚未开始练习）"]

    username = stats["user"]["username"]
    if practiced == 0 and chats == 0:
        summary = (
            f"学员 {username} 暂无有效的靶场练习记录，画像数据不足；"
            "建议先启动并完成至少 1 个 easy 场景后再生成画像。"
        )
    else:
        if len(practiced_radar) >= 2:
            best = max(practiced_radar, key=lambda r: r.score)
            worst = min(practiced_radar, key=lambda r: r.score)
            focus = f"相对优势维度是「{best.dimension}」（{best.score} 分），较薄弱维度是「{worst.dimension}」（{worst.score} 分）"
        elif len(practiced_radar) == 1:
            only = practiced_radar[0]
            focus = f"当前仅练习了「{only.dimension}」维度（{only.score} 分），其余维度尚未涉及"
        else:
            focus = "尚未形成可评估的能力维度"
        summary = (
            f"学员 {username} 已练习 {practiced}/{totals['scenesTotal']} 个场景，通关 {solved} 个，"
            f"共提交 {attempts} 次（失败 {failed} 次），使用分级提示 {hints} 次、AI 对话 {chats} 次、"
            f"代完成 {completes} 次；{focus}。数据完整度 {int(completeness * 100)}%。"
        )
    summary = summary[:600]

    return ProfilePayload(
        summary=summary,
        abilityRadar=radar,
        difficultyPreference=difficulty,
        errorPatterns=errors,
        helpTendency=help_tendency,
        strengths=strengths,
        weaknesses=weaknesses,
    )