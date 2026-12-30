"""用户画像接口端到端冒烟测试（经网关 8088 访问）。

覆盖：
1. 登录 demo_student；
2. 首次获取画像（结构校验：6 个雷达维度、难度偏好、错误模式、求助倾向）；
3. 第二次获取命中 Redis 缓存；
4. POST /algo/profile/{id}/refresh 强制刷新；
5. 普通用户访问他人画像返回 403。

运行：python algo-service\\scripts\\smoke_test_profile.py
"""
from __future__ import annotations

import sys

import httpx

GATEWAY = "http://localhost:8088"
USERNAME = "demo_student"
PASSWORD = "demo123456"


def main() -> int:
    client = httpx.Client(base_url=GATEWAY, timeout=15)
    login = client.post("/api/auth/login", json={"username": USERNAME, "password": PASSWORD}).json()
    token = login["data"]["token"]
    headers = {"Authorization": f"Bearer {token}"}
    user_id = login["data"]["user"]["id"]
    print(f"[login] {USERNAME} userId={user_id}")

    first = client.get(f"/algo/profile/{user_id}", headers=headers).json()
    profile = first["data"]["profile"]
    assert profile["userId"] == user_id
    assert len(profile["abilityRadar"]) == 6, profile["abilityRadar"]
    assert all(0 <= item["score"] <= 100 for item in profile["abilityRadar"])
    assert profile["difficultyPreference"]["preferred"] in ("easy", "medium", "hard", "unknown")
    assert isinstance(profile["errorPatterns"], list)
    assert profile["helpTendency"]["level"] in ("independent", "moderate", "dependent", "unknown")
    print(f"[profile] source={profile['source']} model={profile['model']} "
          f"radar={ {r['dimension']: r['score'] for r in profile['abilityRadar']} }")

    second = client.get(f"/algo/profile/{user_id}", headers=headers).json()
    assert second["data"]["cache"]["hit"] is True, second["data"]["cache"]
    print(f"[cache] second call hit={second['data']['cache']['hit']} layer={second['data']['cache']['layer']}")

    refreshed = client.post(f"/algo/profile/{user_id}/refresh", headers=headers).json()
    assert refreshed["data"]["cache"]["hit"] is False
    print(f"[refresh] forced regenerate, generatedAt={refreshed['data']['profile']['generatedAt']}")

    other = client.get("/algo/profile/1", headers=headers)
    assert other.status_code == 403, other.status_code
    print(f"[rbac] demo_student -> profile/1 => HTTP {other.status_code} (expected 403)")

    stats = client.get(f"/algo/profile/{user_id}/stats", headers=headers).json()["data"]
    print(f"[stats] practiced={stats['totals']['practicedScenes']} solved={stats['totals']['solvedScenes']} "
          f"attempts={stats['totals']['totalAttempts']} hints={stats['totals']['totalHints']}")
    print("ALL PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())