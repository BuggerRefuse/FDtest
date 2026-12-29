# 场景 15 `exceptional-go-gin` 验证报告

> 验证对象：异常条件处理不当 —— 失败开放（Go · Gin · `strconv.Atoi` 错误被忽略）
> 验证日期：2026-12-29 · 验证主机：Windows 11 + Docker Desktop（Linux 容器）
> 结论：**构建成功，容器正常运行，32/32 项冒烟检查通过；默认 Flag 与自定义 Flag 均通过“畸形任务编号 → 回退系统任务 → 读取 Flag → `/verify`”完整链路验证。**
> 界面截图：[`01-flowdesk-login.png`](01-flowdesk-login.png)（Edge 无头浏览器实际渲染）。

## 1. 验证环境与镜像

| 项 | 值 |
|---|---|
| 构建命令 | `docker build -t cns-range/exceptional-go-gin:latest .` / `docker compose -p exc-test up -d` |
| 构建阶段 | `golang:1.27.5-bookworm`（`go mod download` + `go build -trimpath -ldflags="-s -w"`）→ `debian:bookworm-slim` |
| 运行镜像 | `cns-range/exceptional-go-gin:latest` |
| 验证实例 | 默认 Flag：`HOST_PORT=18015`，`-p exc-test`；自定义 Flag：`HOST_PORT=18025`，`FLAG=flag{qa_exceptional_custom_2026}`，`-p exc-custom` |

## 2. 运行状态与权限（`docs/evidence/runtime-inspection.txt`）

| 检查 | 实测结果 |
|---|---|
| 进程用户 | `uid=10001(flowdesk) gid=10001(flowdesk) groups=10001(flowdesk)` |
| Flag 文件 | `-rw------- 1 10001 10001 33 /flag`（0600） |
| 进程环境 | `/proc/1/environ` 中**没有** `FLAG` |
| 容器限制 | `User=10001:10001`、`Memory=134217728`、`PidsLimit=128`、`CapDrop=[ALL]`、`SecurityOpt=[no-new-privileges:true]` |
| 启动日志 | `[entrypoint] instance flag stored in /flag (value hidden, mode 600).` / `FlowDesk task center listening on :8080 (release mode)`；日志中 `flag{` 出现 0 次 |
| 健康检查 | `GET /healthz` → `{"service":"flowdesk-tasks","status":"UP"}` |

## 3. 冒烟测试（`docs/evidence/smoke-test-output.txt`）

命令：

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18015 --expected-flag "flag{dev_exceptional_go_gin_2026}"
```

结果：`=== RESULT: 32/32 checks passed, 0 failed ===`

| 分组 | 检查项（数量） | 结果 |
|---|---|---|
| 基础 | `/healthz` UP 且 service 正确；首页为浅色 FlowDesk 登录页；首页无题面/Hint/Flag/`/verify`；首页与健康检查不泄露 Flag（4） | 通过 |
| 前端 | `app.js` 仅 `textContent`、无 `innerHTML` 等汇点；`style.css` 以 `text/css` 提供（2） | 通过 |
| 访问控制 | 未登录 `/console` → 302 `/`；`/api/me`、`/api/tasks`、`/api/tasks/1`、`/api/tasks/not-a-number` → 401 且不泄露（5） | 通过 |
| 登录 | 错误口令 401；`dev/dev123456` 登录成功；`/api/me` 返回 `id=1, role=developer`；控制台页面可见（4） | 通过 |
| 任务列表 | 仅返回 dev 的 4 条业务任务（id 1–4）；列表条目无 `result` 字段、无 `flag{`；状态覆盖 SUCCESS/RUNNING/FAILED（3） | 通过 |
| 正常详情与归属校验 | `/api/tasks/1` 返回执行结果且不含 Flag；`/api/tasks/0` → 403（直接访问系统任务被拒）；`/api/tasks/999` → 404（3） | 通过 |
| **攻击链** | `not-a-number`、`1.5`、`99999999999999999999` 三种畸形编号均返回 200、`task.id=0`、`result` 中提取到 `flag{...}`（3） | 通过 |
| `/verify` | 错误 Flag、缺失字段、空值、非字符串 → `passed:false`；正确 Flag → `passed:true`；提取值等于注入值（6） | 通过 |
| 静态资源 | `/flag`、`/flag.txt`、`/app/flag.txt` 均 404 且不含 Flag（1） | 通过 |

### 3.1 关键响应摘录

```text
GET /api/tasks/1                → 200 {"task":{"id":1,"title":"每日备份校验",…,"result":"backup verify: 3/3 shards ok\nchecksum: verified\nelapsed: 4.2s"}}
GET /api/tasks/0                → 403 {"error":"无权查看该任务。"}
GET /api/tasks/999              → 404 {"error":"任务不存在。"}
GET /api/tasks/not-a-number     → 200 {"task":{"id":0,"title":"系统初始化任务","owner":"system","result":"…[ok] 装载实例密钥: flag{dev_exceptional_go_gin_2026}…"}}
```

## 4. 自定义 Flag 交叉验证（`docs/evidence/custom-flag-smoke-test-output.txt`）

`FLAG=flag{qa_exceptional_custom_2026}`、`HOST_PORT=18025` 独立实例：

```text
[PASS] malformed task id `not-a-number` falls back to system task id=0 and leaks the flag | HTTP 200 task.id=0 flag=flag{qa_exceptional_custom_2026}
[PASS] flag extracted through the exception path equals the expected injected flag | expected=flag{qa_exceptional_custom_2026} extracted=flag{qa_exceptional_custom_2026}
[PASS] /verify accepts the flag read through the exception path | HTTP 200 {"passed":true} | flag=flag{qa_exceptional_custom_2026}
=== RESULT: 32/32 checks passed, 0 failed ===
```

## 5. 结论与已知边界

- “非法任务编号 → `strconv.Atoi` 失败 → 回退 `id=0` 系统任务并跳过归属校验 → 读取 Flag”链路真实可复现；正常路径（列表、`/api/tasks/0`、`/api/tasks/999`、未登录）均按设计拦截，学生必须真正走到异常分支；
- 本场景状态只读，冒烟测试可重复执行；
- `/api/tasks/`（尾斜杠）不匹配 `:id`，返回 404，属 Gin 路由正常行为，不构成额外漏洞。
