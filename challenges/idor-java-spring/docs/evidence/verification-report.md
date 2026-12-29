# idor-java-spring 验证报告

> 验证日期：2026-12-29（Asia/Shanghai）
> 验证对象：`challenges/idor-java-spring`（云订单中心；越权 IDOR，OWASP A01:2025 / CWE-639）
> 结论：**全部通过**。登录用户 Alice 正常只能看到本人订单，但把详情接口编号改为 Bob 的 1003 后即可读取其私有备注中的运行时 Flag；`/verify` 正反例全部符合预期，43 项冒烟断言全部通过。

## 1. 环境与镜像

| 项目 | 值 |
|---|---|
| 宿主机 | Windows 11，Docker 29.10.2，Docker Compose v5.8.1 |
| 镜像 | `cns-range/idor-java-spring:latest`，471MB，镜像 ID `419ec5adc465` |
| 容器 | `cns-idor-app-1`，项目 `cns-idor`，宿主 `18007 → 8080`，healthy |
| 运行时 | Spring Boot 3.3.5 / Java 17 / 内嵌 Tomcat 10.1.31 / H2 内存库 |
| 安全限制 | 非 root `10001:10001`，`mem_limit=768m`，`pids_limit=256`，`no-new-privileges`，`restart=no` |
| 测试命令 | `python scripts\smoke_test.py --base-url http://127.0.0.1:18007 --expected-flag "flag{dev_idor_java_spring_2026}"` |

## 2. 构建与启动

```powershell
$env:HOST_PORT = '18007'
docker compose -p cns-idor up -d --build
docker compose -p cns-idor ps
```

构建成功，容器 healthy。`GET /healthz` 返回 `{"status":"UP","db":"UP"}`。静态页面 `/`、`/style.css`、`/app.js`、`/favicon.svg` 均返回 200；CSS 含浅色卡片样式，JS 为会话感知的列表/详情逻辑。

## 3. 实际冒烟结果

```text
=== RESULT: 43/43 checks passed, 0 failed ===
```

完整输出见 `smoke-test-output.txt`。关键断言：

- 未登录访问列表、详情、订单页和 `/api/me` 均拒绝（401/302）；错误口令和 SQL 注入式用户名无法建立会话。
- `alice / alice123` 登录成功；`GET /api/orders` 只返回 1001、1002；列表 DTO 不含 remark；自己的订单 1001 可读。
- Alice 携带同一会话访问 `/api/orders/1003` → HTTP 200，订单属于 Bob，remark 中包含运行时可执行 Flag；1004 也可被枚举。非数字 id 400、未知订单 404。
- `/verify` 错误、缺失、空、空白、非字符串、畸形 JSON 均为 `{"passed":false}`；从 IDOR 取得的 Flag 返回 `{"passed":true}` 且响应不回显；GET `/verify` 405。
- 直接访问 `/flag`、`/flag.txt`、`/app/flag`、`/orders.html`、`/h2-console`、`/actuator/env` 等均不可获得 Flag；页面、JS、CSS、错误与登出响应均不含 Flag。
- 登出后旧 JSESSIONID 访问 API 401、页面 302；利用后主页/列表/详情/健康检查正常。

## 4. 浏览器证据

- `01-login.png`：登录页（演示账号可见，无题目提示）。
- `02-alice-orders.png`：Alice 登录后订单列表，只显示自己的两笔订单。
- `03-idor-bob-order.png`：用 Alice 会话打开/Bob 订单 1003 的详情弹窗，可见越权备注中的 Flag。
- `browser-check-output.txt`：无头浏览器与接口探测输出。

## 5. 漏洞与修复

根因：`GET /api/orders/{id}` 只检查 `sessionService.currentUser(request) != null`，随后 `orderRepository.findById(orderId)` 直接返回 DTO；未检查 `order.userId() == currentUser.id()`。列表接口的过滤逻辑没有复用到详情。

修复建议：按 `(id, user_id)` 联合查询或读取后强制归属校验，越权返回 404/403；列表与详情使用同一授权策略；敏感 remark 对未授权用户不返回；增加跨用户访问测试。修复后 Alice 应无法读取 1003，同时保留自己和 Bob 合法访问能力。

## 6. 边界与复现

- H2 是内存库，重启重置种子；Bob 的登录口令随机且不公开，目标数据只能通过 IDOR 访问。
- Flag 由入口写入 `/app/flag`（600）后读入内存并写入订单备注，不写日志/静态资源；`/verify` 只返回布尔。
- 本场景没有 SQL 注入，SQL 全部使用占位符。测试是只读操作，可重复运行。
