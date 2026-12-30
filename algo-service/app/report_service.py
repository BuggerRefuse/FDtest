"""学习画像报告：把用户画像 + 学习统计组装成前端 ProfileReport 页面所需 DTO。

对应接口：GET /report/{userId}（经网关为 /algo/report/{userId}）。
返回字段与 shared/schemas/algo-api.schema.json 的 ReportView 对齐：
    userId, generatedAt, summary, progress, strengths, weaknesses,
    timeAnalysis, hintAnalysis, suggestions, markdown,
    abilityRadar, difficultyPreference, errorPatterns, helpTendency
"""
from __future__ import annotations

from datetime import datetime
from typing import Any

from .data_collector import collect_stats, load_scene_catalog
from .profile_service import get_profile

DIFFICULTY_CN = {"easy": "简单", "medium": "中等", "hard": "困难", "unknown": "未知"}
HELP_LEVEL_CN = {
    "independent": "独立完成",
    "moderate": "中度依赖提示",
    "dependent": "高度依赖提示",
    "unknown": "暂无足够数据",
}


def _top_scenes_by_time(stats: dict[str, Any], limit: int = 3) -> list[dict[str, Any]]:
    rows = [s for s in stats.get("scenes", []) if float(s.get("timeSpentMinutes") or 0) > 0]
    rows.sort(key=lambda s: (-float(s.get("timeSpentMinutes") or 0), s.get("sceneId") or ""))
    return rows[:limit]


def _build_suggestions(profile: dict[str, Any], stats: dict[str, Any]) -> list[str]:
    catalog = load_scene_catalog()
    radar = {str(item.get("dimension")): int(item.get("score", 0)) for item in profile.get("abilityRadar") or []}
    progress_map = {str(s.get("sceneId")): s for s in stats.get("scenes", [])}
    preferred = (profile.get("difficultyPreference") or {}).get("preferred", "medium")

    suggestions: list[str] = []
    used: set[str] = set()

    # 1) 画像短板维度 + 未通关场景，按“分数低优先、难度契合优先”挑选
    weak_dims = sorted(radar.items(), key=lambda kv: (kv[1], kv[0]))
    for dim, score in weak_dims:
        if len(suggestions) >= 3:
            break
        if score > 60:
            continue
        candidates = [
            sid for sid, meta in catalog.items()
            if meta.get("dimension") == dim and sid not in used
            and not bool((progress_map.get(sid) or {}).get("solved"))
        ]
        if not candidates:
            continue
        candidates.sort(key=lambda sid: (
            0 if catalog[sid].get("difficulty") == preferred else 1,
            catalog[sid].get("difficulty") != "easy",
            sid,
        ))
        sid = candidates[0]
        used.add(sid)
        scene = catalog[sid]
        diff_cn = DIFFICULTY_CN.get(str(scene.get("difficulty")), str(scene.get("difficulty")))
        suggestions.append(
            f"优先练习「{scene.get('name')}」（场景 {sid}，{dim}，难度{diff_cn}）："
            f"该维度目前仅 {score} 分，是当前最值得补齐的短板。"
        )

    # 2) 针对画像里的高频错误模式给出改进建议
    for err in (profile.get("errorPatterns") or [])[:2]:
        if len(suggestions) >= 4:
            break
        pattern = str(err.get("pattern") or "").strip()
        if pattern:
            suggestions.append(f"针对高频错误「{pattern}」：先复盘对应场景的验证路径，再独立重做一次。")

    # 3) 兜底建议
    if not suggestions:
        suggestions.append("保持当前练习节奏，可尝试更高难度场景或回看已通关场景的修复方案。")
    return suggestions[:4]


def _build_markdown(report: dict[str, Any], profile: dict[str, Any]) -> str:
    lines: list[str] = []
    lines.append("# 学习画像报告")
    lines.append("")
    lines.append(f"- 用户：{profile.get('username') or report['userId']}（ID: {report['userId']}）")
    lines.append(f"- 生成时间：{report['generatedAt']}")
    lines.append(f"- 画像来源：{profile.get('source', 'unknown')} / {profile.get('model', '-')}")
    lines.append("")
    lines.append("## 学习总结")
    lines.append("")
    lines.append(report.get("summary") or "暂无总结")
    lines.append("")
    lines.append("## 学习进度")
    lines.append("")
    progress = report.get("progress") or {}
    lines.append(f"- 已解决场景：{progress.get('solved', 0)}")
    lines.append(f"- 总尝试次数：{progress.get('attempts', 0)}")
    lines.append(f"- 提示使用次数：{progress.get('hintCount', 0)}")
    lines.append("")
    lines.append("## 能力雷达")
    lines.append("")
    lines.append("| 能力维度 | 得分（0-100） | 得分依据 |")
    lines.append("| --- | --- | --- |")
    for item in profile.get("abilityRadar") or []:
        lines.append(
            f"| {item.get('dimension')} | {item.get('score')} | "
            f"{str(item.get('evidence') or '').replace('|', '/')} |"
        )
    lines.append("")
    difficulty = profile.get("difficultyPreference") or {}
    preferred = str(difficulty.get("preferred") or "unknown")
    lines.append("## 难度偏好")
    lines.append("")
    lines.append(f"- 偏好：{DIFFICULTY_CN.get(preferred, preferred)}")
    distribution = difficulty.get("distribution") or {}
    if distribution:
        detail = "、".join(
            f"{DIFFICULTY_CN.get(str(key), str(key))} {value} 个"
            for key, value in distribution.items()
        )
        lines.append(f"- 已练难度分布：{detail}")
    if difficulty.get("rationale"):
        lines.append(f"- 依据：{difficulty.get('rationale')}")
    lines.append("")
    lines.append("## 常见错误模式")
    lines.append("")
    patterns = profile.get("errorPatterns") or []
    if patterns:
        for item in patterns:
            lines.append(
                f"- [{item.get('severity', 'low')}] {item.get('pattern', '')}"
                f"（{item.get('evidence', '')}）"
            )
    else:
        lines.append("- 暂无")
    lines.append("")
    lines.append("## 求助倾向")
    lines.append("")
    help_tendency = profile.get("helpTendency") or {}
    help_level = str(help_tendency.get("level") or "unknown")
    lines.append(f"- 判定：{HELP_LEVEL_CN.get(help_level, help_level)}")
    lines.append(
        f"- 提示 {int(help_tendency.get('hintCount') or 0)} 次、"
        f"AI 对话 {int(help_tendency.get('chatCount') or 0)} 次、"
        f"代完成 {int(help_tendency.get('completeCount') or 0)} 次"
    )
    if help_tendency.get("rationale"):
        lines.append(f"- 依据：{help_tendency.get('rationale')}")
    lines.append("")
    lines.append("## 优势")
    lines.append("")
    for item in report.get("strengths") or ["暂无"]:
        lines.append(f"- {item}")
    lines.append("")
    lines.append("## 待提升")
    lines.append("")
    for item in report.get("weaknesses") or ["暂无"]:
        lines.append(f"- {item}")
    lines.append("")
    lines.append("## 时间投入分析")
    lines.append("")
    lines.append(str(report.get("timeAnalysis") or "暂无数据"))
    lines.append("")
    lines.append("## 提示依赖分析")
    lines.append("")
    lines.append(str(report.get("hintAnalysis") or "暂无数据"))
    lines.append("")
    lines.append("## 学习建议")
    lines.append("")
    for item in report.get("suggestions") or []:
        lines.append(f"- {item}")
    lines.append("")
    lines.append("> 本报告由画像模型与学习日志自动生成，AI 生成内容仅供参考。")
    return "\n".join(lines)


def build_report(user_id: int) -> dict[str, Any]:
    stats = collect_stats(user_id)
    bundle = get_profile(user_id)
    profile = bundle["profile"]
    totals = stats["totals"]

    radar = {str(item.get("dimension")): item for item in profile.get("abilityRadar") or []}
    strengths = list(profile.get("strengths") or [])
    weaknesses = list(profile.get("weaknesses") or [])
    if not strengths:
        good = sorted(radar.values(), key=lambda x: -int(x.get("score", 0)))[:2]
        strengths = [f"{x.get('dimension')} 维度表现较好（{x.get('score')} 分）" for x in good if int(x.get("score", 0)) >= 50]
    if not weaknesses:
        bad = sorted(radar.values(), key=lambda x: int(x.get("score", 0)))[:2]
        weaknesses = [f"{x.get('dimension')} 维度仍有提升空间（{x.get('score')} 分）" for x in bad if int(x.get("score", 0)) < 75]

    # 时间投入分析
    top_time = _top_scenes_by_time(stats)
    total_minutes = float(totals.get("totalTimeMinutes") or 0)
    if total_minutes > 0 and top_time:
        detail = "、".join(
            f"「{s.get('name')}」{float(s.get('timeSpentMinutes') or 0):.1f} 分钟" for s in top_time
        )
        time_analysis = f"累计练习约 {total_minutes:.1f} 分钟，耗时主要集中在：{detail}。"
    else:
        time_analysis = "暂无实例运行时长记录（当前没有 challenge_instance 计时数据），启动靶场并提交 Flag 后可查看更准确的时间分布。"

    # 提示依赖分析
    help_info = profile.get("helpTendency") or {}
    level = str(help_info.get("level") or "unknown")
    help_cn = HELP_LEVEL_CN.get(level, level)
    hint_count = int(totals.get("totalHints") or 0)
    chat_count = int(totals.get("totalChats") or 0)
    rationale = str(help_info.get("rationale") or "").strip()
    hint_analysis = f"累计使用分级提示 {hint_count} 次、AI 对话 {chat_count} 次，求助倾向为「{help_cn}」。"
    if rationale:
        hint_analysis += f" {rationale}"

    suggestions = _build_suggestions(profile, stats)
    report: dict[str, Any] = {
        "userId": int(user_id),
        "username": stats["user"]["username"],
        "generatedAt": datetime.now().astimezone().isoformat(timespec="seconds"),
        "profileSource": profile.get("source"),
        "profileModel": profile.get("model"),
        "summary": str(profile.get("summary") or "暂无学习总结"),
        "progress": {
            "solved": int(totals.get("solvedScenes") or 0),
            "attempts": int(totals.get("totalAttempts") or 0),
            "hintCount": hint_count,
            "practicedScenes": int(totals.get("practicedScenes") or 0),
            "scenesTotal": int(totals.get("scenesTotal") or 0),
            "totalTimeMinutes": round(total_minutes, 1),
        },
        "strengths": strengths,
        "weaknesses": weaknesses,
        "timeAnalysis": time_analysis,
        "hintAnalysis": hint_analysis,
        "suggestions": suggestions,
        "abilityRadar": profile.get("abilityRadar") or [],
        "difficultyPreference": profile.get("difficultyPreference") or {},
        "errorPatterns": profile.get("errorPatterns") or [],
        "helpTendency": profile.get("helpTendency") or {},
    }
    report["markdown"] = _build_markdown(report, profile)
    return report