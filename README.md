# FDtest 安全实训平台（平台 + 前端 + 网关接入）

2026《信息安全管理》课程设计 A 题 · 平台与前端模块。
已实现：用户认证与会话、权限控制、审计日志、平台概览、个人中心，并将 Vue 前端构建产物并入 Spring Boot，由网关统一对外提供入口。

## 运行架构

```
浏览器
  │  http://localhost:8088
  ▼
FDgateway（Spring Cloud Gateway，8088）
  ├── /api/assistant/**  → agent-service（预留）
  ├── /api/**            → web-backend（8080，JWT 鉴权）
  ├── /agent/**          → agent-service（预留）
  ├── /algo/**           → algo-service（预留）
  ├── /scheduler/**      → scheduler-service（预留）
  ├── /instance/**       → scheduler-service 实例代理（JWT 或 FD_SESSION Cookie）
  └── 其余路径（含 /、/login、/assets/**）→ web-backend 静态资源（8080）
```

- web-backend 同时提供 `/api/**` 接口和 `web-backend/src/main/resources/static/` 中的前端页面。
- 对外只需要访问网关端口 **8088**，登录、接口、页面均走同一端口；后端 8080 可不直接暴露给用户。
- 网关默认端口 `GATEWAY_PORT=8088`，后端默认 `SERVER_PORT=8080`。

## 目录结构

```
FDtest/
├── web-backend/            Spring Boot 3.3 后端 + 构建后的前端静态资源
│   └── src/main/resources/static/   Vite 构建产物
├── frontend/               Vue 3 + Vite + Element Plus 前端源码
├── gateway/                Spring Cloud Gateway 网关模块（端口 8088）
├── challenges/             漏洞场景目录与接入模板
├── db/init.sql             MySQL 建表脚本（参考，后端自动建表）
├── shared/                 JSON Schema 与 API 契约
├── docker-compose.infra.yml  MySQL 8.4 + Redis
└── docs/                   设计文档与页面截图
    └── screenshots/
```

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 后端 | Spring Boot 3.3.5、Spring Security 6 + JWT（jjwt 0.12）、Spring Data JPA、Spring Data Redis、AOP |
| 数据库 | MySQL 8（库 `fdtest`） |
| 缓存 | Redis（状态探活） |
| 前端 | Vue 3.5、Vite 5、Vue Router 4、Pinia 2、Element Plus 2.8、Axios |
| 网关 | Spring Boot 3.5.14 + Spring Cloud Gateway 2025.0.0（WebFlux，8088） |
| JDK / Node | JDK 17 / Node 20+ |

## 快速启动

### 1. 数据库与 Redis

默认连接参数（可用环境变量覆盖）：

| 变量 | 默认值 |
| --- | --- |
| `DB_HOST` / `DB_PORT` | `localhost` / `3306` |
| `DB_NAME` | `fdtest` |
| `DB_USER` / `DB_PASSWORD` | `root` / `123456Zzsnd` |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` |

首次启动自动建表并创建管理员 `admin / admin123`（可用 `ADMIN_USERNAME`、`ADMIN_PASSWORD` 覆盖）。

### 2. 前端构建（已构建，可跳过）

```powershell
cd frontend
npm install
npm run build
```

构建产物直接输出到 `web-backend/src/main/resources/static/`。

### 3. 启动后端（8080）

```powershell
cd web-backend
mvn -DskipTests package
java -jar target/web-backend-0.1.0.jar
```

或 IDEA 运行 `com.fdtest.platform.FdtestApplication`。

### 4. 启动网关（8088）

```powershell
cd gateway
mvn -DskipTests package
java -jar target/fd-gateway.jar
```

或 IDEA 运行 `com.cns.gateway.GatewayApplication`。

### 5. 访问

浏览器打开：**http://localhost:8088**

- 登录：`admin / admin123`（管理员）
- 普通测试账号：`tester01 / test123456`
- 网关健康检查：`http://localhost:8088/actuator/health`
- 页面与 `/api/**` 均通过 8088 同一端口访问，`/login`、`/profile` 等前端路由刷新不会 404。

### 前端开发模式（可选）

```powershell
cd frontend
npm run dev
```

访问 `http://localhost:5173`，Vite 默认将 `/api` 代理到网关 `http://localhost:8088`（可用 `VITE_API_TARGET` 覆盖）。

## 已实现功能

- 注册 / 登录 / 退出，JWT 无状态认证（BCrypt 存储密码）
- 网关统一 JWT 校验、身份头透传、请求追踪、CORS
- 路由守卫：未登录跳转登录页；管理员路由对普通用户拦截
- 平台概览：版本、MySQL / Redis 连通状态、用户数、审计事件数
- 审计日志：AOP 自动记录登录、注册、修改密码等操作；管理员可搜索分页
- 个人中心：账号信息、修改密码
- 响应式布局
- 场景大厅：自动扫描 `challenges/*/meta.json`，展示 15 个场景、分类/难度/技术栈/资源、待接入/可启动状态
- 实例框架：申请启动、查询、释放、访问入口代理及归属校验，调度器地址由 `SCHEDULER_BASE_URL` 配置
- Flag 提交：后端转发实例 `/verify`，记录尝试次数与首次通关时间，Flag 不落日志、不返回前端
- 我的进度：展示全部场景的未开始/尝试中/已通关状态

## 漏洞场景接入

- `challenges/<id>/` 每个场景只需提供 `meta.json`、`docker-compose.yml`、`Dockerfile`、`src/`、`flag.txt`。
- 15 个场景目录已全部交付完整应用、Docker 构建与 `/verify`，覆盖 SQL 注入、XSS、文件上传、SSRF、命令注入、不安全反序列化、IDOR、CSRF、路径遍历、XXE、旧版 vm2 供应链失效、加密机制失效、JWT 身份验证失效、安全日志与警报失效、异常条件处理不当。
- 补齐 `docker-compose.yml` 和 `Dockerfile` 后无需改 Java 代码，场景自动变为“可启动”。
- 应用必须读取环境变量 `FLAG` 作为实例 flag，并实现 `POST /verify`：请求 `{"flag":"..."}`，响应 `{"passed":true|false}`。
- 调度器需实现 `/instances` 四接口与 `/instance/{id}/**` 代理；Web 后端提交 Flag 时通过调度器内部代理调用 `/instance/{id}/verify`。
- 详细说明见 `challenges/README.md` 与 `shared/api-contract.md`。

## 最终验收

- 15 个场景的最终验收结果、OWASP Top 10:2025 覆盖范围、运行端口和复测说明见 [docs/最终交付与验收报告.md](docs/最终交付与验收报告.md)。

## 动态路由与静态资源说明

- 后端 `SpaWebConfig` 为 Vue Router history 模式提供回退：非 `/api/**`、无扩展名的路径返回 `index.html`。
- 不存在的 `/api/**` 返回统一 404 JSON。
- 网关与后端的默认 CORS 允许来源均包含 `http://localhost:8088`（网关统一入口）及 `http://localhost:5173`（前端开发地址）。
- 网关鉴权仅作用于 `/api/**`、`/agent/**`、`/algo/**`、`/scheduler/**`、`/instance/**`；页面与静态资源免鉴权，登录接口、注册、平台状态在白名单中。
- `/instance/**` 支持 Bearer Token 或 `/instance` 路径下的 `FD_SESSION` HttpOnly Cookie；后端点击“进入靶场”时下发 5 分钟有效期的 Cookie，避免把 JWT 放在浏览器地址栏。
