"""场景知识：给大模型提供当前靶场的上下文（漏洞类型、难度、预期解法、常见错误）。

来源优先级：
1. agent-service/knowledge/<sceneId>.md（本服务自己维护，写清楚预期解法，Prompt 质量靠它）
2. FDtest/challenges/<sceneId>/meta.json（组员1的场景元数据）
"""
from __future__ import annotations

import json
import os
from pathlib import Path

_SERVICE_ROOT = Path(__file__).resolve().parent.parent


def _resolve_challenge_dir() -> Path:
    """兼容两种目录布局：
    - 合并进仓库后：<repo>/agent-service/ 与 <repo>/challenges/ 同级
    - 独立目录时：agent-service/ 与 FDtest/ 同级
    可用环境变量 CHALLENGES_DIR 覆盖。"""
    env = os.getenv("CHALLENGES_DIR")
    if env:
        return Path(env)
    candidates = [
        _SERVICE_ROOT.parent / "challenges",
        _SERVICE_ROOT.parent / "FDtest" / "challenges",
    ]
    for path in candidates:
        if path.is_dir():
            return path
    return candidates[0]


KNOWLEDGE_DIR = _SERVICE_ROOT / "knowledge"
CHALLENGE_DIR = _resolve_challenge_dir()


def load_scene_knowledge(scene_id: str) -> dict:
    info: dict = {"sceneId": scene_id, "meta": None, "knowledge": ""}

    meta_file = CHALLENGE_DIR / scene_id / "meta.json"
    if meta_file.is_file():
        try:
            info["meta"] = json.loads(meta_file.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            pass

    md_file = KNOWLEDGE_DIR / f"{scene_id}.md"
    if md_file.is_file():
        info["knowledge"] = md_file.read_text(encoding="utf-8")
    return info


def format_scene_context(scene_id: str) -> str:
    data = load_scene_knowledge(scene_id)
    meta = data.get("meta") or {}
    lines = [
        f"场景ID：{scene_id}",
        f"场景名称：{meta.get('name', scene_id)}",
        f"漏洞分类：{meta.get('category', '未知')}（OWASP {meta.get('owasp', '未知')}）",
        f"技术栈：{json.dumps(meta.get('techStack', {}), ensure_ascii=False)}",
        f"难度：{meta.get('difficulty', '未知')}",
        f"平台默认提示：{meta.get('hint', '无')}",
    ]
    if data.get("knowledge"):
        lines.append("\n【内部教学知识（仅给AI参考，禁止原样整段输出给用户）】\n" + data["knowledge"])
    return "\n".join(lines)