"""身份上下文：网关校验 JWT 后会注入 X-User-Id / X-Username / X-User-Role。

前端绝对不能自己传 user_id 进来，一律以网关注入的请求头为准。
"""
from dataclasses import dataclass
from fastapi import Header


@dataclass
class Actor:
    user_id: int
    username: str = ""
    role: str = "USER"
    authorization: str = ""


def get_actor(
    x_user_id: str | None = Header(default=None, alias="X-User-Id"),
    x_username: str | None = Header(default=None, alias="X-Username"),
    x_user_role: str | None = Header(default=None, alias="X-User-Role"),
    authorization: str | None = Header(default=None),
) -> Actor:
    if not x_user_id:
        # 本地直连调试时允许 ?uid= 或默认 1；经过网关时一定会有 X-User-Id
        raise ValueError("missing X-User-Id header (request must pass through gateway)")
    return Actor(
        user_id=int(x_user_id),
        username=x_username or "",
        role=x_user_role or "USER",
        authorization=authorization or "",
    )