# CNS-A 靶场场景 6：不安全反序列化（Python 3.12 / Django 5.2 LTS / Gunicorn）
#
# 单容器、无数据库、无静态目录：Django 页面内联 CSS/JS，flag 只存在于 /app/flag。
# 容器以非 root 用户 10001:10001 运行；compose 另外设置 512m 内存、1 CPU、256 个 pid 上限。
FROM python:3.12-slim-bookworm

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONFAULTHANDLER=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PIP_NO_CACHE_DIR=1 \
    LANG=C.UTF-8 \
    HOME=/home/range

# 非 root 运行用户（与 compose 的 user: "10001:10001" 对应）
RUN groupadd --gid 10001 range \
    && useradd --uid 10001 --gid 10001 --create-home --home-dir /home/range --shell /usr/sbin/nologin range \
    && mkdir -p /app

WORKDIR /app

# 依赖全部锁定版本（Django / Gunicorn 及其运行时依赖）
COPY src/requirements.txt /app/requirements.txt
RUN pip install --no-cache-dir --timeout 60 --retries 5 -r /app/requirements.txt

# 应用源码、入口脚本与仅用于开发回退的 flag.txt
COPY src/ /app/
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/entrypoint.sh \
    && chmod 644 /app/flag.txt \
    && chown -R 10001:10001 /app \
    && rm -rf /app/__pycache__ /app/workbench/__pycache__

# 非 root 运行（uid/gid 10001）
USER 10001:10001

EXPOSE 8000

ENTRYPOINT ["/app/entrypoint.sh"]
