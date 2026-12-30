#!/bin/bash
# CNS-A 靶场场景 9（path-traversal-node-express）容器入口
#
# 单容器内同时运行：
#   - Nginx 反向代理（0.0.0.0:3000，对外唯一应用端口）
#   - Express + EJS 应用（127.0.0.1:3001，仅容器内可达）
#
# FLAG 由调度器通过环境变量注入（未注入时回退镜像内 /app/flag.txt，仅开发用）。
# 入口把当前值写入 /app/flag（0600，属主 uid 1000），不打印 flag 值。
set -euo pipefail

log() { echo "[entrypoint] $*"; }

FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ]; then
    log "FLAG env is empty; falling back to bundled dev flag (/app/flag.txt)."
    FLAG_VALUE="$(cat /app/flag.txt 2>/dev/null || true)"
fi
FLAG_VALUE="${FLAG_VALUE%$'\r'}"
FLAG_VALUE="${FLAG_VALUE%$'\n'}"
if [ -z "${FLAG_VALUE}" ]; then
    log "ERROR: FLAG is empty and no dev flag is available."
    exit 1
fi
export FLAG="${FLAG_VALUE}"

# 仅写入运行用户可读的 /app/flag；该文件在镜像构建时已预置为 node:node 0600。
( umask 077; printf '%s' "${FLAG_VALUE}" > /app/flag )
chmod 600 /app/flag
log "runtime flag file ready at /app/flag (owner uid $(id -u), mode 0600); value not logged."

export PORT="${PORT:-3001}"
export NODE_ENV="${NODE_ENV:-production}"
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=96}"

mkdir -p /home/node/nginx/logs \
         /home/node/nginx/tmp/client_body \
         /home/node/nginx/tmp/proxy \
         /home/node/nginx/tmp/fastcgi \
         /home/node/nginx/tmp/uwsgi \
         /home/node/nginx/tmp/scgi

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

log "starting DocHub Express app on 127.0.0.1:${PORT} (flag injected)..."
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
