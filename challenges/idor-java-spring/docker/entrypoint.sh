#!/bin/sh
set -eu

# CNS-A 场景 7：启动时把调度器注入的 FLAG 写入仅应用用户可读的文件，再启动 Java。
# 设计要点：
#   1. Java 进程环境中不保留 FLAG；应用只从权限 0600 的 /app/flag 读取；
#   2. Flag 不打印到日志，不写入静态目录；
#   3. 开发环境未注入 FLAG 时回退镜像内 /app/flag.txt（与 compose 默认值一致），
#      写入 /app/flag 后立刻删除回退文件；生产必须显式注入唯一 FLAG。

APP_DIR="/app"
FLAG_FILE="${APP_FLAG_FILE:-$APP_DIR/flag}"
FALLBACK_FILE="$APP_DIR/flag.txt"

if [ -z "${FLAG:-}" ] && [ -f "$FALLBACK_FILE" ]; then
    FLAG="$(cat "$FALLBACK_FILE")"
fi
if [ -z "${FLAG:-}" ]; then
    echo "[entrypoint] FLAG is not provided and fallback file is missing; refusing to start" >&2
    exit 1
fi

# 由非 root 的应用用户（uid 10001）写入，权限收紧为仅属主可读写。
umask 077
printf '%s' "$FLAG" > "$FLAG_FILE"
chmod 600 "$FLAG_FILE"

# 防御性校验：只检查文件存在且非空，不打印值。
if [ ! -s "$FLAG_FILE" ]; then
    echo "[entrypoint] failed to persist instance flag; aborting" >&2
    exit 1
fi
rm -f "$FALLBACK_FILE"

# 关键：Java 进程（PID 1）环境中不再保留 FLAG 变量。
unset FLAG

echo "[entrypoint] instance flag stored in ${FLAG_FILE} (value hidden, mode 600)"
echo "[entrypoint] starting cloud order center on 0.0.0.0:8080"
# shellcheck disable=SC2086
exec java ${JAVA_OPTS:-} -jar "$APP_DIR/app.jar"
