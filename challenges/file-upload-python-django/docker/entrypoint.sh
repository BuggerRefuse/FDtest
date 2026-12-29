#!/bin/sh
# ReportDesk 报表工作台容器入口：写入 Flag、初始化数据库、启动 Gunicorn。
set -eu

log() { printf '[entrypoint] %s\n' "$*"; }

FLAG_VALUE="${FLAG:-}"
if [ -z "$FLAG_VALUE" ] && [ -f /app/flag.txt ]; then
    FLAG_VALUE="$(cat /app/flag.txt)"
fi
FLAG_VALUE="$(printf '%s' "$FLAG_VALUE" | tr -d '\r\n')"
if [ -z "$FLAG_VALUE" ]; then
    log "ERROR: FLAG is empty and no development flag is available."
    exit 1
fi

# 只写入文件，不打印内容；随后从进程环境中移除，避免子进程直接继承。
# /app/flag 由镜像预创建并归 reportdesk 所有（代码目录仍为 root 只读）。
umask 077
chmod 600 /app/flag
printf '%s' "$FLAG_VALUE" > /app/flag
chmod 400 /app/flag
unset FLAG FLAG_VALUE

mkdir -p /app/data/files /app/data/tmp
log "initializing database..."
python manage.py migrate --noinput >/dev/null

log "starting ReportDesk on 0.0.0.0:8000 with gunicorn..."
exec gunicorn reportdesk.wsgi:application \
    --bind 0.0.0.0:8000 \
    --workers "${GUNICORN_WORKERS:-2}" \
    --threads "${GUNICORN_THREADS:-2}" \
    --timeout 30 \
    --graceful-timeout 10 \
    --access-logfile - \
    --error-logfile -
