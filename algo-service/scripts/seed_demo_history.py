"""为“用户画像”演示生成一个带真实学习轨迹的演示账号（demo_student / demo123456）。

作用：
- 通过平台注册接口创建 demo_student（若已存在则复用）；
- 重置该账号的学习记录，并写入 8 个场景的提交记录、实例记录、提示/对话事件，
  用于演示能力雷达、难度偏好、错误模式、求助倾向及规则降级画像；
- 只操作 demo_student 自己的数据，不影响 admin 等其他用户。

运行（在 FDtest 根目录，PYTHONPATH 指向 _pydeps）：
    python algo-service\\scripts\\seed_demo_history.py
"""
from __future__ import annotations

import json
import sys
from datetime import datetime, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]  # FDtest
sys.path.insert(0, str(ROOT / "algo-service"))

import httpx  # noqa: E402
import redis  # noqa: E402

from app import db  # noqa: E402
from app.config import settings  # noqa: E402

USERNAME = "demo_student"
PASSWORD = "demo123456"
NICKNAME = "演示学员"


def ensure_user() -> int:
    try:
        httpx.post(
            "http://localhost:8088/api/auth/register",
            json={"username": USERNAME, "password": PASSWORD, "nickname": NICKNAME},
            timeout=8,
        )
    except httpx.HTTPError as exc:
        print(f"[warn] 调用注册接口失败（若用户已存在可忽略）: {exc}")

    with db.get_connection() as conn, conn.cursor() as cur:
        cur.execute("SELECT id FROM sys_user WHERE username = %s", (USERNAME,))
        row = cur.fetchone()
    if not row:
        raise SystemExit("无法找到/创建 demo_student，请确认 web-backend 与 MySQL 已启动")
    return int(row["id"])


# (scene_id, solved, attempts, instances, minutes_first_to_solve, hints, chats)
# instances: [(days_ago_start, duration_minutes)]；多选题内多次启动用于演示耗时求和
DEMO_SCENES = [
    ("cmdi-go-gin", True, 1, [(6, 8)], 8, 0, 0),
    ("sqli-java-spring", True, 2, [(5, 18)], 18, 1, 1),
    ("file-upload-python-django", True, 2, [(4, 30)], 30, 1, 1),
    ("xss-node-express", True, 3, [(3, 20), (2, 15)], 15, 2, 2),
    ("exceptional-go-gin", True, 1, [(3, 15)], 15, 1, 0),
    ("idor-java-spring", False, 4, [(2, 25), (1, 20)], 0, 3, 2),
    ("ssrf-java-spring", False, 2, [(1, 25)], 0, 2, 1),
    ("crypto-go-gin", False, 1, [(1, 12)], 0, 0, 0),
]


def main() -> None:
    user_id = ensure_user()
    now = datetime.now().replace(microsecond=0)
    events_path = settings.events_file
    events_path.parent.mkdir(parents=True, exist_ok=True)

    # 1) 清理旧数据（只清理 demo 用户）
    with db.get_connection() as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM challenge_progress WHERE user_id = %s", (user_id,))
        cur.execute("DELETE FROM challenge_instance WHERE user_id = %s", (user_id,))

    # 清理旧事件行
    if events_path.is_file():
        kept = []
        for line in events_path.read_text(encoding="utf-8").splitlines():
            try:
                ev = json.loads(line)
            except json.JSONDecodeError:
                continue
            if ev.get("userId") != user_id:
                kept.append(line)
        events_path.write_text("\n".join(kept) + ("\n" if kept else ""), encoding="utf-8")

    # 清理 Redis 中该用户的提示计数
    try:
        client = redis.from_url(settings.redis_url, decode_responses=True, protocol=2)
        for key in client.scan_iter(match=f"agent:hint:{user_id}:*"):
            client.delete(key)
        client.close()
    except Exception:
        pass

    events: list[dict] = []
    inst_seq = 0

    with db.get_connection() as conn, conn.cursor() as cur:
        for scene_id, solved, attempts, inst_specs, solve_minutes, hints, chats in DEMO_SCENES:
            first_start = None
            last_update = None
            for days_ago, duration in inst_specs:
                inst_seq += 1
                start = now - timedelta(days=days_ago) - timedelta(minutes=duration + 20)
                end = start + timedelta(minutes=duration)
                if first_start is None:
                    first_start = start
                last_update = end
                cur.execute(
                    """
                    INSERT INTO challenge_instance
                        (instance_id, user_id, username, scene_id, status, access_url,
                         created_at, updated_at, expires_at)
                    VALUES (%s, %s, %s, %s, 'stopped', %s, %s, %s, %s)
                    """,
                    (
                        f"demo-inst-{inst_seq:03d}", user_id, USERNAME, scene_id,
                        f"/instance/demo-inst-{inst_seq:03d}/",
                        start, end, start + timedelta(minutes=30),
                    ),
                )

            first_solved_at = None
            if solved and first_start is not None:
                first_solved_at = first_start + timedelta(minutes=solve_minutes)
                last_update = first_solved_at
            cur.execute(
                """
                INSERT INTO challenge_progress
                    (user_id, scene_id, instance_id, solved, attempts, first_solved_at, updated_at)
                VALUES (%s, %s, %s, %s, %s, %s, %s)
                """,
                (
                    user_id, scene_id, f"demo-inst-{inst_seq:03d}", 1 if solved else 0,
                    attempts, first_solved_at, last_update,
                ),
            )

            # 生成提示事件（level 按次数递增封顶 3）
            for i in range(hints):
                ts = first_start + timedelta(minutes=3 + i * 2)
                events.append({
                    "ts": ts.astimezone().isoformat(), "type": "hint_use", "userId": user_id,
                    "sceneId": scene_id, "level": min(i + 1, 3), "hintCount": i + 1,
                    "message": "卡住了，求提示", "hint": f"第 {min(i + 1, 3)} 级提示（演示数据）",
                })
            # 生成 AI 对话事件
            for i in range(chats):
                ts = first_start + timedelta(minutes=5 + i * 3)
                events.append({
                    "ts": ts.astimezone().isoformat(), "type": "ai_chat", "userId": user_id,
                    "sceneId": scene_id, "message": "这个漏洞怎么分析（演示数据）",
                    "answer": "演示对话回答（仅用于统计对话次数）", "toolCalls": [],
                    "sessionId": "demo", "hintCount": hints,
                })

            if hints:
                try:
                    client = redis.from_url(settings.redis_url, decode_responses=True, protocol=2)
                    client.set(f"agent:hint:{user_id}:{scene_id}", hints)
                    client.close()
                except Exception:
                    pass

    events.sort(key=lambda e: e["ts"])
    with events_path.open("a", encoding="utf-8") as fh:
        for ev in events:
            fh.write(json.dumps(ev, ensure_ascii=False) + "\n")

    print(f"演示账号已就绪：{USERNAME} / {PASSWORD}（userId={user_id}）")
    print(f"已写入 {len(DEMO_SCENES)} 个场景、{inst_seq} 个实例、{len(events)} 条 Agent 事件")
    print("画像接口（需登录后携带 JWT）：GET http://localhost:8088/algo/profile/%d" % user_id)


if __name__ == "__main__":
    main()