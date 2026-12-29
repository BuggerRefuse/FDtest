"""读取容器内的期望 Flag（不写入日志、不在页面展示）。"""

from functools import lru_cache

from django.conf import settings


@lru_cache(maxsize=1)
def get_flag() -> str:
    """读取入口脚本写入的 Flag 文件；读取失败时返回空串。"""
    try:
        with open(settings.FLAG_FILE, "r", encoding="utf-8") as handle:
            return handle.read().rstrip("\r\n")
    except OSError:
        return ""
