#!/bin/sh
# CNS-A 靶场场景 6（deserialize-python-django）容器入口
#
# 1. 从 FLAG 环境变量读取本次实例的 flag；未注入时回退到镜像内 /app/flag.txt
#    或上一次已写入的 /app/flag（仅开发/重启场景）。
# 2. 写入 /app/flag（权限 400，属主为运行用户 10001），随后删除开发回退文件。
#    应用进程通过读取该文件完成 /verify 校验；恶意 pickle 也只能通过代码执行
#    读取它，页面、接口和静态目录都不会直接提供该文件。
# 3. 清除进程环境里的 FLAG，再以单 worker 启动 Gunicorn。
#
# 日志中绝不打印 flag 的值。
set -eu

FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ]; then
    if [ -s /app/flag ]; then
        FLAG_VALUE="$(cat /app/flag 2>/dev/null || true)"
    elif [ -s /app/flag.txt ]; then
        FLAG_VALUE="$(cat /app/flag.txt 2>/dev/null || true)"
    fi
fi
FLAG_VALUE="$(printf '%s' "${FLAG_VALUE}" | tr -d '\r\n')"
if [ -z "${FLAG_VALUE}" ]; then
    echo "[entrypoint] ERROR: FLAG is empty and no development flag is available." >&2
    exit 1
fi

umask 077
# Write a fresh inode and atomically replace the file. Overwriting the existing
# read-only (400) flag directly would fail on `docker compose restart` because the
# owner has no write bit; rename only needs write permission on the /app directory.
FLAG_TMP="/app/.flag.$$"
rm -f "${FLAG_TMP}"
printf '%s\n' "${FLAG_VALUE}" > "${FLAG_TMP}"
chmod 400 "${FLAG_TMP}"
mv -f "${FLAG_TMP}" /app/flag
rm -f /app/flag.txt
unset FLAG FLAG_VALUE

echo "[entrypoint] runtime configuration initialized; starting Gunicorn on 0.0.0.0:8000..."

cd /app
exec gunicorn workbench.wsgi:application \
    --bind 0.0.0.0:8000 \
    --workers 1 \
    --timeout 30 \
    --graceful-timeout 20 \
    --access-logfile - \
    --error-logfile - \
    --capture-output
