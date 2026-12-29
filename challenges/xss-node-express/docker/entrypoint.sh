#!/bin/bash
# CNS-A 靶场场景 2（xss-node-express）容器入口
#
# 单容器内同时运行：
#   - Nginx 反向代理（0.0.0.0:3000，对外唯一的应用端口）
#   - Express + EJS 应用（127.0.0.1:3001，仅容器内可达）
#   - 管理员审核机器人（由 Express 进程按需启动真实无头 Chromium，访问后立即关闭）
#
# FLAG 由调度器通过环境变量注入；管理员密码每次启动随机生成，仅传入 Node 进程，不打印到日志。
set -euo pipefail

log() { echo "[entrypoint] $*"; }

FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ]; then
    log "FLAG env is empty, falling back to bundled dev flag (/app/flag.txt)."
    FLAG_VALUE="$(cat /app/flag.txt 2>/dev/null || true)"
fi
FLAG_VALUE="${FLAG_VALUE%$'\r'}"
if [ -z "${FLAG_VALUE}" ]; then
    log "ERROR: FLAG is empty and no dev flag available."
    exit 1
fi
export FLAG="${FLAG_VALUE}"

if [ -z "${ADMIN_PASSWORD:-}" ]; then
    ADMIN_PASSWORD="$(node -e "process.stdout.write(require('crypto').randomBytes(18).toString('base64url'))")"
fi
export ADMIN_PASSWORD

export PORT="${PORT:-3001}"
export NODE_ENV="${NODE_ENV:-production}"
export BOT_ENABLED="${BOT_ENABLED:-true}"
export BOT_BASE_URL="${BOT_BASE_URL:-http://127.0.0.1:3000}"
export CHROMIUM_PATH="${CHROMIUM_PATH:-/usr/bin/chromium}"
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=96}"

mkdir -p /home/node/nginx/logs \
         /home/node/nginx/tmp/client_body \
         /home/node/nginx/tmp/proxy \
         /home/node/nginx/tmp/fastcgi \
         /home/node/nginx/tmp/uwsgi \
         /home/node/nginx/tmp/scgi \
         /home/node/.cache \
         /home/node/.config

APP_PID=""
NGINX_PID=""

cleanup() {
    if [ -n "${APP_PID}" ] && kill -0 "${APP_PID}" 2>/dev/null; then
        kill -TERM "${APP_PID}" 2>/dev/null || true
    fi
    if [ -n "${NGINX_PID}" ] && kill -0 "${NGINX_PID}" 2>/dev/null; then
        kill -TERM "${NGINX_PID}" 2>/dev/null || true
    fi
    [ -n "${APP_PID}" ] && wait "${APP_PID}" 2>/dev/null || true
    [ -n "${NGINX_PID}" ] && wait "${NGINX_PID}" 2>/dev/null || true
}

trap 'log "received stop signal, shutting down..."; cleanup; exit 0' TERM INT

log "starting Express app on 127.0.0.1:${PORT} (flag injected, admin bot ${BOT_ENABLED})..."
node /app/app.js &
APP_PID=$!

log "starting Nginx reverse proxy on 0.0.0.0:3000 ..."
/usr/sbin/nginx -c /app/nginx/nginx.conf -g 'daemon off;' &
NGINX_PID=$!

set +e
wait -n "${APP_PID}" "${NGINX_PID}"
STATUS=$?
set -e
log "a child process exited (status ${STATUS}); shutting down the other one..."
cleanup
exit "${STATUS}"
