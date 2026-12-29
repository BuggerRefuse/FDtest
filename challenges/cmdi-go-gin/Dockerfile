# CNS-A 靶场场景 5：命令注入（Go · Gin）
#
# 多阶段构建：golang:1.27.5-bookworm 编译静态二进制；debian:bookworm-slim 运行。
# 运行镜像只额外安装 iputils-ping 与用于移除 ping 文件 capability 的 libcap2-bin，
# 不包含 Go 工具链或构建依赖。
# 应用以非 root 用户 uid/gid 10001 运行；/flag 由 entrypoint 以该用户身份写入。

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
RUN go build -trimpath -buildvcs=false -ldflags="-s -w" -o /out/netops .

FROM debian:bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    GIN_MODE=release \
    GOMEMLIMIT=96MiB

# 仅安装 ICMP 探测所需的 iputils-ping 与构建期用于移除文件 capability 的 libcap2-bin；
# 不安装 curl/wget/编译器。
# Debian 的 /usr/bin/ping 默认带 cap_net_raw=ep。compose 同时使用
# no-new-privileges 与 cap_drop: ALL 时，execve 带文件 capability 的二进制会 EPERM，
# 因此构建期显式移除该文件 capability，改由容器级 sysctl
# net.ipv4.ping_group_range 提供非特权 ICMP datagram socket 权限。运行期不需要
# root、setuid 或任何 capability（见 README「非 root 的 ping 权限」）。
RUN set -eu; \
    for attempt in 1 2 3 4 5; do \
        if apt-get update && apt-get install -y --no-install-recommends iputils-ping libcap2-bin; then \
            break; \
        fi; \
        echo ">>> apt install attempt ${attempt} failed, retrying in 5s..."; \
        if [ "${attempt}" -eq 5 ]; then exit 1; fi; \
        sleep 5; \
        rm -rf /var/lib/apt/lists/*; \
    done; \
    rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*.deb; \
    setcap -r /usr/bin/ping; \
    test -z "$(getcap /usr/bin/ping)"; \
    command -v ping; \
    ping -V

# 创建固定的非 root 运行用户，并预置一个由该用户拥有的空 /flag。
# entrypoint 启动时以 uid 10001 写入当前实例的 FLAG，整个过程无需 root。
RUN set -eu; \
    groupadd --system --gid 10001 netops; \
    useradd --system --uid 10001 --gid 10001 --no-create-home --home-dir /nonexistent --shell /bin/false netops; \
    touch /flag; \
    chown 10001:10001 /flag; \
    chmod 600 /flag

WORKDIR /app

COPY --from=builder /out/netops /app/netops
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/netops /app/entrypoint.sh \
    && chmod 644 /app/flag.txt

# 非 root 运行：uid/gid 10001（与 compose 中 user: "10001:10001" 一致）
USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["/app/entrypoint.sh"]
