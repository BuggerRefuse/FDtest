"""管理员应急恢复 PIN 的加载与校验。

恢复 PIN 是一个 4 位十进制数字（0000–9999），由调度器环境变量 ``RECOVERY_PIN`` 注入，
未注入时使用开发默认值。校验使用 ``hmac.compare_digest`` 做恒定时间比较。
"""

from __future__ import annotations

import hmac
import os
import re

DEFAULT_RECOVERY_PIN = "7325"
PIN_LENGTH = 4
_PIN_RE = re.compile(r"^[0-9]{4}$")


def _load_pin() -> str:
    raw = os.environ.get("RECOVERY_PIN", DEFAULT_RECOVERY_PIN)
    value = raw.strip()
    if not _PIN_RE.match(value):
        # 不打印值本身，只说明配置格式错误。
        raise RuntimeError("RECOVERY_PIN must be exactly 4 ASCII digits")
    return value


RECOVERY_PIN = _load_pin()


def normalize_candidate(pin: object) -> str | None:
    """把请求中的 pin 规范化为 4 位数字字符串；格式不合法返回 None。"""

    if not isinstance(pin, str):
        return None
    value = pin.strip()
    if not _PIN_RE.match(value):
        return None
    return value


def verify_recovery_pin(pin: object) -> bool:
    """恒定时间比较候选 PIN 与实例恢复 PIN。"""

    candidate = normalize_candidate(pin)
    if candidate is None:
        return False
    return hmac.compare_digest(
        candidate.encode("ascii"), RECOVERY_PIN.encode("ascii")
    )