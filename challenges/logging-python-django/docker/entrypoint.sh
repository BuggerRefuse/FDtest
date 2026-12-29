#!/bin/sh
# AegisDesk 运维支持台容器入口：写入 Flag、清理回退文件与原始环境变量、启动 Gunicorn。
set -eu

log() { printf '[entrypoint] %s\n' "$*"; }

# 1) 读取调度器注入的 FLAG；为空时回退到已有 /app/flag（容器重启）或镜像内开发回退文件。
FLAG_VALUE="${FLAG:-}"
if [ -z "$FLAG_VALUE" ] && [ -s /app/flag ]; then
    FLAG_VALUE="$(cat /app/flag)"
fi
if [ -z "$FLAG_VALUE" ] && [ -f /app/private/flag.txt ]; then
    FLAG_VALUE="$(cat /app/private/flag.txt)"
fi
FLAG_VALUE="$(printf '%s' "$FLAG_VALUE" | tr -d '\r\n')"
if [ -z "$FLAG_VALUE" ]; then
    log "ERROR: FLAG is empty and no development flag is available."
    exit 1
fi

# 2) 只写入文件，不打印内容。以应用用户（10001）对自有文件重写；
#    先恢复写权限再写入，最后收紧为 0400。不修改 /app 代码目录。
umask 077
chmod 600 /app/flag
printf '%s' "$FLAG_VALUE" > /app/flag
chmod 400 /app/flag

# 3) 清除原始环境变量与开发回退文件，运行中的 Gunicorn 进程不再持有 FLAG。
unset FLAG FLAG_VALUE
rm -f /app/private/flag.txt

log "starting AegisDesk on 0.0.0.0:8000 with gunicorn..."
exec gunicorn aegisdesk.wsgi:application \
    --bind 0.0.0.0:8000 \
    --workers "${GUNICORN_WORKERS:-1}" \
    --threads "${GUNICORN_THREADS:-4}" \
    --timeout 30 \
    --graceful-timeout 10 \
    --access-logfile - \
    --error-logfile -