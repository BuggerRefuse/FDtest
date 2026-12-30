# CNS-A 靶场场景 12：加密机制失效 —— 可预测的密码重置令牌（Go · Gin）
#
# 多阶段构建：golang:1.27.5-bookworm 编译静态二进制；debian:bookworm-slim 运行。
# 运行镜像不安装任何编译工具、shell 解释器依赖或 curl。
# 应用以非 root 用户 uid/gid 10001 运行；/flag 由 entrypoint 以该用户身份写入（0600）。
# 应用只从 /flag 读取运行时 Flag，进程环境中不保留 FLAG。

FROM golang:1.27.5-bookworm AS builder

WORKDIR /build

ENV CGO_ENABLED=0 \
    GOOS=linux \
    GOTOOLCHAIN=local \
    GOFLAGS=-mod=readonly \
    GOPROXY=https://goproxy.cn|https://proxy.golang.org|direct

# 先复制依赖清单以下载模块并利用缓存；版本由 go.mod / go.sum 锁定。
COPY src/go.mod src/go.sum ./
RUN go mod download

COPY src/ ./
RUN go build -trimpath -buildvcs=false -ldflags="-s -w" -o /out/polaris .

FROM debian:bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    GIN_MODE=release \
    GOMEMLIMIT=96MiB

# 创建固定的非 root 运行用户，并预置一个由该用户拥有的空 /flag。
# entrypoint 启动时以 uid 10001 写入当前实例的 FLAG，整个过程无需 root。
RUN set -eu; \
    groupadd --system --gid 10001 polaris; \
    useradd --system --uid 10001 --gid 10001 --no-create-home --home-dir /nonexistent --shell /bin/false polaris; \
    touch /flag; \
    chown 10001:10001 /flag; \
    chmod 600 /flag

WORKDIR /app

COPY --from=builder /out/polaris /app/polaris
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/polaris /app/entrypoint.sh \
    && chmod 644 /app/flag.txt \
    && chown -R 10001:10001 /app

# 非 root 运行：uid/gid 10001（与 compose 中 user: "10001:10001" 一致）
USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["/app/entrypoint.sh"]