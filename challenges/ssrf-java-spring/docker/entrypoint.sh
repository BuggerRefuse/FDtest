#!/bin/sh
set -eu

# CNS-A 场景 4：启动时把调度器注入的 FLAG 写入内网 Redis，再启动 Java。
# 设计要点：
#   1. FLAG 只存在于 entrypoint 进程与 Redis 中，启动 Java 前 unset，Java 进程环境不再包含 FLAG；
#   2. 写入 Flag 不打印到日志，不写入镜像可读文件；
#   3. 开发环境未注入 FLAG 时回退镜像内 /app/flag.txt（与 compose 默认值一致），生产必须显式注入。

REDIS_HOST="${REDIS_HOST:-redis}"
REDIS_PORT="${REDIS_PORT:-6379}"
FLAG_KEY="range:flag"
APP_DIR="/app"

if [ -z "${FLAG:-}" ] && [ -f "$APP_DIR/flag.txt" ]; then
    FLAG="$(cat "$APP_DIR/flag.txt")"
fi
if [ -z "${FLAG:-}" ]; then
    echo "[entrypoint] FLAG is not provided and flag.txt is missing; refusing to start" >&2
    exit 1
fi

attempt=0
until [ "$(redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" --raw PING 2>/dev/null || true)" = "PONG" ]; do
    attempt=$((attempt + 1))
    if [ "$attempt" -ge 60 ]; then
        echo "[entrypoint] redis at ${REDIS_HOST}:${REDIS_PORT} is not reachable; aborting" >&2
        exit 1
    fi
    sleep 1
done

echo "[entrypoint] bootstrapping instance flag into redis key ${FLAG_KEY} (value hidden)"
if ! printf '%s' "$FLAG" | redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" -x SET "$FLAG_KEY" >/dev/null 2>&1; then
    echo "[entrypoint] failed to store flag in redis; aborting" >&2
    exit 1
fi
if [ "$(redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" --raw GET "$FLAG_KEY" 2>/dev/null || true)" != "$FLAG" ]; then
    echo "[entrypoint] flag verification in redis failed; aborting" >&2
    exit 1
fi

# 关键：Java 进程环境不保留 FLAG（容器配置中的环境变量由调度器注入，此处从 PID 1 环境中移除）
unset FLAG

echo "[entrypoint] starting preview application on 0.0.0.0:8080"
# shellcheck disable=SC2086
exec java ${JAVA_OPTS:-} -jar "$APP_DIR/app.jar"
