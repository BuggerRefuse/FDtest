#!/bin/sh
# CNS-A 场景 11 非 root 入口：
#   1. 读取 FLAG 环境变量（优先）或镜像内开发默认 /app/flag.txt；
#   2. 写入仅应用用户可读的 /app/flag（0600）；
#   3. exec 启动 Node 应用。
# 全程不打印 Flag 值，不使用 set -x。
set -eu

if [ -n "${FLAG:-}" ]; then
  FLAG_VALUE="$FLAG"
else
  FLAG_VALUE="$(cat /app/flag.txt)"
fi

# 去掉可能的回车/换行，避免文件与 /verify 比较结果不一致。
FLAG_VALUE="$(printf '%s' "$FLAG_VALUE" | tr -d '\r\n')"

umask 077
printf '%s' "$FLAG_VALUE" > /app/flag
chmod 0600 /app/flag

# 交给应用进程用于 /verify；应用启动后会把 FLAG 从环境变量中移除，
# 真实 Flag 仅保留在进程内存与 /app/flag 文件中。
export FLAG="$FLAG_VALUE"
unset FLAG_VALUE

exec node /app/server.js
