#!/usr/bin/env python
"""ReportDesk Django 管理入口。"""

import os
import sys


def main() -> None:
    os.environ.setdefault("DJANGO_SETTINGS_MODULE", "reportdesk.settings")
    try:
        from django.core.management import execute_from_command_line
    except ImportError as exc:  # pragma: no cover - 仅用于本地提示
        raise ImportError("未找到 Django，请先安装 requirements.txt 中的依赖。") from exc
    execute_from_command_line(sys.argv)


if __name__ == "__main__":
    main()
