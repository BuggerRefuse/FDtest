# CNS-A 靶场场景 8：CSRF（Java 17 / Spring Boot 3.3.5 / 内嵌 Tomcat + 应用内 HtmlUnit 管理员机器人）
#
# 构建说明：
#   - 多阶段构建：maven:3.9-eclipse-temurin-17 负责从 src/ 源码打包（需要构建期访问 Maven Central）；
#   - 运行镜像：eclipse-temurin:17-jre-jammy，仅安装 curl 作为健康检查工具；
#   - 本机不需要安装 Maven/JDK，docker compose up -d --build 即可完成构建；
#   - 运行期不依赖外部互联网：管理员机器人只会访问容器内 127.0.0.1 的应用与预览端口；
#   - 仅发布 8080；内部预览服务监听 127.0.0.1:18081，不对外暴露。

# ---------- 阶段 1：Maven 构建 ----------
FROM maven:3.9-eclipse-temurin-17 AS builder

WORKDIR /build

# 先拷贝 pom 解析依赖，利用 Docker 层缓存
COPY src/pom.xml ./pom.xml
RUN mvn -B -ntp -q dependency:go-offline

COPY src/src ./src
RUN mvn -B -ntp -q -DskipTests package \
    && cp target/csrf-java-spring.jar /build/app.jar

# ---------- 阶段 2：运行镜像 ----------
FROM eclipse-temurin:17-jre-jammy

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    HOME=/home/range \
    FLAG_FILE=/home/range/.cns/flag \
    JAVA_OPTS="-Xms48m -Xmx288m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=48m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -Xss512k -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"

# 运行时依赖：curl 仅用于 compose healthcheck
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 非 root 运行用户（与 compose 中 user: "10001:10001" 对应）
RUN groupadd --gid 10001 range \
    && useradd --uid 10001 --gid 10001 --home-dir /home/range --create-home --shell /bin/bash range \
    && mkdir -p /app /home/range/.cns \
    && chmod 700 /home/range/.cns \
    && chown -R range:range /home/range /app

WORKDIR /app

COPY --from=builder /build/app.jar /app/app.jar
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/entrypoint.sh \
    && chmod 644 /app/app.jar /app/flag.txt \
    && chown -R range:range /app

# 非 root 运行（uid/gid 10001）
USER 10001:10001

# 仅应用端口对外；内部预览服务（127.0.0.1:18081）不 EXPOSE、不发布
EXPOSE 8080

ENTRYPOINT ["/app/entrypoint.sh"]
