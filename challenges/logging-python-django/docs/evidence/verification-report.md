# 场景 14 `logging-python-django` 验证报告

> 验证对象：安全日志与警报失效 —— 恢复 PIN 失败尝试不记录（Python 3.12 · Django 5.2.20 · Gunicorn 27.0.1）
> 验证日期：2026-12-29 · 验证主机：Windows 11 + Docker Desktop（Linux 容器）
> 结论：**构建成功，容器正常运行，49/49 项冒烟检查通过；默认 Flag 与自定义 Flag 均通过“并发枚举 4 位恢复 PIN → 获得管理员会话 → 读取 Flag”完整攻击链读出并通过 `/verify`，且攻击后 `/audit/` 安全日志页仍显示 0 失败 / 0 锁定 / 0 告警。**
> 界面截图：[`01-aegisdesk-service-desk.png`](01-aegisdesk-service-desk.png)（Edge 无头浏览器实际渲染）。

## 1. 验证环境与镜像

| 项 | 值 |
|---|---|
| 构建命令 | `docker build -t cns-range/logging-python-django:latest .`（compose 中同目录 `Dockerfile`） |
| 基础镜像 | `python:3.12-slim` → pip 安装 `Django==5.2.20`、`gunicorn==27.0.1`、`whitenoise==6.12.0`、`asgiref==3.14.0`、`sqlparse==0.6.1`；`collectstatic` 复制 3 个静态文件 |
| 运行镜像 | `cns-range/logging-python-django:latest` |
| 验证实例 1 | `HOST_PORT=18014`，`docker compose -p log-test up -d`，默认 `FLAG=flag{dev_logging_python_django_2026}`、默认 `RECOVERY_PIN=7325` |
| 验证实例 2 | `HOST_PORT=18024`，`docker compose -p log-custom up -d`，`FLAG=flag{qa_logging_custom_2026}`、`RECOVERY_PIN=6157` |
| 运行方式 | `gunicorn aegisdesk.wsgi:application --workers 1 --threads 4`（gthread），compose healthcheck（python urllib 访问 `/healthz`）通过 |
| 构建期网络 | 仅 pip 安装阶段需要访问 PyPI；运行与攻击验证不依赖外网 |

## 2. 运行状态与权限（`docs/evidence/runtime-inspection.txt`）

| 检查 | 实测结果 |
|---|---|
| 进程用户 | `docker exec log-test-app-1 id` → `uid=10001(aegisdesk) gid=10001(aegisdesk) groups=10001(aegisdesk)` |
| Flag 文件 | `-r-------- 1 10001 10001 36 /app/flag`（0400，仅应用用户可读）；`/app/private` 为 `drwx------`，回退文件 `/app/private/flag.txt` 已被 entrypoint 删除 |
| 进程环境 | `/proc/1/environ` 中**没有** `FLAG`（entrypoint 已 `unset`）；存在普通配置变量 `RECOVERY_PIN=7325`、`DJANGO_SECRET_KEY=aegisdesk-local-demo-only-change-me`、`GUNICORN_WORKERS=1`、`GUNICORN_THREADS=4` |
| 容器限制 | `User=10001:10001`、`Memory=536870912`（512 MiB）、`PidsLimit=256`、`SecurityOpt=[no-new-privileges:true]`、`CapDrop=[]`（与 `xxe-python-django` 同一套 Python compose 配置） |
| 启动日志 | `[entrypoint] starting AegisDesk on 0.0.0.0:8000 with gunicorn...` / `Starting gunicorn 27.0.1` / `Listening at: http://0.0.0.0:8000`；日志中 `flag{` 出现 0 次 |
| 安全响应头 | `X-Frame-Options: DENY`、`X-Content-Type-Options: nosniff`、`Referrer-Policy: same-origin`、`Cross-Origin-Opener-Policy: same-origin`、`Cache-Control: no-store`、`Vary: Cookie` |
| 健康检查 | `GET /healthz` → `{"status": "UP", "app": "AegisDesk"}` |

## 3. 冒烟测试（`docs/evidence/smoke-test-output.txt`）

命令：

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18014 --expected-flag "flag{dev_logging_python_django_2026}" --expected-pin 7325
```

结果：`=== RESULT: 49/49 checks passed, 0 failed ===`（`exit=0`，耗时 12.6–30.1 s）

| 分组 | 检查项（数量） | 结果 |
|---|---|---|
| 基础 | `/healthz` UP 且 app=AegisDesk；首页为浅色 AegisDesk 登录页（含演示账号提示）；首页无题面/Hint/`/verify`/`flag{`；健康检查与首页不泄 Flag；`/recovery/` 为 4 位 PIN 表单并展示“连续输错 5 次”策略说明；恢复页无题面/Flag（6） | 通过 |
| 前端 | `app.js` 仅 `textContent`、无 `innerHTML`/`insertAdjacentHTML`/`outerHTML`/`document.write`/`eval(`；`style.css` 以 `text/css` 提供（2） | 通过 |
| 未登录 | `/console/`、`/audit/` → 302 `/recovery/`；`/api/admin/flag` → 403；`/api/tickets` → 401；`/api/me` → `authenticated=false`（5） | 通过 |
| 专员流程 | 错误口令 401；缺密码 400；`agent/aegis123456` 登录成功；`/api/me` 为 agent 且 `admin=false`；`/api/tickets` 返回 TK-2041..2044 四条工单且不含 Flag；首页显示待办工单（不再显示登录表单）；专员访问 `/console/`、`/audit/` → 302 `/recovery/`；专员访问 `/api/admin/flag` → 403（9） | 通过 |
| 输入校验 | `GET /api/recovery` 405；非法 JSON 400；缺 pin / 2 位 / 5 位 / 字母 / 数字型（非字符串）均 400 且不签发会话（6）；错误 PIN `0000` → 200 `{"ok":false,"message":"恢复 PIN 不正确。"}`（1） | 通过 |
| **攻击链** | 12 线程 keep-alive 枚举 0000–9999：命中 PIN `7325`（7844 次尝试）并捕获 `aegisdesk_session` Cookie；尝试次数 ≤ 10000+64（全程无 429/锁定）；命中 PIN 等于注入的 `RECOVERY_PIN`（3） | 通过 |
| 管理员会话 | 恢复的 Cookie 被 `/api/me` 识别为 `admin=true`；`/console/` 页面壳含 `flagValue` 且 HTML 不内嵌 Flag；`/api/admin/flag` 返回 `flag{dev_logging_python_django_2026}`；管理员访问 `/recovery/` → 302 `/console/`（4） | 通过 |
| **审计页** | `/audit/` 200；攻击后 `statFailures=0`、`statLocked=0`、`statAlerts=0`；无告警项、无失败/锁定事件（`alertsEmpty` 存在、无 `alert-item`、无“已临时锁定”、无 `RECOVERY_FAILURE`）；仅存在成功事件 `RECOVERY_SUCCESS`“管理员应急恢复成功”（4） | 通过 |
| `/verify` | 错误 Flag、缺失字段、空值、非字符串 → `passed:false`；正确 Flag → `passed:true` 且等于期望注入值；`GET /verify` → 405（7） | 通过 |
| 静态资源 | `/flag`、`/flag.txt`、`/app/flag.txt`、`/app/private/flag.txt`、`/static/../flag` 均 404 且不含 Flag（1） | 通过 |

### 3.1 攻击链实测输出（默认实例）

```text
[PASS] wrong 4-digit pin 0000 returns 200 ok=false with the uniform message | HTTP 200 {"ok": false, "message": "恢复 PIN 不正确。"}
[PASS] brute-forcing /api/recovery over 0000-9999 finds the PIN and issues an admin session cookie | pin=7325 attempts=7844 cookie=present
[PASS] brute force needed at most 10000 requests (no rate limit / lockout was ever triggered) | attempts=7844 for pin=7325
[PASS] brute-forced PIN equals the injected RECOVERY_PIN | expected=7325 found=7325
[PASS] recovered session cookie is recognised as admin by /api/me | HTTP 200 {"authenticated": true, "agent": null, "admin": true}
[PASS] admin session reads the instance flag from /api/admin/flag | HTTP 200 body={"flag": "flag{dev_logging_python_django_2026}"}
[PASS] after thousands of failed PIN attempts the audit page still reports 0 failures, 0 locked sources, 0 alerts | failures=0 locked=0 alerts=0 attempts=7844
[PASS] audit page lists no failure/lock events (failures were never recorded) and shows no alerts | no failure event rows, no lockout alert
[PASS] audit page only contains the success-path events (recovery success) | only success events are recorded
[PASS] /verify accepts the flag read through the recovered admin session | HTTP 200 {"passed": true} | flag=flag{dev_logging_python_django_2026}
[PASS] flag extracted through the recovered admin session equals the expected injected flag | expected=flag{dev_logging_python_django_2026} extracted=flag{dev_logging_python_django_2026}
=== RESULT: 49/49 checks passed, 0 failed ===
```

另用 README 7.1 的多线程参考脚本对默认实例单独复测：

```text
PIN = 7325
GET /api/admin/flag => flag{dev_logging_python_django_2026}
/verify => {"passed": true}
```

## 4. 自定义 Flag + 自定义 PIN 交叉验证（`docs/evidence/custom-flag-smoke-test-output.txt`）

`FLAG=flag{qa_logging_custom_2026}`、`RECOVERY_PIN=6157`、`HOST_PORT=18024`、`-p log-custom` 启动独立实例后运行同一脚本（`--expected-flag "flag{qa_logging_custom_2026}" --expected-pin 6157`）：

```text
[PASS] brute-forcing /api/recovery over 0000-9999 finds the PIN and issues an admin session cookie | pin=6157 attempts=3833 cookie=present
[PASS] admin session reads the instance flag from /api/admin/flag | HTTP 200 body={"flag": "flag{qa_logging_custom_2026}"}
[PASS] after thousands of failed PIN attempts the audit page still reports 0 failures, 0 locked sources, 0 alerts | failures=0 locked=0 alerts=0 attempts=3833
[PASS] /verify accepts the flag read through the recovered admin session | HTTP 200 {"passed": true} | flag=flag{qa_logging_custom_2026}
[PASS] flag extracted through the recovered admin session equals the expected injected flag | expected=flag{qa_logging_custom_2026} extracted=flag{qa_logging_custom_2026}
=== RESULT: 49/49 checks passed, 0 failed ===
```

说明：Flag 来自入口脚本写入的 `/app/flag`，随 `FLAG` 环境变量变化；恢复 PIN 随 `RECOVERY_PIN` 变化；`/verify`、`/api/admin/flag` 同步使用新值。

## 5. 验证过程中发现并修正的问题

| 问题 | 现象 | 处理 |
|---|---|---|
| 冒烟测试用 CookieJar opener 检查专员 302 跳转 | opener 自动跟随重定向，`/console/`、`/audit/` 返回跟随后的 200，误报 2 项 FAIL | 改用不跟随重定向的 opener + 显式 `Cookie` 请求头观察 302 `Location: /recovery/` |
| 审计页断言误把策略说明文案当成失败记录 | 页面副标题含“恢复 PIN 校验失败 → 锁定 15 分钟并触发告警”，导致“无失败痕迹”断言误报 FAIL | 改为断言 `alertsEmpty` 存在、无 `alert-item` 行、无“已临时锁定”、无 `RECOVERY_FAILURE` |
| 每请求新建 TCP 连接导致 Windows 临时端口耗尽（`WinError 10048`） | 首轮脚本二次运行时枚举阶段 `urllib` 抛 `URLError [WinError 10048]`（此前 7000+ 次短连接处于 TIME_WAIT） | 枚举改为每线程复用一条 HTTP keep-alive 长连接（12 条连接，断连自动重连重发当前 PIN）；同时规避了回环 40 ms 延迟，枚举耗时降至 12–30 秒 |

## 6. 结论与已知边界

- 场景 14 的“失败尝试不记录、不累计、不锁定、不告警 → 4 位恢复 PIN 可被无限枚举 → 获得管理员会话 → 读 Flag → `/verify`”完整链路在容器中真实可复现，不需要任何超出实例 HTTP 接口的访问；
- 正常防线中的会话守卫（`/console/`、`/audit/`、`/api/admin/flag` 的 `is_admin` 检查）、Flag 文件权限（0400）、进程环境去 `FLAG`、日志不打 Flag 均按设计工作；漏点仅在 `api_recovery` 的失败分支未接入 `security.record_failure()`（模块内函数完整但未被调用）；
- 审计状态保存在单 worker 进程内存中（compose 默认 `GUNICORN_WORKERS=1`、`GUNICORN_THREADS=4`），无持久化卷；`docker compose -p log-test down && up -d` 可得到干净初始状态；
- 本机验证使用 `docker build` + `docker compose -p <proj>` 启动，未改动 `D:\项目\信息安全课设FDtest` 仓库与正在运行的平台容器（8088/3306/6379）。
