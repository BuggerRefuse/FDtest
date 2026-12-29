#!/bin/bash
# CNS-A 靶场场景 1（sqli-java-spring）容器入口
#
# 单容器内自举顺序：
#   1. 首次启动时初始化内置 MySQL 8 数据目录（非 root 用户 range，uid 10001）
#   2. 启动 mysqld（仅监听容器内 127.0.0.1:3306，不对外暴露）
#   3. 建库建表、写入种子数据
#   4. 从环境变量 FLAG 读取 flag 并写入 secret_flags 表（生产由调度器为每个实例注入唯一值）
#   5. 启动 Spring Boot 应用（内嵌 Tomcat 监听 8080）
set -euo pipefail

MYSQL_HOME_DIR="/home/range/mysql"
DATADIR="${MYSQL_HOME_DIR}/data"
SOCKET="${MYSQL_HOME_DIR}/mysql.sock"
MYSQL_DIST="/opt/mysql"
MYSQL_LIB_DIR="${MYSQL_DIST}/lib"
CNF="/app/conf/my.cnf"
APP_JAR="/app/app.jar"

log() { echo "[entrypoint] $*"; }

# 仅 MySQL 相关进程加载 /opt/mysql/lib 下的运行库；JVM 不继承该变量
mysqld_run() {
    LD_LIBRARY_PATH="${MYSQL_LIB_DIR}" "${MYSQL_DIST}/sbin/mysqld" "$@"
}

mysql_cli() {
    LD_LIBRARY_PATH="${MYSQL_LIB_DIR}" "${MYSQL_DIST}/bin/mysql" \
        --no-defaults --protocol=socket --socket="${SOCKET}" -uroot \
        --default-character-set=utf8mb4 "$@"
}

mysqladmin_run() {
    LD_LIBRARY_PATH="${MYSQL_LIB_DIR}" "${MYSQL_DIST}/bin/mysqladmin" \
        --no-defaults --protocol=socket --socket="${SOCKET}" -uroot "$@"
}

# 防止残留的旧 socket 干扰（容器重启且数据卷保留时）
rm -f "${SOCKET}" "${SOCKET}.lock" "${MYSQL_HOME_DIR}/mysqld.pid"
mkdir -p "${MYSQL_HOME_DIR}"

if [ ! -d "${DATADIR}/mysql" ]; then
    log "initializing MySQL data directory (first boot)..."
    if ! mysqld_run --defaults-file="${CNF}" --initialize-insecure; then
        log "ERROR: MySQL initialization failed. Last lines of error log:"
        tail -n 40 "${MYSQL_HOME_DIR}/error.log" 2>/dev/null || true
        exit 1
    fi
    log "MySQL data directory initialized."
fi

log "starting embedded MySQL on 127.0.0.1:3306 ..."
mysqld_run --defaults-file="${CNF}" &
MYSQLD_PID=$!

READY=0
for _ in $(seq 1 90); do
    if mysqladmin_run ping --silent >/dev/null 2>&1; then
        READY=1
        break
    fi
    if ! kill -0 "${MYSQLD_PID}" 2>/dev/null; then
        log "ERROR: mysqld exited before becoming ready. Last lines of error log:"
        tail -n 60 "${MYSQL_HOME_DIR}/error.log" 2>/dev/null || true
        exit 1
    fi
    sleep 1
done

if [ "${READY}" != "1" ]; then
    log "ERROR: MySQL did not become ready within 90 seconds. Last lines of error log:"
    tail -n 60 "${MYSQL_HOME_DIR}/error.log" 2>/dev/null || true
    exit 1
fi
log "MySQL is ready."

# 建库、建用户、建表、写入种子数据（均可重复执行）
mysql_cli < /app/init/01-schema.sql
mysql_cli < /app/init/02-seed.sql

# 读取并校验 FLAG
FLAG_VALUE="${FLAG:-}"
if [ -z "${FLAG_VALUE}" ]; then
    log "FLAG env is empty, falling back to bundled dev flag (/app/flag.txt)."
    FLAG_VALUE="$(cat /app/flag.txt)"
fi
# 去掉可能的回车符
FLAG_VALUE="${FLAG_VALUE%$'\r'}"
if [ -z "${FLAG_VALUE}" ]; then
    log "ERROR: FLAG is empty and no dev flag available."
    exit 1
fi

# SQL 字符串转义（先转义反斜杠，再转义单引号），防止注入值破坏自举 SQL
ESCAPED_FLAG="$(printf '%s' "${FLAG_VALUE}" | sed -e 's/\\/\\\\/g' -e "s/'/''/g")"

log "bootstrapping instance flag into MySQL table secret_flags (value hidden)..."
{
    printf 'USE range_app;\n'
    printf "INSERT INTO secret_flags (id, flag) VALUES (1, '%s') ON DUPLICATE KEY UPDATE flag = '%s';\n" \
        "${ESCAPED_FLAG}" "${ESCAPED_FLAG}"
} | mysql_cli

FLAG_ROWS="$(mysql_cli -N -B -e "SELECT COUNT(*) FROM range_app.secret_flags WHERE id = 1 AND flag <> '';")"
if [ "${FLAG_ROWS}" != "1" ]; then
    log "ERROR: flag bootstrap verification failed."
    exit 1
fi
log "flag bootstrap complete."

shutdown_all() {
    if [ -n "${APP_PID:-}" ] && kill -0 "${APP_PID}" 2>/dev/null; then
        kill -TERM "${APP_PID}" 2>/dev/null || true
        wait "${APP_PID}" 2>/dev/null || true
    fi
    mysqladmin_run shutdown >/dev/null 2>&1 \
        || kill -TERM "${MYSQLD_PID}" 2>/dev/null || true
}

trap 'log "received stop signal, shutting down..."; shutdown_all; exit 0' TERM INT

log "starting Spring Boot application on 0.0.0.0:8080 ..."
# shellcheck disable=SC2086
java ${JAVA_OPTS:-} -jar "${APP_JAR}" &
APP_PID=$!

set +e
wait "${APP_PID}"
APP_STATUS=$?
log "Spring Boot exited with status ${APP_STATUS}; stopping embedded MySQL..."
shutdown_all
exit "${APP_STATUS}"
