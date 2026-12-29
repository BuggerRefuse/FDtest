# CNS-A 靶场场景 10：XXE（Python / Django / lxml / Gunicorn）
#
# 单容器运行：Gunicorn 在 8000 端口提供“票流 · 电子发票导入”应用，
# 以非 root 用户 invoiceflow（uid/gid 10001）运行。
# 运行时 Flag 由入口脚本写入 /app/flag（0400，仅应用用户可读），入口脚本同时清除
# 原始 FLAG 环境变量与开发回退文件；Flag 不在 staticfiles 或任何 Web 可服务路径下。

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
COPY flag.txt /app/private/flag.txt

RUN set -e; \
    groupadd --gid 10001 invoiceflow; \
    useradd --uid 10001 --gid 10001 --home-dir /home/invoiceflow --create-home --shell /usr/sbin/nologin invoiceflow; \
    mkdir -p /app/staticfiles /app/private /home/invoiceflow/.cache; \
    python manage.py collectstatic --noinput; \
    chmod -R a+rX /app/staticfiles; \
    touch /app/flag; \
    chmod 755 /usr/local/bin/entrypoint.sh; \
    chown -R invoiceflow:invoiceflow /app/private /home/invoiceflow; \
    chown invoiceflow:invoiceflow /app/flag /app/private/flag.txt; \
    chmod 700 /app/private; \
    chmod 600 /app/flag; \
    chmod 400 /app/private/flag.txt

# 非 root 运行：uid/gid 10001（invoiceflow）
USER 10001:10001

EXPOSE 8000

ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
