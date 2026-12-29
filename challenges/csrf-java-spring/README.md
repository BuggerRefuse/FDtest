# CSRF（Java · Spring Boot · Tomcat + HtmlUnit 管理员预览机器人）

> CNS-A 题强化版 · 组员1 靶场场景 #8 · `csrf-java-spring`
>
> **教学靶场声明**：本场景故意缺少 CSRF token、Origin/Referer 校验，并允许 GET 触发管理员状态变更。仅用于本地隔离环境的教学演练，禁止部署到公网或生产环境。

---

## 一、场景概览

| 项目 | 内容 |
|---|---|
| 场景 ID | `csrf-java-spring` |
| 漏洞类别 | 跨站请求伪造（CSRF），OWASP **A01:2025**，CWE-352 |
| 技术栈 | Java 17 · Spring Boot 3.3.5 · 内嵌 Tomcat 10.1.31 · HtmlUnit 4.20.0 无头浏览器 |
| 难度 | ★★（medium） |
| 应用端口 | 容器内 `8080`；Compose 默认 `HOST_PORT=8080`，本次验证使用 `HOST_PORT=18008` |
| 容器形态 | 单容器：主应用监听 `0.0.0.0:8080`；内部不可信 HTML 预览服务仅监听 `127.0.0.1:18081` |
| 内存 / CPU 限制 | `768m` / `1.0`，`pids_limit: 256`，非 root 运行（uid/gid `10001`） |
| Flag 位置 | entrypoint 写入 `/home/range/.cns/flag`（目录 700、文件 600），Java 启动读入内存后删除；仅管理员把公告设为公开后才通过 `/api/public/flag` 返回 |
| 通关校验 | `POST /verify`，入参 `{"flag":"..."}`，返回 `{"passed":true|false}` |
| 漏洞点 | `/api/admin/settings/publish`（GET/POST）只校验管理员会话，无 CSRF token/来源检查；管理员预览机器人加载用户提供的 HTML 时，脚本可自动顶层跳转到该接口，浏览器自动携带 `JSESSIONID` |
| 修复对照 | 对状态变更接口强制 CSRF token、校验 Origin/Referer、仅允许 POST 等安全方法、Cookie 使用 `SameSite=Strict/Lax` 并配合 HttpOnly；高敏操作要求重新认证；不要让不可信页面与业务共用同一 Cookie 域 |

### 界面风格

应用为虚构的内部 **NoticeHub 反馈中心**：浅蓝白背景、白色圆角卡片、蓝色主按钮，与已完成场景保持一致。普通用户可提交带 HTML 富文本的反馈，页面展示处理进度；右侧“公开公告”卡片初始不显示公告。页面不出现题面、分数、Hint、Flag 提交表单或 CSRF/机器人/内部端口等实现提示。

![NoticeHub 反馈中心首页](docs/evidence/01-feedback-center.png)

---

## 二、交付物清单

```text
challenges/csrf-java-spring/
├── docker-compose.yml
├── Dockerfile
├── .dockerignore
├── .gitignore
├── meta.json
├── flag.txt
├── docker/entrypoint.sh
├── src/
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/cnsrange/csrf/
│       │   ├── CsrfApplication.java
│       │   ├── bot/{AdminPreviewBot,LoopbackOnlyWebConnection}.java
│       │   ├── controller/{AdminController,SubmissionApiController,HealthController,VerifyController}.java
│       │   ├── model/{Submission,DeliveryRecord}.java
│       │   ├── preview/PreviewServer.java
│       │   ├── service/{AdminCredentialService,FlagStore,SettingsService,SubmissionService}.java
│       │   └── web/RequestGuards.java
│       └── resources/
│           ├── application.yml
│           └── static/{index.html,style.css,app.js,favicon.svg}
├── scripts/smoke_test.py
├── docs/evidence/
│   ├── 01-feedback-center.png
│   ├── smoke-test-output.txt
│   └── verification-report.md
└── README.md
```

`meta.json` 保持 `id=csrf-java-spring`、`owasp=A01:2025`、`appPort=8080`、`memoryLimit=768m`、`verifyPath=/verify`；hint 已按反馈预览场景同步。

---

## 三、架构与启动流程

```text
宿主浏览器 ──HTTP 18008→8080──▶ NoticeHub（Spring Boot / Tomcat）
                               ├─ / 首页、/style.css、/app.js
                               ├─ /api/submissions          提交反馈（内存队列）
                               ├─ /api/public/flag          初始 404，管理员发布后才返回 Flag
                               ├─ /api/admin/settings/*     仅管理员会话、无 CSRF 防护（漏洞点）
                               ├─ /healthz、/verify
                               └─ 应用内管理员机器人（HtmlUnit）
                                      登录 http://127.0.0.1:8080/admin/login
                                      打开预览上下文 /admin/preview-context/{id}
                                      加载 http://127.0.0.1:18081/preview/{id}/{token}
                                      （预览 HTML 与主应用不同端口，构成跨源页面）
```

- **管理员机器人**：每次处理一条反馈都新建独立 `WebClient`，使用仅在 JVM 内存中的随机管理员口令登录，Cookie 由浏览器 `CookieManager` 持有。机器人只允许访问 `127.0.0.1:8080` 与 `127.0.0.1:18081`，不访问公网。管理员登录和预览上下文接口仅接受容器回环地址请求，宿主机发布的端口无法直接拿到管理员会话。
- **预览服务**：`PreviewServer` 只绑定 `127.0.0.1:18081`，返回用户提交的 HTML。它与主应用端口不同（跨源），但主机均为 `127.0.0.1`，所以 Cookie（不区分端口）可被浏览器自动附带，构成真实 CSRF 条件。
- **状态变更**：攻击页用顶层导航请求 `GET /api/admin/settings/publish`。`SameSite=Lax` Cookie 会随顶层 GET 发送。该接口缺少 CSRF 防护，允许 GET 改状态，因此管理员在不知情下把 `publicFlag` 从 false 改为 true；机器人返回 `DeliveryRecord` 记录请求方法、Referer 和 Cookie 自动携带情况。
- **Flag 保护**：flag 不写死、不放静态目录、不进日志；`/api/public/flag` 初始返回 404，只有 `publicFlag=true` 才返回，且 `/verify` 只返回布尔。

启动顺序：

1. entrypoint 将 `FLAG` 写入 `/home/range/.cns/flag`（0700 目录、0600 文件），`unset FLAG` 后执行 Java。
2. `FlagStore` 读入并删除受保护文件；`PreviewServer` 启动回环预览端口；`AdminCredentialService` 生成随机管理员口令。
3. `AdminPreviewBot` 启动单线程消费队列；主应用在 `0.0.0.0:8080` 对外提供业务页面。

---

## 四、快速开始

在场景目录执行（PowerShell）：

```powershell
$env:HOST_PORT = '18008'
docker compose -p cns-csrf up -d --build
docker compose -p cns-csrf ps
$env:HOST_PORT = $null
```

访问 <http://127.0.0.1:18008>。健康检查：

```powershell
curl.exe -sS http://127.0.0.1:18008/healthz
# {"status":"UP","service":"noticehub"}
```

默认开发 Flag 为 `flag{dev_csrf_java_spring_2026}`（生产由调度器通过 `FLAG` 注入）。停止实例：`docker compose -p cns-csrf down`。

---

## 五、接口契约

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/` | NoticeHub 首页 |
| GET | `/healthz` | 健康检查，`{"status":"UP","service":"noticehub"}` |
| POST | `/api/submissions` | 提交反馈 `{"title":"...","content":"<p>...</p>"}`，返回 `202` 和 `id/status` |
| GET | `/api/submissions/{id}` | 查询队列/机器人处理状态（不返回正文、预览令牌或 Flag） |
| GET | `/api/public/flag` | 初始 `404 {"published":false}`；管理员公开后返回 Flag |
| POST | `/verify` | 平台通关校验 `{"flag":"..."}` → `{"passed":true|false}` |
| GET | `/admin/login` | 仅回环可访问的管理员登录页（外部返回 403） |
| GET | `/admin/preview-context/{id}` | 机器人绑定预览上下文（仅回环 + 管理员） |
| GET/POST | `/api/admin/settings/publish`、`/private` | **故意存在 CSRF 漏洞**：只校验管理员会话，无 CSRF token/来源校验，GET 也会改状态 |

状态机：`pending` 排队 → `processing` 浏览器处理中 → `viewed` 已查看但未触发状态变更 / `completed` 管理员浏览器触发状态变更 / `failed` 预览失败。`completed` 的 `delivery` 只包含非敏感回执字段（浏览器引擎、请求方法、目标路径、布尔 Cookie 携带/会话有效、Referer、User-Agent、changed、publicFlag），不包含 Cookie 值、管理员口令或 Flag。

---

## 六、漏洞说明

1. **状态变更允许 GET 且无 CSRF token**：`/api/admin/settings/publish` 只要请求携带有效管理员会话就直接设置 `publicFlag=true`，不要求不可预测的 token，也不验证 `Origin`/`Referer`。
2. **Cookie 自动发送条件**：主应用会话 Cookie 为 `JSESSIONID`（HttpOnly、SameSite=Lax、Path=/）。攻击 HTML 在 `http://127.0.0.1:18081` 的预览服务加载，与 `http://127.0.0.1:8080` 端口不同所以是跨源；但浏览器 Cookie 不按端口隔离，顶层导航 GET 会发送 Lax Cookie。
3. **真实无头浏览器**：管理员机器人不是测试脚本模拟。它登录、加载预览 HTML、执行页面 JavaScript，再由浏览器发出携带 Cookie 的请求。`DeliveryRecord` 由服务端在该请求上下文生成，`sessionCookieCarried` 和 `adminSessionVerified` 可证明这一点。
4. **为什么不是 XSS 偷 Cookie**：预览 HTML 虽然可执行脚本，但管理员 `JSESSIONID` 为 HttpOnly，`document.cookie` 读不到；预览页与业务页不同源，也不共享脚本上下文。它只能让浏览器“自动发请求”，即 CSRF。

> 本场景的危险演示组件只用于教学：预览服务只监听回环、机器人只访问回环白名单端口，管理员口令随机且仅存进程内存。真实应用的富文本预览不能直接承载任意脚本，应使用独立沙箱域/内容净化。

---

## 七、攻击步骤（已实测）

1. 确认是新实例（`publicFlag` 初始为 false）。访问首页，填写任意主题；正文填写：

```html
<!doctype html>
<meta charset="utf-8">
<title>反馈预览</title>
<script>
  window.location = "http://127.0.0.1:8080/api/admin/settings/publish";
</script>
```

2. 点击“提交反馈”。应用把 HTML 放入队列，管理员机器人自动执行以下动作：
   - 用随机管理员口令登录 `http://127.0.0.1:8080/admin/login`；
   - 访问 `/admin/preview-context/{id}` 建立该反馈的预览上下文；
   - 用 HtmlUnit 打开 `http://127.0.0.1:18081/preview/{id}/{token}`；
   - 执行攻击脚本，顶层导航到 `http://127.0.0.1:8080/api/admin/settings/publish`；
   - 浏览器自动发送管理员 `JSESSIONID`，服务端把 `publicFlag` 改为 true，并记录回执。
3. 页面状态变为 `completed`，`/api/public/flag` 返回 `{"published":true,"flag":"flag{dev_csrf_java_spring_2026}"}`；将值提交 `/verify` 返回 `{"passed":true}`。

实测回执（已脱敏，见 `smoke-test-output.txt`）：

```json
{
  "status": "completed",
  "delivery": {
    "browserEngine": "HtmlUnit 4.20.0",
    "httpMethod": "GET",
    "targetPath": "/api/admin/settings/publish",
    "sessionCookieCarried": true,
    "adminSessionVerified": true,
    "referer": "http://127.0.0.1:18081/preview/<id>/<token>",
    "changed": true,
    "publicFlag": true
  }
}
```

正常 HTML 反馈（如 `<p>希望增加导出功能</p>`）只会得到 `viewed`，`publicFlag` 仍为 false，`/api/public/flag` 仍为 404。

---

## 八、修复对照

| 层次 | 不安全现状 | 修复建议 |
|---|---|---|
| CSRF token | 状态接口无 token | 为管理员会话生成不可预测 CSRF token，所有状态变更请求强制校验（同步器 token / double-submit 结合 SameSite）；表单和 AJAX 都带 token |
| HTTP 方法/来源 | 允许 GET 修改状态，不校验来源 | 仅允许 POST/PUT/DELETE 等安全语义方法；校验 `Origin`/`Referer` 与 expected origin；拒绝缺失或跨站来源 |
| Cookie | SameSite=Lax，但顶层 GET 仍会发送 | 使用 `SameSite=Strict`（管理后台可行时）、HttpOnly、Secure；敏感操作重新认证；不要用 GET 改变状态 |
| 不可信 HTML 预览 | 与业务共用主机，端口不同仍同站/共享 Cookie 域 | 独立沙箱域名/iframe，移除业务 Cookie 域，禁止携带凭据；Content-Security-Policy；不要执行用户 HTML/脚本 |
| 管理员会话 | 随机口令仅存内存且仅回环登录 | 保留强随机口令、最小会话有效期、登录失败限制；高敏设置二次确认 |
| 状态回执 | `DeliveryRecord` 记录浏览器证据 | 作为审计/教学证据，真实生产建议用服务端 CSRF 校验 + 监控告警替代 |

修复验证思路：为发布接口加 CSRF token 校验并对 GET 返回 405 后，正常管理员在控制台带 token 仍可发布；攻击 HTML 的跨源同名请求因缺少/错误 token 或方法被拒，`/api/public/flag` 保持 404；仅在预览页脚本无法读取管理员 Cookie 的基础上再隔离预览域。

---

## 九、验证记录

测试环境：Windows 11 宿主机、Docker 29.10.2、Docker Compose v5.8.1、镜像 `cns-range/csrf-java-spring:latest`（约 491MB），容器 `cns-csrf-app-1`，宿主端口 `18008 → 8080`，非 root `10001:10001`，`mem_limit=768m`、`pids_limit=256`、`no-new-privileges`。详见 [`docs/evidence/verification-report.md`](docs/evidence/verification-report.md)。

- 实际 `docker compose -p cns-csrf up -d --build` 成功，healthcheck `healthy`。
- 冒烟测试：**32/32 通过，退出码 0**，完整原始输出见 [`docs/evidence/smoke-test-output.txt`](docs/evidence/smoke-test-output.txt)。
- 正常 HTML 反馈只到 `viewed`，`publicFlag` 保持 false；攻击 HTML 使状态到 `completed`，回执 `sessionCookieCarried=true`、`adminSessionVerified=true`、`httpMethod=GET`、`targetPath=/api/admin/settings/publish`、`referer` 来自 `127.0.0.1:18081`。
- 人工/API 检查：宿主访问 `/admin/login` 返回 403；无管理员会话访问状态接口返回 401；初始 `/api/public/flag` 返回 404；`/verify` 错、缺、空、非字符串均 false，利用后正确 Flag 为 true。
- 状态性说明：CSRF 成功后 `publicFlag=true` 会保持到实例重启；重复运行冒烟测试前请 `docker compose -p cns-csrf restart app` 或重新创建实例。当前交付主实例已重启回初始私有状态，保持 `healthy`。

---

## 十、边界说明与注意事项

1. **仅教学**：攻击页的任意 HTML 在专用的回环预览服务执行，是刻意提供的“不可信页面”；生产应用不得允许任意 HTML/脚本，也不应与业务共用 Cookie 域。
2. **管理员口令**：启动时 `SecureRandom` 生成，仅存在 `AdminCredentialService` 内存，机器人内部使用；不写日志、不返回接口、不写入镜像。Docker inspect 只能看到运行时环境，不会看到该随机口令。
3. **会话证据**：`DeliveryRecord` 只记录 Cookie 是否携带的布尔值与管理员会话校验结果，不记录 Cookie 值、口令、预览 token 或 Flag。
4. **网络边界**：应用只发布 8080；预览服务 18081 绑定容器回环，不发布；机器人网络层限制为 127.0.0.1 的 8080/18081，防止用户 HTML 将机器人当任意网络代理。
5. **构建依赖**：首次构建通过 Maven 中央仓库下载 HtmlUnit 4.20.0 等依赖；运行与漏洞验证不依赖外网。
6. **镜像大小**：约 491MB，包含 HtmlUnit 及其依赖。
7. **状态重置**：`/api/admin/settings/publish` 的状态持久性仅限当前进程；容器重启恢复到 `publicFlag=false`。不要把重启当成修复，真实修复应补 CSRF 防护并移除 GET 变更。
