"""验证画像事件采集：优先 MySQL learning_event，无数据时降级读取 JSONL。"""
from __future__ import annotations

import json
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app import data_collector, db  # noqa: E402
from app.config import settings  # noqa: E402


def test_prefers_mysql_and_falls_back_to_jsonl():
    original_events_file = settings.agent_events_file
    original_fetch = db.fetch_agent_events
    try:
        with tempfile.TemporaryDirectory() as tmp:
            event_file = Path(tmp) / "agent_events.jsonl"
            event_file.write_text(
                json.dumps({"type": "ai_chat", "userId": 7, "sceneId": "old-jsonl"}) + "\n",
                encoding="utf-8",
            )
            settings.agent_events_file = str(event_file)

            db.fetch_agent_events = lambda user_id, limit=2000: [
                {"scene_id": "sqli-java-spring", "event_type": "ai_chat"},
                {"scene_id": "sqli-java-spring", "event_type": "agent_complete"},
            ]
            stats = data_collector._read_agent_events(7)
            assert stats["total"] == 2, stats
            assert stats["aiChats"] == 1 and stats["agentCompletes"] == 1, stats
            assert "sqli-java-spring" in stats["byScene"], stats
            assert "old-jsonl" not in stats["byScene"], "主库有事件时不应再读 JSONL 造成重复计数"

            db.fetch_agent_events = lambda user_id, limit=2000: []
            fallback = data_collector._read_agent_events(7)
            assert fallback["total"] == 1 and fallback["aiChats"] == 1, fallback
            assert fallback["byScene"]["old-jsonl"]["chats"] == 1, fallback
    finally:
        settings.agent_events_file = original_events_file
        db.fetch_agent_events = original_fetch


if __name__ == "__main__":
    test_prefers_mysql_and_falls_back_to_jsonl()
    print("[ok] Agent 事件采集：MySQL 优先、JSONL 降级且不重复计数")
