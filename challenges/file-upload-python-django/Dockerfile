# CNS-A 靶场场景 3：文件上传（Python / Django / Gunicorn）
#
# 单容器运行：Gunicorn 在 8000 端口提供 ReportDesk 报表工作台，
# 以非 root 用户 reportdesk（uid/gid 10001）运行。上传文件与 SQLite 数据位于 /app/data，
# Flag 由入口脚本写入 /app/flag（仅应用用户可读），不在任何静态目录中。

FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai

WORKDIR /app

COPY src/requirements.txt ./requirements.txt
RUN set -e; \
    for attempt in 1 2 3 4 5; do \
        if pip install --no-cache-dir -r requirements.txt; then \
            exit 0; \
        fi; \
        echo ">>> pip install attempt ${attempt} failed, retrying in 5s..."; \
        sleep 5; \
    done; \
    echo ">>> pip install failed after 5 attempts"; \
    exit 1

COPY src/ ./
COPY docker/entrypoint.sh /usr/local/bin/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN set -e; \
    groupadd --gid 10001 reportdesk; \
    useradd --uid 10001 --gid 10001 --home-dir /home/reportdesk --create-home --shell /usr/sbin/nologin reportdesk; \
    mkdir -p /app/data/files /app/data/tmp /app/staticfiles /home/reportdesk/.cache; \
    python manage.py collectstatic --noinput; \
    chmod -R a+rX /app/staticfiles; \
    touch /app/flag; \
    chmod 755 /usr/local/bin/entrypoint.sh; \
    chown -R reportdesk:reportdesk /app/data /home/reportdesk; \
    chown reportdesk:reportdesk /app/flag /app/flag.txt; \
    chmod 600 /app/flag; \
    chmod 400 /app/flag.txt

# 非 root 运行：uid/gid 10001（reportdesk）
USER 10001:10001

EXPOSE 8000

ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
