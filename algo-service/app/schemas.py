"""用户画像的结构化 JSON 契约（Pydantic 模型）。

LLM 输出和规则降级输出都必须满足这里的约束，入库前统一校验，
这样接口返回给前端的 JSON 结构始终稳定。
"""
from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field, field_validator

# 能力雷达的 6 个固定维度：把 OWASP Top 10:2025 的 15 个场景归并为 6 类能力
RADAR_DIMENSIONS: list[str] = [
    "注入利用",       # SQL 注入、XSS、命令注入
    "访问控制",       # SSRF、IDOR、CSRF、路径遍历
    "配置与供应链",   # XXE、旧版 vm2 供应链失效
    "认证与加密",     # JWT 验签绕过、弱随机重置令牌
    "数据完整性",     # 不安全文件上传、不安全反序列化
    "日志与异常处理", # 日志告警失效、异常条件处理不当
]


class RadarItem(BaseModel):
    dimension: str
    score: int = Field(ge=0, le=100, description="0-100 的能力得分")
    evidence: str = Field(default="", max_length=240, description="得分依据（来自统计数据）")


class DifficultyPreference(BaseModel):
    preferred: Literal["easy", "medium", "hard", "unknown"] = "unknown"
    distribution: dict[str, int] = Field(default_factory=dict, description="各难度已练习场景数")
    rationale: str = Field(default="", max_length=300)


class ErrorPattern(BaseModel):
    pattern: str = Field(max_length=120)
    severity: Literal["high", "medium", "low"]
    evidence: str = Field(default="", max_length=240)


class HelpTendency(BaseModel):
    level: Literal["independent", "moderate", "dependent", "unknown"] = "unknown"
    hintCount: int = 0
    hintRate: float = 0.0
    chatCount: int = 0
    completeCount: int = 0
    rationale: str = Field(default="", max_length=300)


class ProfilePayload(BaseModel):
    """大模型需要输出的字段（也是规则降级输出的字段）。"""

    summary: str = Field(max_length=600)
    abilityRadar: list[RadarItem]
    difficultyPreference: DifficultyPreference
    errorPatterns: list[ErrorPattern] = Field(default_factory=list, max_length=6)
    helpTendency: HelpTendency
    strengths: list[str] = Field(default_factory=list, max_length=6)
    weaknesses: list[str] = Field(default_factory=list, max_length=6)

    @field_validator("abilityRadar")
    @classmethod
    def _exactly_six_dimensions(cls, value: list[RadarItem]) -> list[RadarItem]:
        dims = [item.dimension for item in value]
        if len(dims) != len(RADAR_DIMENSIONS) or set(dims) != set(RADAR_DIMENSIONS):
            raise ValueError(f"abilityRadar 必须且只能包含 6 个固定维度: {RADAR_DIMENSIONS}")
        # 统一按固定顺序返回，方便前端雷达图直接取值
        order = {name: idx for idx, name in enumerate(RADAR_DIMENSIONS)}
        return sorted(value, key=lambda item: order[item.dimension])