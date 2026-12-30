"""推荐算法 + 学习报告接口端到端冒烟测试（经网关 8088 访问）。

覆盖：
1. 登录 demo_student 与 admin；
2. 健康检查确认 SASRec 模型已加载；
3. /algo/recommendations?userId=2&topK=3 返回 Top-K 场景与可解释理由；
4. topK=5、路径兼容接口返回正常；
5. /algo/report/2 返回学习报告完整字段；
6. /algo/recommendations/metrics 返回离线评估指标；
7. 权限：普通用户访问他人推荐/报告 403，未登录 401，管理员可访问任意用户。

运行：python algo-service\\scripts\\smoke_test_recommend.py
"""
from __future__ import annotations

import sys

import httpx

GATEWAY = "http://localhost:8088"
USERNAME = "demo_student"
PASSWORD = "demo123456"


def main() -> int:
    client = httpx.Client(base_url=GATEWAY, timeout=30)
    login = client.post("/api/auth/login", json={"username": USERNAME, "password": PASSWORD}).json()
    token = login["data"]["token"]
    headers = {"Authorization": f"Bearer {token}"}
    user_id = login["data"]["user"]["id"]
    print(f"[login] {USERNAME} userId={user_id}")

    health = client.get("/algo/health", headers=headers).json()["data"]
    rec_status = health["recommendation"]
    assert rec_status["loaded"] is True, rec_status
    assert rec_status["loadError"] is None, rec_status
    print(f"[health] SASRec loaded={rec_status['loaded']} trainedAt={rec_status['trainedAt']} "
          f"vocab={rec_status['vocabSize']}")

    resp = client.get("/algo/recommendations", params={"userId": user_id, "topK": 3}, headers=headers)
    assert resp.status_code == 200, resp.text
    data = resp.json()["data"]
    items = data["items"]
    assert len(items) == 3, items
    assert "SASRec" in data["model"], data["model"]
    assert data["historySequence"], data["historySequence"]
    for idx, item in enumerate(items, start=1):
        assert item["rank"] == idx
        assert item["sceneId"] and item["sceneName"]
        assert 0.0 <= float(item["score"]) <= 1.0
        assert len(item["reason"]) >= 10
    scores = [float(i["score"]) for i in items]
    assert scores == sorted(scores, reverse=True), scores
    print(f"[recommend] model={data['model']} mode={data['mode']} history={len(data['historySequence'])}")
    for item in items:
        print(f"   #{item['rank']} {item['sceneId']} ({item['difficulty']}) "
              f"score={item['score']} sasrec={item['sasrecScore']} | {item['reason']}")

    top5 = client.get("/algo/recommendations", params={"userId": user_id, "topK": 5}, headers=headers).json()["data"]
    assert len(top5["items"]) == 5
    path_form = client.get(f"/algo/recommendations/{user_id}", params={"topK": 3}, headers=headers).json()["data"]
    compat_form = client.get(f"/algo/recommend/{user_id}", params={"topK": 3}, headers=headers).json()["data"]
    assert len(path_form["items"]) == 3 and len(compat_form["items"]) == 3
    print("[compat] topK=5 / path /recommendations/{id} / /recommend/{id} all OK")

    report_resp = client.get(f"/algo/report/{user_id}", headers=headers)
    assert report_resp.status_code == 200, report_resp.text
    report = report_resp.json()["data"]
    for field in ("userId", "generatedAt", "summary", "progress", "strengths",
                  "weaknesses", "timeAnalysis", "hintAnalysis", "suggestions", "markdown"):
        assert field in report, f"missing {field}"
    assert report["progress"]["solved"] >= 0
    assert isinstance(report["suggestions"], list) and report["suggestions"]
    assert "# 学习画像报告" in report["markdown"]
    print(f"[report] summary={report['summary'][:40]}... progress={report['progress']} "
          f"suggestions={len(report['suggestions'])}")

    metrics = client.get("/algo/recommendations/metrics", headers=headers).json()["data"]["evaluation"]
    assert "HR@5" in metrics["metrics"] and "NDCG@5" in metrics["metrics"]
    assert 0.0 <= metrics["metrics"]["HR@5"] <= 1.0
    assert 0.0 <= metrics["metrics"]["NDCG@5"] <= 1.0
    print(f"[metrics] HR@3={metrics['metrics']['HR@3']} NDCG@3={metrics['metrics']['NDCG@3']} "
          f"HR@5={metrics['metrics']['HR@5']} NDCG@5={metrics['metrics']['NDCG@5']} "
          f"(baseline NDCG@5={metrics['popularityBaseline']['NDCG@5']})")

    # 权限校验
    assert client.get("/algo/recommendations", params={"userId": 1}, headers=headers).status_code == 403
    assert client.get("/algo/report/1", headers=headers).status_code == 403
    assert client.get("/algo/recommendations", params={"userId": user_id}).status_code == 401
    print("[rbac] demo -> admin recommendation/report = 403; no token = 401")

    admin = client.post("/api/auth/login", json={"username": "admin", "password": "admin123"}).json()["data"]
    admin_headers = {"Authorization": f"Bearer {admin['token']}"}
    admin_view = client.get("/algo/recommendations", params={"userId": user_id, "topK": 5}, headers=admin_headers)
    assert admin_view.status_code == 200 and len(admin_view.json()["data"]["items"]) == 5
    print("[rbac] admin -> demo recommendation OK")

    print("ALL PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())