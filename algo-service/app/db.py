"""MySQL 访问层：学习数据读取 + 画像表持久化。

设计取舍：
- algo-service 直接读平台已有的学习记录表（只读），不修改 web-backend 的任何代码；
- 画像结果写入自己的 user_profile 表，Redis 作为一级缓存；
- MySQL 连接用 PyMySQL（同步），FastAPI 的同步路由会在线程池中执行，不阻塞事件循环。
"""
from __future__ import annotations

import json
from datetime import datetime
from typing import Any

import pymysql
from pymysql.cursors import DictCursor

from .config import settings

CREATE_PROFILE_TABLE_SQL = """
CREATE TABLE IF NOT EXISTS user_profile (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    user_id      BIGINT       NOT NULL,
    profile_json LONGTEXT     NOT NULL,
    fingerprint  VARCHAR(64)  NOT NULL,
    source       VARCHAR(16)  NOT NULL,
    model        VARCHAR(64)  NULL,
    generated_at DATETIME     NOT NULL,
    expires_at   DATETIME     NOT NULL,
    updated_at   DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_profile_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
"""


def get_connection() -> pymysql.Connection:
    return pymysql.connect(
        host=settings.db_host,
        port=settings.db_port,
        user=settings.db_user,
        password=settings.db_password,
        database=settings.db_name,
        charset="utf8mb4",
        cursorclass=DictCursor,
        autocommit=True,
        connect_timeout=5,
        read_timeout=10,
    )


def init_profile_table() -> None:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(CREATE_PROFILE_TABLE_SQL)


# ---------------- 平台学习数据（只读） ----------------

def fetch_user(user_id: int) -> dict[str, Any] | None:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            "SELECT id, username, nickname, role, enabled, created_at FROM sys_user WHERE id = %s",
            (user_id,),
        )
        return cur.fetchone()


def fetch_progress(user_id: int) -> list[dict[str, Any]]:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            """
            SELECT scene_id, instance_id, solved, attempts, time_spent_seconds,
                   first_solved_at, updated_at
            FROM challenge_progress
            WHERE user_id = %s
            ORDER BY updated_at ASC
            """,
            (user_id,),
        )
        return list(cur.fetchall())


def fetch_instances(user_id: int) -> list[dict[str, Any]]:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            """
            SELECT instance_id, scene_id, status, created_at, updated_at, expires_at
            FROM challenge_instance
            WHERE user_id = %s
            ORDER BY created_at ASC
            """,
            (user_id,),
        )
        return list(cur.fetchall())


def fetch_audit_action_counts(user_id: int) -> dict[str, int]:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            "SELECT action, COUNT(*) AS cnt FROM audit_log WHERE user_id = %s GROUP BY action",
            (user_id,),
        )
        return {row["action"]: int(row["cnt"]) for row in cur.fetchall()}


def fetch_learning_events(user_id: int, limit: int = 200) -> list[dict[str, Any]]:
    """读取 learning_event 中该用户带场景的学习事件（按时间升序）。

    该表由新版 web-backend 自动建立；旧库没有该表时返回空列表，由调用方降级
    使用 challenge_progress / agent_events 构造序列。
    """
    try:
        with get_connection() as conn, conn.cursor() as cur:
            cur.execute(
                """
                SELECT scene_id, event_type, result, created_at
                FROM learning_event
                WHERE user_id = %s AND scene_id IS NOT NULL AND scene_id <> ''
                ORDER BY created_at ASC, id ASC
                LIMIT %s
                """,
                (user_id, int(limit)),
            )
            return list(cur.fetchall())
    except Exception:
        return []


def fetch_agent_events(user_id: int, limit: int = 2000) -> list[dict[str, Any]]:
    """读取 learning_event 中 Agent 上报的三类行为事件（画像统计主数据源）。

    agent-service 配置 INTERNAL_EVENT_URL 后只把事件写入该表，不再写 JSONL；
    因此画像采集优先从 MySQL 聚合，查询失败或表不存在时返回空列表，由调用方
    降级读取本地 JSONL。
    """
    try:
        with get_connection() as conn, conn.cursor() as cur:
            cur.execute(
                """
                SELECT event_id, scene_id, event_type, payload, created_at
                FROM learning_event
                WHERE user_id = %s
                  AND scene_id IS NOT NULL AND scene_id <> ''
                  AND event_type IN ('ai_chat', 'hint_use', 'agent_complete')
                ORDER BY created_at ASC, id ASC
                LIMIT %s
                """,
                (user_id, int(limit)),
            )
            return list(cur.fetchall())
    except Exception:
        return []


# ---------------- 画像表（读写） ----------------

def fetch_cached_profile(user_id: int) -> dict[str, Any] | None:
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            """
            SELECT user_id, profile_json, fingerprint, source, model, generated_at, expires_at, updated_at
            FROM user_profile WHERE user_id = %s
            """,
            (user_id,),
        )
        row = cur.fetchone()
    if not row:
        return None
    try:
        row["profile"] = json.loads(row.pop("profile_json"))
    except json.JSONDecodeError:
        return None
    return row


def upsert_profile(
    user_id: int,
    profile: dict[str, Any],
    fingerprint: str,
    source: str,
    model: str | None,
    generated_at: datetime,
    expires_at: datetime,
) -> None:
    payload = json.dumps(profile, ensure_ascii=False)
    now = datetime.now()
    with get_connection() as conn, conn.cursor() as cur:
        cur.execute(
            """
            INSERT INTO user_profile
                (user_id, profile_json, fingerprint, source, model, generated_at, expires_at, updated_at)
            VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
            ON DUPLICATE KEY UPDATE
                profile_json = VALUES(profile_json),
                fingerprint  = VALUES(fingerprint),
                source       = VALUES(source),
                model        = VALUES(model),
                generated_at = VALUES(generated_at),
                expires_at   = VALUES(expires_at),
                updated_at   = VALUES(updated_at)
            """,
            (user_id, payload, fingerprint, source, model, generated_at, expires_at, now),
        )