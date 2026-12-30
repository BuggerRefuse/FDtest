"""安全审计与告警（进程内存态，无外部依赖）。

本模块提供一套完整的“失败累计 → 锁定来源 → 产生告警 → 写入审计事件”能力：

- ``record_failure(source)``：记录一次失败尝试；同一来源在 ``FAILURE_WINDOW_SECONDS``
  内累计 ``FAILURE_LIMIT`` 次后锁定 ``LOCK_SECONDS`` 并生成高等级告警；
- ``is_locked(source)``：锁定期内返回 True；
- ``record_success(...)``：把成功事件写入审计事件列表；
- ``snapshot()``：给安全日志页（/audit/）提供指标、告警与事件列表。

⚠ 故意保留的漏洞说明（A09:2025 / CWE-778）见 views.api_recovery：
  恢复 PIN 校验失败时视图直接 return，既没有调用 ``record_failure()``，也没有写审计事件，
  因此 ``_failures`` / ``_locked_until`` / ``_alerts`` 永远不会被填充，
  ``is_locked()`` 恒为 False，安全日志页也看不到任何失败痕迹。
  本模块自身逻辑是正确的——问题出在“失败分支没有接入审计埋点”。
"""

from __future__ import annotations

import threading
import time
from datetime import datetime

# 策略参数：10 分钟内同一来源失败 5 次 → 锁定 15 分钟并触发告警（设计值，当前不会被触发）。
FAILURE_LIMIT = 5
FAILURE_WINDOW_SECONDS = 10 * 60
LOCK_SECONDS = 15 * 60
ALERT_WINDOW_SECONDS = 15 * 60
MAX_EVENTS = 200
MAX_ALERTS = 100

_lock = threading.Lock()
_failures: dict[str, list[float]] = {}
_locked_until: dict[str, float] = {}
_alerts: list[dict] = []
_events: list[dict] = []


def _time_text(ts: float) -> str:
    return datetime.fromtimestamp(ts).strftime("%Y-%m-%d %H:%M:%S")


def client_key(request) -> str:
    """按来源（直连地址）归并失败计数；本服务部署在调度器内网，不读取可伪造的转发头。"""

    return (request.META.get("REMOTE_ADDR") or "unknown").strip() or "unknown"


def is_locked(key: str) -> bool:
    """锁定期内返回 True，并顺带清理已过期的锁定记录。"""

    now = time.time()
    with _lock:
        until = _locked_until.get(key, 0.0)
        if until > now:
            return True
        if until:
            _locked_until.pop(key, None)
        return False


def lock_remaining_seconds(key: str) -> int:
    now = time.time()
    with _lock:
        until = _locked_until.get(key, 0.0)
        return max(0, int(until - now))


def record_failure(key: str, note: str = "恢复 PIN 校验失败") -> bool:
    """记录一次失败尝试；达到阈值时锁定来源并产生告警，返回本次是否触发告警。

    ⚠ 该函数已实现但当前没有任何视图调用它（见模块顶部说明）。
    """

    now = time.time()
    with _lock:
        recent = [t for t in _failures.get(key, []) if now - t <= FAILURE_WINDOW_SECONDS]
        recent.append(now)
        _failures[key] = recent
        if len(recent) >= FAILURE_LIMIT:
            _locked_until[key] = now + LOCK_SECONDS
            if len(_alerts) >= MAX_ALERTS:
                del _alerts[0]
            _alerts.append(
                {
                    "time": _time_text(now),
                    "level": "高",
                    "source": key,
                    "text": (
                        f"来源 {key} 在 {FAILURE_WINDOW_SECONDS // 60} 分钟内连续 "
                        f"{len(recent)} 次{note}，已临时锁定 {LOCK_SECONDS // 60} 分钟"
                    ),
                }
            )
            return True
        return False


def record_success(event_type: str, actor: str, detail: str, source: str) -> None:
    """把一条成功事件写入审计事件列表（最新的在最前）。"""

    now = time.time()
    with _lock:
        _events.insert(
            0,
            {
                "time": _time_text(now),
                "type": event_type,
                "actor": actor,
                "source": source,
                "detail": detail,
            },
        )
        del _events[MAX_EVENTS:]


def snapshot() -> dict:
    """返回安全日志页所需的指标、告警与事件快照。"""

    now = time.time()
    with _lock:
        recent_failures = sum(
            1
            for times in _failures.values()
            for t in times
            if now - t <= ALERT_WINDOW_SECONDS
        )
        locked_sources = sum(1 for until in _locked_until.values() if until > now)
        alerts = [dict(a) for a in _alerts]
        events = [dict(e) for e in _events]
    return {
        "window_minutes": ALERT_WINDOW_SECONDS // 60,
        "lock_minutes": LOCK_SECONDS // 60,
        "failure_limit": FAILURE_LIMIT,
        "recent_failures": recent_failures,
        "locked_sources": locked_sources,
        "alerts": alerts,
        "events": events,
    }