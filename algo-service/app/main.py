from __future__ import annotations

import datetime as dt

from fastapi import FastAPI

app = FastAPI(title="FDtest Algo Service", version="0.1.0")

SCENES = [
    ("sqli-java-spring", "SQL注入（Spring Boot）", "easy", "通过联合查询读取隐藏 Flag"),
    ("xss-node-express", "XSS（Node.js）", "easy", "在搜索回显点构造反射型 XSS"),
    ("cmdi-go-gin", "命令注入（Go Gin）", "medium", "观察系统命令参数是否直接拼接"),
    ("ssrf-java-spring", "SSRF（Spring Boot）", "medium", "检查服务端 URL 抓取入口"),
    ("deserialize-python-django", "反序列化（Django）", "hard", "分析不可信数据的反序列化入口"),
]


def _now() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat()


def _recommendations(user_id: int, top_k: int) -> dict:
    items = []
    for index, (scene_id, name, difficulty, reason) in enumerate(SCENES[: max(1, min(top_k, len(SCENES)))]):
        items.append({
            "sceneId": scene_id,
            "sceneName": name,
            "difficulty": difficulty,
            "score": round(0.92 - index * 0.07, 2),
            "rank": index + 1,
            "reason": reason,
        })
    return {
        "userId": user_id,
        "model": "rule-mock",
        "generatedAt": _now(),
        "items": items,
    }


def _profile(user_id: int) -> dict:
    return {
        "userId": user_id,
        "username": None,
        "updatedAt": _now(),
        "dimensions": [
            {"name": "SQL注入", "score": 72, "solved": 1, "attempts": 3},
            {"name": "XSS", "score": 45, "solved": 0, "attempts": 2},
            {"name": "命令注入", "score": 38, "solved": 0, "attempts": 1},
        ],
        "difficultyPreference": "easy -> medium",
        "errorPatterns": ["引号闭合不正确", "未确认列数直接 UNION SELECT"],
        "helpTendency": "中度依赖提示，平均每个场景使用 1.5 次提示",
        "summary": "基础 SQL 注入已掌握，建议加强列数判断与 XSS 上下文闭合练习。",
    }


def _report(user_id: int) -> dict:
    profile = _profile(user_id)
    return {
        "userId": user_id,
        "generatedAt": _now(),
        "summary": profile["summary"],
        "progress": {"solved": 1, "attempts": 6, "hintCount": 2},
        "strengths": ["能够完成基础 SQL 注入并读取隐藏数据"],
        "weaknesses": profile["errorPatterns"],
        "timeAnalysis": "多数尝试集中在 10 分钟内，修改 payload 后复测及时",
        "hintAnalysis": profile["helpTendency"],
        "suggestions": ["先练习 XSS 输出上下文判断", "尝试命令注入场景并观察错误回显"],
        "markdown": "# 学习画像报告\n\n" + profile["summary"],
    }


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": "algo-service", "mode": "mock"}


@app.get("/recommendations")
def recommendations(userId: int, topK: int = 3) -> dict:
    return _recommendations(userId, topK)


@app.get("/recommendations/{user_id}")
def recommendations_by_path(user_id: int, topK: int = 3) -> dict:
    return _recommendations(user_id, topK)


@app.get("/recommend/{user_id}")
def recommend_compat(user_id: int, topK: int = 3) -> dict:
    return _recommendations(user_id, topK)


@app.post("/profile/build")
def build_profile(payload: dict | None = None) -> dict:
    payload = payload or {}
    return _profile(int(payload.get("userId") or 1))


@app.get("/profile/{user_id}")
def get_profile(user_id: int) -> dict:
    return _profile(user_id)


@app.get("/report/{user_id}")
def get_report(user_id: int) -> dict:
    return _report(user_id)