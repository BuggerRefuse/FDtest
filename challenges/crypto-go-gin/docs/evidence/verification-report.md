# 场景 12 `crypto-go-gin` 验证报告

> 验证对象：加密机制失效 —— 可预测的密码重置令牌（Go · Gin · `math/rand`）
> 验证日期：2026-12-29 · 验证主机：Windows 11 + Docker Desktop（Linux 容器）
> 结论：**构建成功，容器正常运行，35/35 项冒烟检查通过，默认 Flag 与自定义 Flag 均被完整攻击链读出并通过 `/verify`。**
> 界面截图：[`01-polaris-login.png`](01-polaris-login.png)（Edge 无头浏览器实际渲染）。

## 1. 验证环境与镜像

| 项 | 值 |
|---|---|
| 构建命令 | `docker compose -f docker-compose.yml -p crypto-build build`（及 `docker build -t cns-range/crypto-go-gin:latest .`） |
| 构建阶段 | `golang:1.27.5-bookworm`（`go mod download` + `go build -trimpath -ldflags="-s -w"`） → `debian:bookworm-slim` |
| 运行镜像 | `cns-range/crypto-go-gin:latest` |
| 验证实例 | `HOST_PORT=18012`，`docker compose -p crypto-test up -d`；自定义 Flag 实例 `HOST_PORT=18022`，`FLAG=flag{qa_crypto_custom_2026}` |
| 构建期网络 | 仅 `go mod download` 需要访问模块代理；运行与攻击验证不依赖外网 |

## 2. 运行状态与权限（`docs/evidence/runtime-inspection.txt`）

| 检查 | 实测结果 |
|---|---|
| 进程用户 | `docker exec crypto-test-app-1 id` → `uid=10001(polaris) gid=10001(polaris) groups=10001(polaris)` |
| Flag 文件 | `-rw------- 1 10001 10001 28 /flag`（0600，仅应用用户可读） |
| 进程环境 | `/proc/1/environ` 中**没有** `FLAG`（entrypoint 已 `unset`） |
| 容器限制 | `User=10001:10001`、`Memory=134217728`、`PidsLimit=128`、`CapDrop=[ALL]`、`SecurityOpt=[no-new-privileges:true]` |
| 启动日志 | `[entrypoint] instance flag stored in /flag (value hidden, mode 600).` / `Polaris account center listening on :8080`；日志中 `flag{` 出现 0 次 |
| 健康检查 | `GET /healthz` → `{"service":"polaris-account","status":"UP"}`；compose healthcheck `/app/polaris healthcheck` 通过 |

## 3. 冒烟测试（`docs/evidence/smoke-test-output.txt`）

命令：

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18012 --expected-flag "flag{dev_crypto_go_gin_2026}"
```

结果：`=== RESULT: 35/35 checks passed, 0 failed ===`

| 分组 | 检查项（数量） | 结果 |
|---|---|---|
| 基础 | `/healthz` UP 且 service 正确；首页为浅色 Polaris 登录页；首页无题面/Hint/Flag/`/verify`；首页与健康检查不泄露 Flag（4） | 通过 |
| 前端 | `app.js` 仅 `textContent`、无 `innerHTML`/`eval` 等汇点；`style.css` 以 `text/css` 提供（2） | 通过 |
| 访问控制 | 未登录 `/console` → 302 `/`；`/api/me`、`/api/mailbox`、`/api/admin/flag` → 401（4） | 通过 |
| 登录与角色 | 错误口令 401；`alice/alice123456` 登录成功；`/api/me` 显示 `role=user`；`alice` 访问 `/api/admin/flag` → 403；控制台页面可见且管理员卡片 `hidden`；新 `alice` 信箱为空（6） | 通过 |
| 不可枚举 | 忘记密码对存在/不存在账号返回完全相同的提示（1） | 通过 |
| **攻击链** | `exploit/predict_token.go`（经 `docker run golang:1.27.5-bookworm`）预测 `admin` 令牌 → 重置口令 → 登录 → 读取控制台 Flag → `/verify passed=true`；读到 Flag 与期望值一致（2） | 通过 |
| `/verify` | 错误 Flag、缺失字段、空值、非字符串 → `passed:false`；正确 Flag → `passed:true`（5） | 通过 |
| 管理会话 | 用预测重置后的新口令登录 `admin` 成功；`/api/admin/flag` 返回同一 Flag（2） | 通过 |
| 令牌生命周期 | 信箱收到 6 位令牌；错误令牌 400；弱口令 400 且不消耗令牌；正确令牌 200；重放已用令牌 400；新口令可登录、旧口令失效（6） | 通过 |
| 限频锁定 | 失败累计 5 次后下一次返回 429，提示“已临时锁定，请 10 分钟后再试”（1） | 通过 |
| 静态资源 | `/flag`、`/flag.txt`、`/app/flag.txt` 均 404 且不含 Flag（1） | 通过 |

### 3.1 攻击链实测输出（摘录）

```text
[1] 已登录 alice，准备校准令牌生成序列
[2] 本账号收到的重置令牌 = 701825（本机请求时刻 1798559244 ~ 1798559244）
[3] 命中种子 seed=1798559244（本机时钟偏移 +0 秒）→ 令牌 = F(seed)
[4] 已对 admin 发起重置，按偏移预测其令牌生成秒 ≈ 1798559244
    尝试 token=701825 (seed=1798559244) -> HTTP 200 密码已重置，请使用新密码登录。
[5] admin 口令已重置为 Polaris@2026!
[6] 管理员登录成功，GET /api/admin/flag => flag{dev_crypto_go_gin_2026}
[7] /verify => passed=true
```

## 4. 自定义 Flag 交叉验证（`docs/evidence/custom-flag-exploit-output.txt`）

`FLAG=flag{qa_crypto_custom_2026}`、`HOST_PORT=18022` 启动独立实例后运行同一脚本：

```text
[2] 本账号收到的重置令牌 = 451172（本机请求时刻 1798559372 ~ 1798559372）
[3] 命中种子 seed=1798559372（本机时钟偏移 +0 秒）→ 令牌 = F(seed)
[5] admin 口令已重置为 Custom@2026!
[6] 管理员登录成功，GET /api/admin/flag => flag{qa_crypto_custom_2026}
[7] /verify => passed=true
```

说明：Flag 来自入口脚本写入的 `/flag`，随 `FLAG` 环境变量变化；`/verify` 与管理员接口同步使用新值。

## 5. 结论与已知边界

- 场景 12 的“弱随机数 → 令牌可预测 → 重置管理员口令 → 读取 Flag”完整链路在容器中真实可复现，且不需要任何超出实例 HTTP 接口的访问；
- 正常防线（10 分钟有效期、一次性令牌、同账号 5 次失败锁定 10 分钟）均按设计工作，只把攻击者从“在线爆破”引导到“离线枚举种子”；
- 冒烟测试会修改 `alice`、`admin` 口令并锁定 `alice`，重复验证前需 `docker compose down && up -d` 重置内存状态；实例无持久化卷；
- 由于种子精度为秒，同一秒内不同账号的令牌会相同，这是漏洞的固有表现，已在 README 第六节说明。
