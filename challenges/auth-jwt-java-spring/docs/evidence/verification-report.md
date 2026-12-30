# 场景 13 `auth-jwt-java-spring` 验证报告

> 验证对象：身份验证失效 —— JWT 验签绕过（Java 17 · Spring Boot 3.3.5 · 自实现 HS256 `alg=none` 跳过验签）
> 验证日期：2026-12-29 · 验证主机：Windows 11 + Docker Desktop（Linux 容器）
> 结论：**构建成功，容器正常运行，32/32 项冒烟检查通过，默认 Flag 与自定义 Flag 均被 `alg=none` 伪造令牌读出并通过 `/verify`。**
> 界面截图：[`01-lumen-login.png`](01-lumen-login.png)（Edge 无头浏览器实际渲染）。

## 1. 验证环境与镜像

| 项 | 值 |
|---|---|
| 构建命令 | `docker build -t cns-range/auth-jwt-java-spring:latest .`（compose 中同目录 `Dockerfile`） |
| 构建阶段 | `maven:3.9-eclipse-temurin-17`（`mvn dependency:go-offline` + `mvn -DskipTests package`） → `eclipse-temurin:17-jre-jammy` |
| 运行镜像 | `cns-range/auth-jwt-java-spring:latest` |
| 验证实例 | `HOST_PORT=18013`，`docker compose -p auth-test up -d`；自定义 Flag 实例 `HOST_PORT=18023`，`FLAG=flag{qa_auth_custom_2026}`，`-p auth-custom` |
| 启动耗时 | entrypoint + Spring Boot 3.809s 启动完成，compose healthcheck（`curl -fsS /healthz`，`start_period 45s`）通过 |
| 构建期网络 | 仅 Maven 打包阶段需要访问 Maven Central；运行与攻击验证不依赖外网 |

## 2. 运行状态与权限（`docs/evidence/runtime-inspection.txt`）

| 检查 | 实测结果 |
|---|---|
| 进程用户 | `docker exec auth-test-app-1 id` → `uid=10001(range) gid=10001(range) groups=10001(range)` |
| Flag 文件 | `-rw------- 1 10001 10001 35 /app/flag`（0600，仅应用用户可读）；`/app/flag.txt` 已被 entrypoint 删除 |
| 进程环境 | `/proc/1/environ` 中**没有** `FLAG`（entrypoint 已 `unset`） |
| 容器限制 | `User=10001:10001`、`Memory=805306368`（768 MiB）、`PidsLimit=256`、`SecurityOpt=[no-new-privileges:true]`、`CapDrop=[]`（与 `idor-java-spring` 同一套 Java compose 配置） |
| 启动日志 | `[entrypoint] instance flag stored in /app/flag (value hidden, mode 600)` / `Started AuthJwtApplication in 3.809 seconds`；日志中 `flag{` 出现 0 次 |
| 安全响应头 | `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Permissions-Policy: camera=(), microphone=(), geolocation=()`、`Content-Security-Policy: default-src 'self'; …; script-src 'self'; connect-src 'self'`、`Cache-Control: no-store` |
| 健康检查 | `GET /healthz` → `{"service":"lumen-ops","status":"UP"}` |

## 3. 冒烟测试（`docs/evidence/smoke-test-output.txt`）

命令：

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18013 --expected-flag "flag{dev_auth_jwt_java_spring_2026}"
```

结果：`=== RESULT: 32/32 checks passed, 0 failed ===`（`exit=0`）

| 分组 | 检查项（数量） | 结果 |
|---|---|---|
| 基础 | `/healthz` UP 且 service 正确；首页为浅色 Lumen 登录页；首页无题面/Hint/`/verify`/`flag{`；控制台页为静态壳且不含秘密；健康检查与页面不泄露 Flag（5） | 通过 |
| 前端 | `app.js` 仅 `textContent`、无 `innerHTML`/`eval` 等汇点；`style.css` 以 `text/css` 提供（2） | 通过 |
| 访问控制 | 未带令牌访问 `/api/auth/me`、`/api/overview`、`/api/admin/flag` → 401；畸形 Bearer 令牌与错误 Scheme → 401（5） | 通过 |
| 登录 | 错误口令 401；`admin` 随机口令无法登录（401）；缺密码 400；`ops / ops123456` 登录成功（HS256、Bearer、28800s、uid=2、role=USER）；签发令牌 alg=HS256、签名非空、含 `sub/role/uid/exp`（5） | 通过 |
| 正常业务 | `/api/auth/me` 返回 `ops/USER/uid=2`；`/api/overview` 返回 3 个服务 + 3 条告警且不含 Flag；`ops` 访问 `/api/admin/flag` → 403（3） | 通过 |
| 负例 | 篡改 payload（`sub=admin,role=ADMIN,uid=1`）但保留原签名 → 401（1） | 通过 |
| **攻击链** | `alg=none` 空签名、`alg=None` 空签名、`alg=NONE` 伪造签名三种伪造令牌访问 `/api/admin/flag` 均 200 并返回 Flag（3）；伪造令牌被 `/api/auth/me` 采信为 `admin/ADMIN/uid=1`（1） | 通过 |
| `/verify` | 错误 Flag、缺失字段、空值、非字符串 → `passed:false`；通过伪造令牌读到的 Flag → `passed:true`；与期望注入值一致（6） | 通过 |
| 静态资源 | `/flag`、`/flag.txt`、`/app/flag.txt`、`/application.yml` 均 404 且不含 Flag（1） | 通过 |

### 3.1 攻击链实测输出（默认 Flag 实例，README 7.1 脚本）

```text
GET /api/admin/flag => flag{dev_auth_jwt_java_spring_2026}
/verify => {'passed': True}
```

关键中间状态（来自冒烟测试输出）：

```text
[PASS] issued token uses HS256 with non-empty signature and USER claims |
       header={'alg': 'HS256', 'typ': 'JWT'} payload={'sub': 'ops', 'role': 'USER', 'uid': 2, 'iat': 1798559943, 'exp': 1798588743}
[PASS] HS256 token with tampered payload (role=ADMIN) but original signature is rejected with 401
[PASS] alg=none literal with empty signature: /api/admin/flag returns 200 with the flag | HTTP 200 body={"flag":"flag{dev_auth_jwt_java_spring_2026}"}
[PASS] alg=None mixed-case with empty signature: /api/admin/flag returns 200 with the flag | HTTP 200 body={"flag":"flag{dev_auth_jwt_java_spring_2026}"}
[PASS] alg=NONE upper-case with forged signature: /api/admin/flag returns 200 with the flag | HTTP 200 body={"flag":"flag{dev_auth_jwt_java_spring_2026}"}
[PASS] forged alg=none token is trusted by /api/auth/me as admin / ADMIN / uid=1 | HTTP 200 {"user":{"uid":1,"username":"admin","role":"ADMIN"}}
```

## 4. 自定义 Flag 交叉验证（`docs/evidence/custom-flag-smoke-test-output.txt`）

`FLAG=flag{qa_auth_custom_2026}`、`HOST_PORT=18023`、`-p auth-custom` 启动独立实例后运行同一脚本：

```text
[PASS] alg=none literal with empty signature: /api/admin/flag returns 200 with the flag | HTTP 200 body={"flag":"flag{qa_auth_custom_2026}"}
[PASS] /verify accepts the flag read through the alg=none forged token | HTTP 200 {"passed":true} | flag=flag{qa_auth_custom_2026}
[PASS] flag extracted through the forged token equals the expected injected flag | expected=flag{qa_auth_custom_2026} extracted=flag{qa_auth_custom_2026}
=== RESULT: 32/32 checks passed, 0 failed ===
```

说明：Flag 来自入口脚本写入的 `/app/flag`，随 `FLAG` 环境变量变化；`/verify` 与管理接口同步使用新值。

## 5. 构建过程中发现并修正的问题

| 问题 | 现象 | 处理 |
|---|---|---|
| Spring Boot 默认静态资源映射把 `classpath:/static/app.js` 暴露在 `/app.js` 而非 `/static/app.js` | 首轮冒烟 `/static/app.js`、`/static/style.css` 均 404（2 项 FAIL，30/32） | 新增 `config/WebConfig.java`：`addResourceHandler("/static/**").addResourceLocations("classpath:/static/")`（`CacheControl.noCache()`），与其它场景 URL 风格保持一致；重新构建后 32/32 通过 |

## 6. 结论与已知边界

- 场景 13 的“`ops` 合法令牌 → 改 payload 声明为 `ADMIN` → 改 `alg=none` → 调管理接口 → 读 Flag → `/verify`”完整链路在容器中真实可复现，不需要任何超出实例 HTTP 接口的访问，也不需要知道 `JWT_SECRET`；
- 正常防线中的 HS256 验签（篡改 payload 保留签名 → 401）工作正常，漏点仅在 `alg=none` 分支与“按令牌声明授权”；
- 无状态、无持久化：实例重启不改变任何数据，冒烟测试可重复执行；
- 本机验证使用 `docker build` + `docker compose -p <proj>` 启动，未改动 `D:\项目\信息安全课设FDtest` 仓库与正在运行的平台容器（8088/3306/6379）。
