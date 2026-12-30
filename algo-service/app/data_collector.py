"""学习数据采集与特征统计。

数据来源（全部只读）：
1. MySQL.challenge_progress    —— 每个场景的提交次数、是否通关、首次通关时间
2. MySQL.challenge_instance    —— 每个场景启动过多少次实例、启动/释放时间（用于估算耗时）
3. MySQL.audit_log             —— 登录、启动、释放、提交等审计动作次数
4. MySQL.sys_user              —— 用户名、昵称等基础信息
5. MySQL.learning_event       —— AI 对话 / 分级提示 / 代完成事件（主数据源）
6. agent-service/data/agent_events.jsonl —— 事件未上报成功时的本地降级数据源
7. Redis agent:hint:{uid}:{scene} —— 分级提示累计次数（与事件统计取较大值，防漏记）
8. challenges/*/meta.json      —— 场景分类、难度、技术栈、能力维度归属

采集结果只包含统计量与事件计数，不把聊天原文、flag 等敏感内容放进画像输入。
"""
from __future__ import annotations

import hashlib
import json
from datetime import datetime, timedelta
from typing import Any

from . import db
from .config import settings
from .schemas import RADAR_DIMENSIONS


class UserNotFoundError(LookupError):
    pass


# 15 个场景 -> 6 个能力雷达维度的映射（新增场景时在此补充；未收录的归入“其他”）
SCENE_DIMENSION: dict[str, str] = {
    "sqli-java-spring": "注入利用",
    "xss-node-express": "注入利用",
    "cmdi-go-gin": "注入利用",
    "ssrf-java-spring": "访问控制",
    "idor-java-spring": "访问控制",
    "csrf-java-spring": "访问控制",
    "path-traversal-node-express": "访问控制",
    "xxe-python-django": "配置与供应链",
    "supply-chain-node-express": "配置与供应链",
    "auth-jwt-java-spring": "认证与加密",
    "crypto-go-gin": "认证与加密",
    "file-upload-python-django": "数据完整性",
    "deserialize-python-django": "数据完整性",
    "logging-python-django": "日志与异常处理",
    "exceptional-go-gin": "日志与异常处理",
}

DIFFICULTIES = ("easy", "medium", "hard")


def _parse_dt(value: Any) -> datetime | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return value
    try:
        return datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        return None


def _as_bool(value: Any) -> bool:
    """兼容 MySQL BIT(1) 的返回值。

    JPA 把 boolean 映射成 bit(1)，PyMySQL 会返回 b'\\x00' / b'\\x01'；
    直接 bool(b'\\x00') 会得到 True，必须按字节内容判断。
    """
    if isinstance(value, (bytes, bytearray)):
        return any(byte != 0 for byte in value)
    if isinstance(value, str):
        return value.strip().lower() in ("1", "true", "yes")
    return bool(value)


def load_scene_catalog() -> dict[str, dict[str, Any]]:
    """扫描 challenges/*/meta.json，得到场景档案（跳过模板目录）。"""
    catalog: dict[str, dict[str, Any]] = {}
    root = settings.challenges_dir
    if not root.is_dir():
        return catalog
    for meta_file in sorted(root.glob("*/meta.json")):
        try:
            meta = json.loads(meta_file.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
        scene_id = str(meta.get("id") or "").strip()
        if not scene_id or scene_id == "replace-with-scenario-id":
            continue
        tech = meta.get("techStack") or {}
        catalog[scene_id] = {
            "id": scene_id,
            "name": meta.get("name") or scene_id,
            "category": meta.get("category") or "未分类",
            "owasp": meta.get("owasp") or "",
            "difficulty": str(meta.get("difficulty") or "unknown").lower(),
            "language": tech.get("language") or "",
            "framework": tech.get("framework") or "",
            "dimension": SCENE_DIMENSION.get(scene_id, "其他"),
        }
    return catalog


def _count_agent_event(result: dict[str, Any], scene_id: str, ev_type: Any) -> None:
    scene_bucket = result["byScene"].setdefault(scene_id, {"chats": 0, "hints": 0, "completes": 0})
    result["total"] += 1
    if ev_type == "ai_chat":
        result["aiChats"] += 1
        scene_bucket["chats"] += 1
    elif ev_type == "hint_use":
        result["hintEvents"] += 1
        scene_bucket["hints"] += 1
    elif ev_type == "agent_complete":
        result["agentCompletes"] += 1
        scene_bucket["completes"] += 1


def _read_agent_events(user_id: int) -> dict[str, Any]:
    """统计该用户的 Agent 行为事件（只统计元数据，不读取 message/answer 原文）。

    数据源优先级：
    1. MySQL.learning_event（agent-service 配置 INTERNAL_EVENT_URL 时写入的后端主库）；
    2. 若主库尚无该用户的 Agent 事件，再降级读取本地 JSONL（未配置内部接口或上报失败）。
    只要主库已有事件就只信任主库，避免与历史 JSONL 重复计数。
    """
    result: dict[str, Any] = {
        "total": 0,
        "aiChats": 0,
        "hintEvents": 0,
        "agentCompletes": 0,
        "byScene": {},
    }

    for ev in db.fetch_agent_events(user_id):
        scene_id = str(ev.get("scene_id") or "")
        if not scene_id:
            continue
        _count_agent_event(result, scene_id, ev.get("event_type"))
    if result["total"] > 0:
        return result

    path = settings.events_file
    if not path.is_file():
        return result
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except OSError:
        return result

    for line in lines:
        line = line.strip()
        if not line:
            continue
        try:
            ev = json.loads(line)
        except json.JSONDecodeError:
            continue
        if ev.get("userId") != user_id:
            continue
        scene_id = str(ev.get("sceneId") or "")
        if not scene_id:
            continue
        _count_agent_event(result, scene_id, ev.get("type"))
    return result


def _read_redis_hints(user_id: int) -> tuple[dict[str, int], bool]:
    """读取 Redis 中 agent:hint:{uid}:{scene} 的累计提示次数。返回 (map, redis可用)。"""
    hints: dict[str, int] = {}
    try:
        import redis

        client = redis.from_url(settings.redis_url, decode_responses=True, protocol=2,
                                socket_connect_timeout=2, socket_timeout=2)
        prefix = f"agent:hint:{user_id}:"
        for key in client.scan_iter(match=f"{prefix}*", count=200):
            scene_id = key[len(prefix):]
            raw = client.get(key)
            try:
                hints[scene_id] = int(raw or 0)
            except (TypeError, ValueError):
                continue
        client.close()
        return hints, True
    except Exception:  # Redis 不可用时降级为 JSONL 统计
        return hints, False


def _duration_minutes(instances: list[dict[str, Any]], solved: bool,
                      first_solved_at: datetime | None, now: datetime) -> float:
    """近似学习耗时（分钟）。

    - 已通关：首次通关时间 - 第一次启动实例时间（更能代表解决该场景的耗时）；
    - 未通关：各次实例运行时长求和（running 状态的实例算到当前时刻）。
    """
    starts = [dt for inst in instances if (dt := _parse_dt(inst.get("created_at")))]
    if solved and first_solved_at and starts:
        span = (first_solved_at - min(starts)).total_seconds() / 60
        if span >= 0:
            return round(span, 1)

    total = timedelta(0)
    for inst in instances:
        start = _parse_dt(inst.get("created_at"))
        if not start:
            continue
        end = _parse_dt(inst.get("updated_at")) or start
        if str(inst.get("status")) == "running":
            end = max(end, now)
        if end < start:
            end = start
        total += end - start
    return round(total.total_seconds() / 60, 1)


def _empty_dim_bucket() -> dict[str, Any]:
    return {
        "scenesTotal": 0,
        "practiced": 0,
        "solved": 0,
        "attempts": 0,
        "failedAttempts": 0,
        "hints": 0,
        "chats": 0,
        "completes": 0,
        "minutes": 0.0,
    }


def collect_stats(user_id: int) -> dict[str, Any]:
    """采集并聚合用户的全部学习行为统计。"""
    user = db.fetch_user(user_id)
    if not user:
        raise UserNotFoundError(f"user {user_id} not found")

    catalog = load_scene_catalog()
    progress_rows = {row["scene_id"]: row for row in db.fetch_progress(user_id)}
    instances_by_scene: dict[str, list[dict[str, Any]]] = {}
    for inst in db.fetch_instances(user_id):
        instances_by_scene.setdefault(inst["scene_id"], []).append(inst)
    events = _read_agent_events(user_id)
    redis_hints, redis_ok = _read_redis_hints(user_id)
    try:
        audit_counts = db.fetch_audit_action_counts(user_id)
    except Exception:
        audit_counts = {}

    all_scene_ids = list(catalog.keys())
    extras = (
        set(progress_rows)
        | set(instances_by_scene)
        | set(events["byScene"])
        | set(redis_hints)
    ) - set(catalog)
    all_scene_ids.extend(sorted(extras))

    now = datetime.now()
    scenes: list[dict[str, Any]] = []
    dims: dict[str, dict[str, Any]] = {d: _empty_dim_bucket() for d in RADAR_DIMENSIONS}
    diffs: dict[str, dict[str, Any]] = {
        d: {"scenesTotal": 0, "practiced": 0, "solved": 0, "attempts": 0, "failedAttempts": 0, "hints": 0, "minutes": 0.0}
        for d in DIFFICULTIES
    }

    for scene_id in all_scene_ids:
        meta = catalog.get(scene_id) or {
            "id": scene_id,
            "name": scene_id,
            "category": "未知",
            "owasp": "",
            "difficulty": "unknown",
            "language": "",
            "framework": "",
            "dimension": "其他",
        }
        progress = progress_rows.get(scene_id, {})
        solved = _as_bool(progress.get("solved", False))
        attempts = int(progress.get("attempts") or 0)
        failed_attempts = max(0, attempts - (1 if solved else 0))
        first_solved_at = _parse_dt(progress.get("first_solved_at"))
        instances = instances_by_scene.get(scene_id, [])
        launch_count = len(instances)

        if solved and first_solved_at:
            progress_state = "solved"
        elif attempts > 0 or launch_count > 0 or scene_id in events["byScene"] or scene_id in redis_hints:
            progress_state = "attempted"
        else:
            progress_state = "not_started"

        ev = events["byScene"].get(scene_id, {"chats": 0, "hints": 0, "completes": 0})
        hint_count = max(int(redis_hints.get(scene_id, 0)), int(ev.get("hints", 0)))
        chat_count = int(ev.get("chats", 0))
        complete_count = int(ev.get("completes", 0))
        practiced = progress_state != "not_started"
        explicit_seconds = int(progress.get("time_spent_seconds") or 0)
        if explicit_seconds > 0:
            minutes = round(explicit_seconds / 60, 1)
        else:
            minutes = _duration_minutes(instances, solved, first_solved_at, now) if instances else 0.0

        record = {
            "sceneId": scene_id,
            "name": meta["name"],
            "category": meta["category"],
            "owasp": meta["owasp"],
            "difficulty": meta["difficulty"],
            "language": meta["language"],
            "framework": meta["framework"],
            "dimension": meta["dimension"],
            "state": progress_state,
            "practiced": practiced,
            "solved": solved,
            "attempts": attempts,
            "failedAttempts": failed_attempts,
            "launchCount": launch_count,
            "hintCount": hint_count,
            "chatCount": chat_count,
            "completeCount": complete_count,
            "firstSolvedAt": first_solved_at.isoformat(timespec="seconds") if first_solved_at else None,
            "lastUpdatedAt": (
                progress.get("updated_at").isoformat(timespec="seconds")
                if isinstance(progress.get("updated_at"), datetime) else None
            ),
            "timeSpentMinutes": minutes,
            "timeSpentSeconds": explicit_seconds,
        }
        scenes.append(record)

        dim = dims.setdefault(meta["dimension"], _empty_dim_bucket())
        dim["scenesTotal"] += 1
        diff = diffs.setdefault(meta["difficulty"], {
            "scenesTotal": 0, "practiced": 0, "solved": 0, "attempts": 0, "failedAttempts": 0, "hints": 0, "minutes": 0.0,
        })
        diff["scenesTotal"] += 1
        if practiced:
            dim["practiced"] += 1
            diff["practiced"] += 1
        if solved:
            dim["solved"] += 1
            diff["solved"] += 1
        dim["attempts"] += attempts
        diff["attempts"] += attempts
        dim["failedAttempts"] += failed_attempts
        diff["failedAttempts"] += failed_attempts
        dim["hints"] += hint_count
        diff["hints"] += hint_count
        dim["chats"] += chat_count
        dim["completes"] += complete_count
        dim["minutes"] = round(dim["minutes"] + minutes, 1)
        diff["minutes"] = round(diff["minutes"] + minutes, 1)

    practiced_scenes = [s for s in scenes if s["practiced"]]
    solved_scenes = [s for s in scenes if s["solved"]]
    total_attempts = sum(s["attempts"] for s in scenes)
    failed_attempts = sum(s["failedAttempts"] for s in scenes)
    total_hints = sum(s["hintCount"] for s in scenes)
    total_chats = sum(s["chatCount"] for s in scenes)
    total_completes = sum(s["completeCount"] for s in scenes)
    total_minutes = round(sum(s["timeSpentMinutes"] for s in scenes), 1)

    # 数据完整度：有练习的场景覆盖度 + 行为日志丰富度，取值 0~1
    coverage = min(1.0, len(practiced_scenes) / 5) * 0.6
    signal = min(1.0, (total_attempts + total_hints + total_chats) / 10) * 0.4
    data_completeness = round(coverage + signal, 2)

    totals = {
        "scenesTotal": len(catalog) if catalog else len(scenes),
        "practicedScenes": len(practiced_scenes),
        "submittedScenes": sum(1 for s in scenes if s["attempts"] > 0),
        "solvedScenes": len(solved_scenes),
        "passRate": round(len(solved_scenes) / len(practiced_scenes), 2) if practiced_scenes else 0.0,
        "totalAttempts": total_attempts,
        "failedAttempts": failed_attempts,
        "totalHints": total_hints,
        "totalChats": total_chats,
        "totalCompletes": total_completes,
        "totalTimeMinutes": total_minutes,
        "redisAvailable": redis_ok,
        "auditActions": audit_counts,
        "dataCompleteness": data_completeness,
    }

    stats = {
        "user": {
            "id": int(user["id"]),
            "username": user["username"],
            "nickname": user.get("nickname") or user["username"],
            "role": user.get("role") or "USER",
            "createdAt": user["created_at"].isoformat(timespec="seconds") if isinstance(user.get("created_at"), datetime) else None,
        },
        "totals": totals,
        "byDimension": dims,
        "byDifficulty": diffs,
        "scenes": scenes,
        "generatedAt": now.isoformat(timespec="seconds"),
    }
    stats["fingerprint"] = compute_fingerprint(stats)
    return stats


def compute_fingerprint(stats: dict[str, Any]) -> str:
    """根据影响画像的关键学习数据生成指纹，用于判断缓存是否过期。

    刻意不包含时间相关字段（耗时、生成时间），否则运行中的实例会让指纹每次变化。
    """
    features = {
        "totals": {
            k: stats["totals"].get(k)
            for k in ("practicedScenes", "solvedScenes", "totalAttempts", "failedAttempts",
                      "totalHints", "totalChats", "totalCompletes")
        },
        "scenes": [
            {
                "id": s["sceneId"],
                "solved": s["solved"],
                "attempts": s["attempts"],
                "launchCount": s["launchCount"],
                "hints": s["hintCount"],
                "chats": s["chatCount"],
                "completes": s["completeCount"],
            }
            for s in stats["scenes"]
        ],
    }
    raw = json.dumps(features, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()