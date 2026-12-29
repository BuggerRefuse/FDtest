# CNS-A 靶场场景 1：SQL 注入（Spring Boot + 内置 MySQL）
#
# 构建说明：
#   - app/sqli-java-spring.jar 是 src/ 源码的预构建产物（JDK 17 目标字节码，Spring Boot 3.3.5 可执行 JAR）。
#     这样 docker compose up --build 不依赖构建期访问 Maven 仓库，内网/离线环境也能构建。
#   - 运行镜像基于官方 Temurin 17 JRE（Ubuntu 22.04），从官方 mysql:8.4 镜像复制 MySQL 服务端组件，
#     不执行 apt / mvn 等联网步骤；如本机没有这两个基础镜像，Docker 会自动从镜像仓库拉取。
#   - 重新生成 JAR：在 src/ 目录执行 mvn clean package，再将 target/sqli-java-spring.jar 覆盖到 app/。

# ---------- 阶段 1：MySQL 8.4 发行组件（仅作为文件来源） ----------
FROM mysql:8.4 AS mysql-dist

# ---------- 阶段 2：运行镜像 = Temurin 17 JRE + MySQL 8.4（单容器内置） ----------
FROM eclipse-temurin:17-jre-jammy

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    HOME=/home/range \
    JAVA_OPTS="-Xms48m -Xmx224m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -Xss512k -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"

# 非 root 运行用户（与 compose 中 user: "10001:10001" 对应）
RUN groupadd --gid 10001 range \
    && useradd --uid 10001 --gid 10001 --home-dir /home/range --create-home --shell /bin/bash range \
    && mkdir -p /app/conf /app/init /home/range/mysql /opt/mysql/bin /opt/mysql/sbin /opt/mysql/lib /opt/mysql/lib64 \
    && chown -R range:range /home/range

# MySQL 服务端 / 客户端 / 插件 / 私有库 / 错误消息与字符集文件
COPY --from=mysql-dist /usr/sbin/mysqld /opt/mysql/sbin/mysqld
COPY --from=mysql-dist /usr/bin/mysql /opt/mysql/bin/mysql
COPY --from=mysql-dist /usr/bin/mysqladmin /opt/mysql/bin/mysqladmin
COPY --from=mysql-dist /usr/bin/mysqldump /opt/mysql/bin/mysqldump
COPY --from=mysql-dist /usr/lib64/mysql/ /opt/mysql/lib64/mysql/
COPY --from=mysql-dist /usr/share/mysql-8.4/ /opt/mysql/share/mysql-8.4/

# MySQL 依赖的运行库（仅由 mysqld / mysql 客户端通过 LD_LIBRARY_PATH 加载，不污染 JVM）
COPY --from=mysql-dist /lib64/libaio.so.1* \
                       /lib64/libssl.so.3* \
                       /lib64/libcrypto.so.3* \
                       /lib64/libncurses.so.6* \
                       /lib64/libtinfo.so.6* \
                       /lib64/libz.so.1* \
                       /lib64/libstdc++.so.6* \
                       /lib64/libgcc_s* \
                       /opt/mysql/lib/

WORKDIR /app

COPY app/sqli-java-spring.jar /app/app.jar
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY docker/my.cnf /app/conf/my.cnf
COPY docker/init/ /app/init/
COPY flag.txt /app/flag.txt

RUN chmod 755 /app/entrypoint.sh \
    && chmod 644 /app/app.jar /app/conf/my.cnf /app/init/*.sql /app/flag.txt \
    && chown -R range:range /app

# 非 root 运行（uid/gid 10001）；MySQL 与 Java 均以 range 用户身份启动
USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["/app/entrypoint.sh"]
