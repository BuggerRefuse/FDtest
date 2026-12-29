# CNS-A 靶场场景 2：存储型 XSS（Node.js / Express / EJS / Nginx + 管理员审核机器人）
#
# 单容器运行：Nginx（对外 3000）→ Express/EJS（127.0.0.1:3001）；审核机器人按需启动系统 Chromium，
# 浏览留言后立即关闭，降低常驻内存。容器以非 root 用户 node（uid/gid 1000）运行。

FROM node:20-bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    NODE_ENV=production \
    PORT=3001 \
    CHROMIUM_PATH=/usr/bin/chromium \
    BOT_ENABLED=true \
    BOT_BASE_URL=http://127.0.0.1:3000 \
    NODE_OPTIONS=--max-old-space-size=96

# 安装 Nginx 与无头 Chromium（Debian bookworm 官方源）。
# 使用 -t bookworm 从主仓库选取版本，避免构建时从 bookworm-security 拉取体积较大的 Chromium 包导致超时。
RUN set -e; \
    for attempt in 1 2 3 4 5; do \
        if apt-get update \
           && apt-get install -y --no-install-recommends -t bookworm nginx chromium ca-certificates; then \
            break; \
        fi; \
        echo ">>> apt attempt ${attempt} failed, retrying in 5s..."; \
        if [ "${attempt}" = "5" ]; then exit 1; fi; \
        sleep 5; \
        rm -rf /var/lib/apt/lists/*; \
    done; \
    rm -rf /var/lib/apt/lists/* /etc/nginx/sites-enabled/default; \
    /usr/sbin/nginx -v; \
    /usr/bin/chromium --version

WORKDIR /app

# 先安装依赖（package-lock 锁定版本），利用构建缓存
COPY src/package.json src/package-lock.json ./
RUN set -e; \
    for attempt in 1 2 3 4 5; do \
        if npm ci --omit=dev --no-audit --no-fund --registry=https://registry.npmmirror.com; then \
            exit 0; \
        fi; \
        echo ">>> npm ci attempt ${attempt} failed, retrying in 5s..."; \
        sleep 5; \
    done; \
    echo ">>> npm ci failed after 5 attempts"; \
    exit 1

COPY src/ ./
COPY docker/nginx.conf /app/nginx/nginx.conf
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/entrypoint.sh \
    && chmod 644 /app/flag.txt \
    && chown -R node:node /home/node

# 非 root 运行：uid/gid 1000（node）
USER 1000:1000

EXPOSE 3000

ENTRYPOINT ["/app/entrypoint.sh"]
