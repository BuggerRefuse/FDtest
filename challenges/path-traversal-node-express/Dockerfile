# CNS-A 靶场场景 9：路径遍历 / LFI（Node.js / Express / EJS / Nginx）
#
# 单容器运行：Nginx（对外 3000）→ Express/EJS（127.0.0.1:3001）。
# 公开资料位于 /app/docs，flag 位于 /app/flag（仅运行用户可读，入口脚本写入）。
# 容器以非 root 用户 node（uid/gid 1000）运行，故意保留任意文件读取漏洞，仅用于教学。

FROM node:20-bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    NODE_ENV=production \
    PORT=3001 \
    NODE_OPTIONS=--max-old-space-size=96

# 安装 Nginx 反向代理与 CA 证书（Debian 主仓库，带重试）。
RUN set -e; \
    for attempt in 1 2 3 4 5; do \
        if apt-get update \
           && apt-get install -y --no-install-recommends -t bookworm nginx ca-certificates; then \
            break; \
        fi; \
        echo ">>> apt attempt ${attempt} failed, retrying in 5s..."; \
        if [ "${attempt}" = "5" ]; then exit 1; fi; \
        sleep 5; \
        rm -rf /var/lib/apt/lists/*; \
    done; \
    rm -rf /var/lib/apt/lists/* /etc/nginx/sites-enabled/default; \
    /usr/sbin/nginx -v

WORKDIR /app

# 先安装生产依赖（package-lock 锁定版本），利用构建缓存。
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

# 应用源码：/app/app.js、/app/views、/app/public、/app/docs、/app/documents.js
COPY src/ ./
COPY docker/nginx.conf /app/nginx/nginx.conf
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/entrypoint.sh \
    && chmod 644 /app/flag.txt \
    && install -o node -g node -m 600 /dev/null /app/flag \
    && mkdir -p /home/node/nginx \
    && chown -R node:node /home/node

# 非 root 运行：uid/gid 1000（node）。
USER 1000:1000

EXPOSE 3000

ENTRYPOINT ["/app/entrypoint.sh"]
