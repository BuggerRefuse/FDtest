#!/bin/sh
# CNS-A 靶场场景 15（exceptional-go-gin）容器入口
#
# 容器以非 root 用户 uid/gid 10001 启动：读取环境变量 FLAG（未注入时回退到镜像内
# /app/flag.txt 仅供开发），把当前实例的 flag 写入预置且由 uid 10001 拥有的 /flag（0600），
# 删除开发回退文件并清除环境变量，然后 exec 启动 Gin 应用。
# 脚本不使用 set -x，也不打印 flag 值。
set -eu

log() { printf '[entrypoint] %s\n' "$*"; }

FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ] && [ -f /app/flag.txt ]; then
    log "FLAG env is empty, falling back to bundled dev flag (/app/flag.txt)."
    FLAG_VALUE="$(cat /app/flag.txt 2>/dev/null || true)"
fi

# 去掉可能由 Windows/调度器注入的回车符与换行。
FLAG_VALUE="$(printf '%s' "${FLAG_VALUE}" | tr -d '\r\n')"
if [ -z "${FLAG_VALUE}" ]; then
    log "ERROR: FLAG is empty and no bundled dev flag is available."
    exit 1
fi

umask 077
printf '%s' "${FLAG_VALUE}" > /flag
chmod 600 /flag
if [ ! -s /flag ]; then
    log "ERROR: failed to persist instance flag."
    exit 1
fi
rm -f /app/flag.txt

# 应用只从 /flag 读取，进程环境中不再保留 FLAG；开发默认值仍与 compose 的 FLAG 默认值一致。
unset FLAG FLAG_VALUE

log "instance flag stored in /flag (value hidden, mode 600)."
log "starting FlowDesk task center on 0.0.0.0:8080 ..."
exec /app/flowdesk