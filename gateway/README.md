# FDgateway

CNS-A 题统一 API 网关，基于 Spring Cloud Gateway（WebFlux），服务于 `FDtest` 平台（Spring Boot 3.3.5 后端 + 内置的 Vue 前端静态资源）。

技术栈：Spring Boot 3.5.14 + Spring Cloud 2025.0.0 + Spring Cloud Gateway，JDK 17。

## 统一入口

对外只需要访问网关端口 **8088**：

- `http://localhost:8088/`、`/login`、`/profile` 等页面 → 转发到 FDtest（8080）的静态资源；
- `http://localhost:8088/api/**` → 转发到 FDtest（8080）后端接口，并由网关统一做 JWT 鉴权。

## 路由约定

| 网关路径 | 转发目标 | 默认地址 | 转发后路径 |
|---|---|---|---|
| `/api/assistant/**` | agent-service | `http://localhost:8083` | 重写为 `/agent/**` |
| `/api/**` | web-backend（FDtest） | `http://localhost:8080` | 原样转发 |
| `/agent/**` | agent-service | `http://localhost:8083` | 原样转发 |
| `/algo/**` | algo-service | `http://localhost:8084` | 去掉 `/algo` 前缀 |
| `/scheduler/**` | scheduler-service | `http://localhost:8082` | 去掉 `/scheduler` 前缀 |
| `/instance/**`（order=-5） | scheduler-service 实例代理 | `http://localhost:8082` | 原样转发，路径含 `/instance/{instanceId}/` |
| `/**`（兜底，order=100） | web-backend 前端静态资源 | `http://localhost:8080` | 原样转发，支持 Vue history 路由回退 |

## JWT 统一鉴权

- 网关与 FDtest web-backend 共用 HMAC 密钥 `JWT_SECRET`，默认值：`fdtest-dev-secret-key-please-change-in-production-2026`。
- 仅对受保护路径执行鉴权：`/api/**`、`/agent/**`、`/algo/**`、`/scheduler/**`、`/instance/**`（`gateway.auth.protected-paths`）；页面与静态资源不需要 token。
- `/instance/**` 除 Bearer Token 外，还接受 `Path=/instance` 的 `FD_SESSION` HttpOnly Cookie（由后端 `POST /api/instances/{id}/access` 下发，5 分钟有效），用于浏览器直接打开靶场页面。
- 白名单（免令牌）：`/api/auth/login`、`/api/auth/register`、`/api/platform/status`、`/actuator/health`、`/actuator/info`。
- 令牌缺失/无效/过期返回 HTTP 401：`{"code":401,"message":"unauthorized","data":null}`。
- 校验通过后透传身份头 `X-User-Id`、`X-Username`、`X-User-Role`，并移除客户端伪造的同名头。
- 调试可设 `GATEWAY_AUTH_ENABLED=false` 关闭网关鉴权。

## 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `GATEWAY_PORT` | `8088` | 网关对外端口 |
| `WEB_BACKEND_URI` | `http://localhost:8080` | FDtest web-backend（同时托管前端静态资源） |
| `SCHEDULER_URI` | `http://localhost:8082` | 调度服务 |
| `AGENT_SERVICE_URI` | `http://localhost:8083` | Agent 服务 |
| `ALGO_SERVICE_URI` | `http://localhost:8084` | 算法服务 |
| `GATEWAY_ALLOWED_ORIGINS` | `http://localhost:8088,http://127.0.0.1:8088,http://localhost:5173,http://127.0.0.1:5173` | 允许跨域的来源（网关自身 + 前端开发地址） |
| `JWT_SECRET` | 与 FDtest 后端一致 | 共用 JWT 密钥 |
| `GATEWAY_AUTH_ENABLED` | `true` | 网关 JWT 鉴权开关 |

## 本地运行

要求 JDK 17+（本机用 JDK 21 编译，目标 17）。

```powershell
mvn test
mvn -DskipTests package
java -jar target/fd-gateway.jar
```

验证：

```powershell
curl http://localhost:8088/actuator/health
curl -i http://localhost:8088/
curl -i http://localhost:8088/api/platform/status
curl -i http://localhost:8088/api/auth/me
```

## 与 FDtest 的联调

1. 在 `FDtest/frontend` 执行 `npm run build`，产物自动写入 `FDtest/web-backend/src/main/resources/static/`。
2. 启动 FDtest 后端（8080）。
3. 启动网关（8088）。
4. 浏览器访问 `http://localhost:8088`，登录、页面、接口全部经过网关同一端口。
5. 前端开发模式 `npm run dev` 默认把 `/api` 代理到 `http://localhost:8088`。

## Docker

```powershell
docker build -t cns-range/fd-gateway:1.0 .
docker run -p 8088:8088 -e WEB_BACKEND_URI=http://host.docker.internal:8080 cns-range/fd-gateway:1.0
```

