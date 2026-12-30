"""不依赖数据库/网络的单元测试：验证规则降级画像与 LLM JSON 解析。

运行：在 algo-service 目录执行
    python tests\test_profile.py
"""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.fallback import _dimension_score, build_rule_based_profile  # noqa: E402
from app.llm_client import LLMError, _extract_json_object  # noqa: E402
from app.schemas import RADAR_DIMENSIONS  # noqa: E402


def _empty_dim():
    return {"scenesTotal": 0, "practiced": 0, "solved": 0, "attempts": 0,
            "failedAttempts": 0, "hints": 0, "chats": 0, "completes": 0, "minutes": 0.0}


def make_stats(practiced_solved: bool = True) -> dict:
    dims = {d: _empty_dim() for d in RADAR_DIMENSIONS}
    if practiced_solved:
        dims["注入利用"].update(scenesTotal=3, practiced=2, solved=2, attempts=3, failedAttempts=1, hints=1)
        dims["访问控制"].update(scenesTotal=4, practiced=2, solved=0, attempts=5, failedAttempts=5, hints=4, chats=3)
    return {
        "user": {"id": 99, "username": "unit_test", "nickname": "单测用户", "role": "USER"},
        "totals": {
            "scenesTotal": 15,
            "practicedScenes": 4 if practiced_solved else 0,
            "submittedScenes": 4 if practiced_solved else 0,
            "solvedScenes": 2 if practiced_solved else 0,
            "passRate": 0.5 if practiced_solved else 0.0,
            "totalAttempts": 8 if practiced_solved else 0,
            "failedAttempts": 6 if practiced_solved else 0,
            "totalHints": 5 if practiced_solved else 0,
            "totalChats": 3 if practiced_solved else 0,
            "totalCompletes": 0,
            "totalTimeMinutes": 90.0 if practiced_solved else 0.0,
            "dataCompleteness": 0.62 if practiced_solved else 0.0,
            "redisAvailable": True,
            "auditActions": {},
        },
        "byDimension": dims,
        "byDifficulty": {
            "easy": {"scenesTotal": 4, "practiced": 2 if practiced_solved else 0, "solved": 2 if practiced_solved else 0,
                     "attempts": 2 if practiced_solved else 0, "failedAttempts": 0, "hints": 1 if practiced_solved else 0,
                     "minutes": 20.0 if practiced_solved else 0.0},
            "medium": {"scenesTotal": 9, "practiced": 2 if practiced_solved else 0, "solved": 0,
                       "attempts": 6 if practiced_solved else 0, "failedAttempts": 6 if practiced_solved else 0,
                       "hints": 4 if practiced_solved else 0, "minutes": 70.0 if practiced_solved else 0.0},
            "hard": {"scenesTotal": 2, "practiced": 0, "solved": 0, "attempts": 0, "failedAttempts": 0, "hints": 0, "minutes": 0.0},
        },
        "scenes": [] if not practiced_solved else [
            {"sceneId": "sqli-java-spring", "name": "SQL注入", "difficulty": "easy", "practiced": True,
             "solved": True, "attempts": 1, "failedAttempts": 0, "launchCount": 1, "hintCount": 0,
             "chatCount": 0, "completeCount": 0, "state": "solved", "timeSpentMinutes": 10.0},
            {"sceneId": "xss-node-express", "name": "XSS", "difficulty": "easy", "practiced": True,
             "solved": True, "attempts": 1, "failedAttempts": 0, "launchCount": 1, "hintCount": 1,
             "chatCount": 0, "completeCount": 0, "state": "solved", "timeSpentMinutes": 10.0},
            {"sceneId": "idor-java-spring", "name": "越权", "difficulty": "medium", "practiced": True,
             "solved": False, "attempts": 3, "failedAttempts": 3, "launchCount": 2, "hintCount": 3,
             "chatCount": 2, "completeCount": 0, "state": "attempted", "timeSpentMinutes": 40.0},
            {"sceneId": "ssrf-java-spring", "name": "SSRF", "difficulty": "medium", "practiced": True,
             "solved": False, "attempts": 2, "failedAttempts": 2, "launchCount": 1, "hintCount": 1,
             "chatCount": 1, "completeCount": 0, "state": "attempted", "timeSpentMinutes": 30.0},
        ],
        "fingerprint": "test-fingerprint",
    }


def test_rule_based_profile():
    stats = make_stats(True)
    payload = build_rule_based_profile(stats)
    radar = payload.abilityRadar
    assert [r.dimension for r in radar] == RADAR_DIMENSIONS, [r.dimension for r in radar]
    assert all(0 <= r.score <= 100 for r in radar)
    scores = {r.dimension: r.score for r in radar}
    # 注入维度：2/2 通关，应明显高于 0 通关的访问控制维度
    assert scores["注入利用"] > 70, scores
    assert scores["访问控制"] < scores["注入利用"], scores
    # 未练习维度为 0
    assert scores["数据完整性"] == 0
    assert payload.difficultyPreference.preferred == "easy"
    assert payload.helpTendency.level in ("moderate", "dependent")
    assert payload.errorPatterns, "应有错误模式"
    assert any("提交准确率" in e.pattern for e in payload.errorPatterns)
    assert payload.helpTendency.hintRate == 1.25
    print("[ok] 规则画像：", {k: scores[k] for k in RADAR_DIMENSIONS})
    print("     难度偏好:", payload.difficultyPreference.preferred,
          "| 求助倾向:", payload.helpTendency.level,
          "| 错误模式数:", len(payload.errorPatterns))


def test_rule_based_no_data():
    stats = make_stats(False)
    payload = build_rule_based_profile(stats)
    assert [r.dimension for r in payload.abilityRadar] == RADAR_DIMENSIONS
    assert all(r.score == 0 for r in payload.abilityRadar)
    assert payload.difficultyPreference.preferred == "unknown"
    assert payload.helpTendency.level == "unknown"
    assert "数据不足" in payload.summary
    print("[ok] 无数据降级画像结构正常")


def test_agent_complete_penalty():
    base = {"practiced": 1, "solved": 1, "attempts": 1, "hints": 0, "completes": 0}
    score_before, _ = _dimension_score(base)
    one_complete = {**base, "completes": 1}
    score_after, evidence = _dimension_score(one_complete)
    assert score_before == 100 and score_after == 85, (score_before, score_after)
    assert "代完成 1 次" in evidence
    capped = {**base, "completes": 5}
    score_capped, _ = _dimension_score(capped)
    assert score_capped == 70, score_capped
    print("[ok] 代完成扣分：单次 -15，封顶 -30，并写入画像证据")


def test_extract_json():
    obj = _extract_json_object('```json\n{"a": 1, "b": {"c": "中文"}}\n```')
    assert obj == {"a": 1, "b": {"c": "中文"}}
    try:
        _extract_json_object("这不是 JSON")
    except LLMError:
        pass
    else:
        raise AssertionError("非 JSON 输出应抛 LLMError")
    print("[ok] LLM JSON 提取正常")


if __name__ == "__main__":
    test_rule_based_profile()
    test_rule_based_no_data()
    test_agent_complete_penalty()
    test_extract_json()
    print("全部单元测试通过")