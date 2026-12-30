# CNS-A 靶场场景 11：软件供应链失效 —— 旧版 vm2 沙箱逃逸（Node.js · Express）
#
# 单容器：node:20-bookworm-slim + npm ci 生产依赖（express@4.22.3、vm2@3.9.19）。
# 故意保留受 CVE-2023-37466 影响且已被弃用的 vm2@3.9.19，作为教学靶场的漏洞点。
# 运行用户 uid/gid 10001；/app/flag 由 entrypoint 以该用户身份写入（0600），
# 不把真实 Flag 打包进镜像。

FROM node:20-bookworm-slim

ENV NODE_ENV=production \
    PORT=3000 \
    TZ=Asia/Shanghai

# 固定的非 root 运行用户（与 docker-compose.yml 中 user: "10001:10001" 一致）。
RUN set -eu; \
    groupadd --system --gid 10001 reports; \
    useradd --system --uid 10001 --gid 10001 --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin reports

WORKDIR /app

# 先复制依赖清单以下载依赖并利用构建缓存；版本由 package-lock.json 精确锁定。
# --ignore-scripts 避免执行依赖包的安装脚本；本场景依赖均为纯 JS，不需要构建脚本。
RUN set -eu; \
    npm config set registry https://registry.npmjs.org; \
    npm config set fund false; \
    npm config set audit false

COPY src/package.json src/package-lock.json ./
RUN set -eu; \
    npm ci --omit=dev --ignore-scripts --no-audit --no-fund; \
    npm cache clean --force; \
    node -e "const lock=require('./package-lock.json'); const v=lock.packages['node_modules/vm2'].version; if (v !== '3.9.19') { console.error('unexpected vm2 version: ' + v); process.exit(1); } console.log('locked vm2 version:', v);"

# 应用源码（仅运行所需文件）。
COPY src/server.js src/healthcheck.js ./
COPY src/lib ./lib
COPY src/public ./public
COPY src/views ./views

# 入口脚本与开发默认 flag（仅在没有注入 FLAG 时作为开发回退；生产由调度器注入）。
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

# 预置 /app/flag：属主 10001:10001、权限 0600，由 entrypoint 在每次启动时写入当前实例的 Flag。
RUN set -eu; \
    chmod 0755 /app/entrypoint.sh; \
    chmod 0644 /app/flag.txt; \
    touch /app/flag; \
    chown -R 10001:10001 /app; \
    chmod 0600 /app/flag

# 非 root 运行；entrypoint 以 uid 10001 写 /app/flag，无需 root、无 capability。
USER 10001:10001

EXPOSE 3000

ENTRYPOINT ["/app/entrypoint.sh"]
