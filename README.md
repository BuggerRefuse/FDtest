# FDtest 安全实训平台

2026《信息安全管理》课程设计 A 题 · 平台与前端模块。

已实现：用户认证与会话、权限控制、审计日志、统一学习日志、场景大厅与实例调度、Flag 校验与进度、AI 助手页面、学习画像报告、推荐列表、管理端用户管理与资源监控；Vue 前端构建产物并入 Spring Boot，由网关统一对外提供入口。

## 运行架构

```
浏览器
  │  http://localhost:8088
  ▼
FDgateway（Spring Cloud Gateway，8088）
  ├── /api/assistant/**  → agent-service（8083，重写为 /agent/**）
  ├── /api/**            → web-backend（8080，JWT 鉴权）
  ├── /agent/**          → agent-service（8083）
  ├── /algo/**           → algo-service（8084，去前缀转发）
  ├── /scheduler/**      → scheduler-service（8082，去前缀转发）
  ├── /instance/**       → scheduler-service 实例代理（JWT 或 FD_SESSION Cookie）
  └── 其余路径（含 /、/login、/assets/**）→ web-backend 静态资源（8080）
```

- web-backend 同时提供 `/api/**` 接口和 `web-backend/src/main/resources/static/` 中的前端页面。
- 对外只需要访问网关端口 **8088**，登录、接口、页面均走同一端口；后端 8080 可不直接暴露给用户。
- 网关默认端口 `GATEWAY_PORT=8088`，后端默认 `SERVER_PORT=8080`，调度器 8082，agent-service 8083，algo-service 8084。
- `scheduler-service`、`agent-service`、`algo-service` 均已接入；`deploy/` 提供完整可运行的 Docker Compose 编排。

## 目录结构

```
FDtest/
├── web-backend/            Spring Boot 3.3 后端 + 构建后的前端静态资源
│   └── src/main/resources/static/   Vite 构建产物
├── frontend/               Vue 3 + Vite + Element Plus 前端源码（JavaScript）
├── gateway/                Spring Cloud Gateway 网关模块（端口 8088）
├── scheduler-service/      Spring Boot 调度服务（8082）
├── agent-service/          FastAPI AI 助手服务（8083）
├── algo-service/           画像/报告/推荐服务（8084，FastAPI + PyTorch SASRec 完整实现）
├── challenges/             漏洞场景目录与接入模板
├── shared/                 JSON Schema 与 API 契约
├── deploy/                 自包含 Docker Compose 运行包
├── docs/                   设计文档与页面截图（含技术栈偏差与决策）
└── tests/                  测试相关（如适用）
```

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 后端 | Spring Boot 3.3.5、Spring Security 6 + JWT（jjwt 0.12）、Spring Data JPA、Spring Data Redis、AOP |
| 数据库 | MySQL 8（库 `fdtest`） |
| 缓存 | Redis（状态探活） |
| 前端 | Vue 3.5、Vite 5、Vue Router 4、Pinia 2、Element Plus 2.8、Axios |
| 网关 | Spring Boot 3.5.14 + Spring Cloud Gateway 2025.0.0（WebFlux，8088） |
| 调度 | Spring Boot 3.3（Java 17，8082，已确认保留） |
| 智能助手 | FastAPI（Python 3.12，8083） |
| 算法服务 | FastAPI（Python 3.12/3.13，8084；用户画像 + 学习报告 + PyTorch SASRec 推荐） |
| JDK / Node | JDK 17 / Node 20+ |

> 技术栈偏差（调度语言、前端 JavaScript、MySQL 8.4 替代 PostgreSQL）及组内结论见 `docs/技术栈偏差与决策.md`。

## 快速启动

### 1. 数据库与 Redis

默认连接参数（可用环境变量覆盖）：

| 变量 | 默认值 |
| --- | --- |
| `DB_HOST` / `DB_PORT` | `localhost` / `3306` |
| `DB_NAME` | `fdtest` |
| `DB_USER` / `DB_PASSWORD` | `root` / `123456Zzsnd` |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` |

**自定义数据库密码（可选，每人可不同）**：复制仓库根目录的 `.env.example` 为 `.env`，修改其中的 `DB_PASSWORD` 即可；`.env` 已被 `.gitignore` 忽略，不会提交到 Git。`docker-compose.infra.yml`、`web-backend`、`algo-service` 都会读取根目录 `.env` 里的同一个 `DB_PASSWORD`；不创建 `.env` 时使用默认值 `123456Zzsnd`。

```powershell
Copy-Item .env.example .env
# 编辑 .env 中的 DB_PASSWORD 后，再启动数据库：
docker compose -f docker-compose.infra.yml up -d
```

> 注意：MySQL 的 root 密码只在数据卷首次初始化时生效；如果已经用旧密码初始化过，修改 `.env` 后需要 `docker compose -f docker-compose.infra.yml down -v` 重建数据卷（会清空数据）。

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

访问 `http://localhost:5173`，Vite 默认将 `/api` 和 `/algo` 代理到网关 `http://localhost:8088`（可用 `VITE_API_TARGET` 覆盖）。

## 已实现功能

- 注册 / 登录 / 退出，JWT 无状态认证（BCrypt 存储密码）
- 网关统一 JWT 校验、身份头透传、请求追踪、CORS
- 路由守卫：未登录跳转登录页；管理员路由对普通用户拦截
- 平台概览：版本、MySQL / Redis 连通状态、用户数、审计事件数
- 审计日志：AOP 自动记录登录、注册、修改密码等操作；管理员可搜索分页
- 个人中心：账号信息、修改密码
- 响应式布局
- 场景大厅：自动扫描 `challenges/*/meta.json`，展示 15 个场景、分类/难度/技术栈/资源、待接入/可启动状态
- 实例调度：`scheduler-service` 提供创建/查询/释放/代理、身份校验、配额与过期回收
- Flag 提交：后端转发实例 `/verify`，记录尝试次数与首次通关时间，并写入统一学习日志事件
- 我的进度：展示全部场景的未开始/尝试中/已通关状态
- 统一学习日志：`learning_event` 表、`GET /api/logs`、`GET /api/agent/behavior-logs?sceneId=`、`POST /internal/agent-events`（内部接口需 `X-Internal-Token`，网关拦截 `/internal/**`），首次启动写入 mock 数据
- AI 助手：`/assistant` 页面支持对话、分级提示、代完成讲解报告
- 学习画像与推荐：`/report`、`/recommendations` 页面调用 algo-service（已实现 LLM/规则降级画像、学习报告、SASRec PyTorch 推荐与可解释理由、HR@K/NDCG@K 离线评估；详见 `algo-service/README.md`）
- 管理端：`/admin/users` 用户筛选、启用停用、角色调整、重置密码；`/admin/resources` 依赖健康、实例配额、容器资源监控
- Cookie：`FD_SESSION` 采用 HttpOnly Cookie，有效期 720 分钟
- 说明：提交的 flag 内容会作为 `learning_event.payload` 保存，供用户本人和 AI 助手分析尝试记录；管理端可按权限查询，敏感场景部署时请按需调整保留策略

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
- 网关鉴权仅作用于 `/api/**`、`/agent/**`、`/algo/**`、`/scheduler/**`、`/instance/**`；页面与静态资源免鉴权，登录接口、注册、平台状态在白名单中；`/internal/**` 在网关统一返回 404。
- `/instance/**` 支持 Bearer Token 或 `/instance` 路径下的 `FD_SESSION` HttpOnly Cookie；后端点击“进入靶场”时下发 720 分钟有效期的 Cookie，避免把 JWT 放在浏览器地址栏。
