#!/bin/sh
set -eu

# CNS-A 场景 8：启动时把调度器注入的 FLAG 写入仅应用用户可读的受保护文件，再启动 Java。
# 设计要点：
#   1. FLAG 只存在于 entrypoint 进程与受保护文件中，启动 Java 前 unset，Java 进程环境不再包含 FLAG；
#   2. 受保护文件权限 0600、目录 0700，Java 在启动时读入内存后立即删除它；
#   3. 不把 Flag 打印到日志，不写入镜像可读目录或静态资源；
#   4. 开发环境未注入 FLAG 时回退镜像内 /app/flag.txt（与 compose 默认值一致），生产必须显式注入。

APP_DIR="/app"
FLAG_FILE="${FLAG_FILE:-/home/range/.cns/flag}"

if [ -z "${FLAG:-}" ] && [ -f "$APP_DIR/flag.txt" ]; then
    FLAG="$(cat "$APP_DIR/flag.txt")"
fi
if [ -z "${FLAG:-}" ]; then
    echo "[entrypoint] FLAG 未注入且 flag.txt 不存在，拒绝启动" >&2
    exit 1
fi

umask 077
mkdir -p "$(dirname "$FLAG_FILE")"
printf '%s' "$FLAG" > "$FLAG_FILE"
chmod 700 "$(dirname "$FLAG_FILE")"
chmod 600 "$FLAG_FILE"
echo "[entrypoint] 实例 Flag 已写入受保护文件 ${FLAG_FILE}（值不输出）"

# 关键：Java 进程环境不保留 FLAG（容器配置中的环境变量由调度器注入，此处从 PID 1 环境中移除）
unset FLAG

echo "[entrypoint] 启动反馈中心：应用 0.0.0.0:8080，内部预览 127.0.0.1:18081"
# shellcheck disable=SC2086
exec java ${JAVA_OPTS:-} -Drange.flag-file="$FLAG_FILE" -jar "$APP_DIR/app.jar"
