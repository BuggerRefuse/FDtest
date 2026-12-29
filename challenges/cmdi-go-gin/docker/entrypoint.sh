#!/bin/sh
# CNS-A 靶场场景 5（cmdi-go-gin）容器入口
#
# 容器以非 root 用户 uid/gid 10001 启动：读取环境变量 FLAG（未注入时回退到镜像内
# /app/flag.txt 仅供开发），把当前实例的 flag 写入预置且由 uid 10001 拥有的 /flag，
# 然后 exec 启动 Gin 应用。脚本不使用 set -x，也不打印 flag 值。
set -eu

log() { printf '[entrypoint] %s\n' "$*"; }

FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ]; then
    log "FLAG env is empty, falling back to bundled dev flag (/app/flag.txt)."
    FLAG_VALUE="$(cat /app/flag.txt 2>/dev/null || true)"
fi

# 去掉可能由 Windows/调度器注入的回车符。
FLAG_VALUE="$(printf '%s' "${FLAG_VALUE}" | tr -d '\015')"
if [ -z "${FLAG_VALUE}" ]; then
    log "ERROR: FLAG is empty and no bundled dev flag is available."
    exit 1
fi

umask 077
printf '%s\n' "${FLAG_VALUE}" > /flag
export FLAG="${FLAG_VALUE}"

log "instance flag loaded into /flag (value hidden)."
log "starting NetOps connectivity diagnostics on 0.0.0.0:8080 ..."
exec /app/netops
