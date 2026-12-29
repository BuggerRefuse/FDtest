# csrf-java-spring 验证报告

> 验证日期：2026-12-29（Asia/Shanghai）
> 验证对象：`challenges/csrf-java-spring`（NoticeHub 反馈中心；CSRF，OWASP A01:2025 / CWE-352）
> 结论：**全部通过**。真实 HtmlUnit 浏览器机器人使用管理员会话加载跨端口预览 HTML，页面 JavaScript 发起无 CSRF token 的顶层 GET 状态变更；服务端回执证明 Cookie 自动携带、管理员会话有效；公开后取得 Flag，`/verify` 正反例通过。

## 1. 环境

| 项目 | 值 |
|---|---|
| 宿主机 | Windows 11，Docker 29.10.2，Docker Compose v5.8.1 |
| 镜像 | `cns-range/csrf-java-spring:latest`，491MB，镜像 ID `4a59647a2e67` |
| 运行容器 | `cns-csrf-app-1`，项目 `cns-csrf`，宿主 `18008 → 8080`，`healthy` |
| 运行时 | Java 17 / Spring Boot 3.3.5 / 内嵌 Tomcat 10.1.31 / HtmlUnit 4.20.0 |
| 资源 | `user=10001:10001`，`mem=768m`，`nanoCpus=1.0`，`pids_limit=256`，`no-new-privileges=true`，`restart=no` |
| 管理员入口 | `http://127.0.0.1:8080/admin/login`，只允许容器回环访问 |
| 预览服务 | 仅 `127.0.0.1:18081`，不发布宿主端口 |
| 测试 | `scripts/smoke_test.py --base-url http://127.0.0.1:18008 --expected-flag flag{dev_csrf_java_spring_2026}` |

## 2. 启动与健康

```powershell
$env:HOST_PORT = '18008'
docker compose -p cns-csrf up -d --build
```

构建成功，容器启动约 3–4 秒后 healthy。`GET /healthz` → `200 {"status":"UP","service":"noticehub"}`；`GET /style.css` → 200 CSS；`GET /app.js` → 200 JS。

## 3. 自动化结果

```text
=== RESULT: 32/32 checks passed, 0 failed ===
```

完整输出见 `smoke-test-output.txt`。关键断言：

- `/healthz` 200、首页和静态资源正常、首页不含 Flag/题目提示。
- 初始 `/api/public/flag` 404；从宿主访问 `/admin/login` 403；无管理员会话访问 `/api/admin/settings/publish` 401。
- 普通安全 HTML 反馈进入队列，管理员机器人只标记为 `viewed`，不改变公告状态，Flag 仍 404。
- 攻击 HTML 提交后机器人自动完成，状态 `completed`；回执 `changed=true`、`publicFlag=true`、`sessionCookieCarried=true`、`adminSessionVerified=true`、`httpMethod=GET`、`targetPath=/api/admin/settings/publish`、`referer` 以 `http://127.0.0.1:18081/preview/` 开头、`browserEngine=HtmlUnit 4.20.0`。
- 攻击后 `/api/public/flag` 200，返回的 Flag 与注入值一致；`/verify` 正确值为 true，错误/缺失/空/非字符串为 false；响应不回显期望值。
- 利用后首页正常、管理员入口仍对宿主 403。

## 4. 真实攻击回执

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

管理员口令只存在内存中，预览页脚本无法读取 `HttpOnly` 的 `JSESSIONID`；它是通过浏览器自动发送 Cookie 的 GET 顶层导航完成 CSRF，而非读 Cookie 或伪造会话。

## 5. 修复方向

- 状态变更只允许 POST/PUT/DELETE，GET 返回 405。
- 校验 CSRF token、Origin/Referer；管理员 Cookie 设 `SameSite=Strict`/HttpOnly/Secure，高敏操作二次认证。
- 不可信 HTML 放到独立沙箱域名/iframe，不携带业务 Cookie；禁止任意脚本。
- 保留管理员随机口令、回环登录与出网白名单这些边界措施，它们降低攻击面但不能替代 CSRF 防护。

## 6. 回归注意

- 成功一次后 `publicFlag=true` 会保持到重启；若需重复冒烟，先 `docker compose -p cns-csrf restart app`。
- 当前交付主实例已重启到初始状态（`/api/public/flag` 404），保持 healthy，供人工验收。
