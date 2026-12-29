# 加密机制失效：可预测的密码重置令牌（Go · Gin · math/rand）

> CNS-A《信息安全管理》课程设计 A 题 · 靶场场景 12（`crypto-go-gin`）
> OWASP Top 10:2025 **A04 加密机制失效** · CWE-338（使用密码学弱伪随机数生成器）
> 技术栈：Go 1.27 / Gin 1.13 / `math/rand`（刻意保留的弱随机数） · 难度 ★★★ · 单容器 128 MB

---

## 一、场景概览

**Polaris 账号中心** 是一个内部统一身份服务的演示站点：普通成员可以登录查看站内信箱，管理员登录后可在“管理控制台”看到当前实例的 Flag。管理员 `admin` 的口令在容器启动时随机生成、不落盘也不打印，唯一能重新进入管理员的途径是 **“忘记密码 → 站内信箱收取 6 位重置令牌 → 重置密码”**。

| 项目 | 说明 |
|---|---|
| 应用名 | Polaris 账号中心（Polaris Identity） |
| 端口 | 容器内 `8080`（compose 默认映射宿主 `8080`，可用 `HOST_PORT` 覆盖） |
| 演示账号 | `alice / alice123456`（普通成员）；`admin` 口令随机，页面不公布 |
| 漏洞点 | `src/token.go`：`issueResetToken()` 用 `math/rand` + **秒级 Unix 时间戳种子** 生成 6 位重置令牌 |
| 攻击目标 | 通过“自己的令牌”校准出 `令牌 = F(seed秒)` 后，预测 `admin` 的重置令牌，重置其口令并登录读取 Flag |
| 通关条件 | 登录管理员账号，读取管理控制台中的 `flag{...}` 并 `POST /verify` 通过校验 |
| 界面风格 | 与场景 1–11 一致的浅色卡片式后台（白底、靛蓝主色 `#4f46e5`、无框架原生 JS） |
| 难度 | ★★★（需要写一个小脚本枚举种子；不需要逆向二进制） |

### 界面风格

- 浅灰背景 `#f4f6f9` + 白色卡片 + 靛蓝主色，与 `cmdi-go-gin` / `idor-java-spring` 同一套视觉语言；
- 页面：登录页 `/`、忘记密码 `/forgot`、重置密码 `/reset`、控制台 `/console`（站内信箱 + 管理控制台）；
- 前端所有服务端数据都用 `textContent` 写入，不含 `innerHTML` 等 HTML 注入汇点，也不引入与场景目标无关的 XSS/CSRF 风险。

![Polaris 账号中心登录页](docs/evidence/01-polaris-login.png)

---

## 二、交付物清单

```text
crypto-go-gin/
├── Dockerfile                     # 多阶段构建：golang:1.27.5-bookworm → debian:bookworm-slim
├── docker-compose.yml             # 单服务 app，镜像 cns-range/crypto-go-gin:latest
├── docker/entrypoint.sh           # 以 uid 10001 写入 /flag（0600）、删除回退文件、unset FLAG、exec 应用
├── meta.json                      # 场景元数据（appService=app、appPort=8080、memoryLimit=128m、verifyPath=/verify）
├── flag.txt                       # 开发默认 flag（与 compose 默认值一致；生产由调度器注入）
├── .dockerignore / .gitignore
├── src/
│   ├── go.mod / go.sum            # Gin 1.13.0、golang.org/x/crypto（bcrypt），依赖版本锁定
│   ├── main.go                    # 路由、页面守卫、安全响应头、/healthz、/verify、healthcheck 子命令
│   ├── handlers.go                # 登录/退出/me/信箱/忘记密码/重置密码/管理员 Flag 接口
│   ├── store.go                   # 内存账号存储：bcrypt 口令、会话、令牌、信箱、失败计数与锁定
│   ├── token.go                   # ★ 故意漏洞：issueResetToken() 弱随机数令牌
│   └── web/                       # 浅色前端（index/forgot/reset/console + style.css + app.js）
├── scripts/smoke_test.py          # 端到端冒烟测试（仅 Python 标准库；攻击链调用 exploit/ Go 脚本）
├── exploit/predict_token.go       # 通关参考脚本（Go 标准库实现，可 go run 或 docker run golang 镜像）
└── docs/evidence/
    ├── 01-polaris-login.png       # Edge 无头浏览器实际渲染的登录页
    ├── smoke-test-output.txt      # 35/35 全通过（默认 flag）
    ├── custom-flag-exploit-output.txt  # 自定义 FLAG 实例的预测→重置→读取 Flag→/verify 输出
    ├── runtime-inspection.txt     # 非 root、/flag 权限、进程环境变量无 FLAG、日志无 flag
    └── verification-report.md     # 验证报告（构建、运行、攻击链、边界）
```

> 说明：`.dockerignore` 不打包 `docs/ scripts/ exploit/`；`exploit/` 只用于教学复现，不属于运行时镜像。

---

## 三、架构与启动流程

```text
浏览器 / 调度器
      │  HTTP :8080
      ▼
┌────────────────────────────── app 容器（uid 10001, 128MB, cap_drop ALL）────────────────────────────┐
│  Gin 路由                                                                                          │
│    GET  /            /forgot  /reset  /console（未登录 302 → /）   /static/*   /healthz           │
│    POST /api/login   /api/logout   /api/password/forgot   /api/password/reset   /verify           │
│    GET  /api/me      /api/mailbox  /api/admin/flag（仅 role=admin）                                │
│                                                                                                    │
│  store.go（内存态，无数据库）                                                                      │
│    users: alice(bcrypt 固定口令) / admin(bcrypt 随机口令，启动时生成后丢弃明文)                     │
│    sessions / mailboxes / resets / attempts（失败计数+锁定）                                       │
│    token.go: issueResetToken() = fmt.Sprintf("%06d", rand.New(rand.NewSource(time.Now().Unix())).Intn(1000000)) │
│                                                                                                    │
│  启动时读取 /flag（0600，属主 10001）→ 仅保存在内存，只有管理员会话访问 /api/admin/flag 才会返回   │
└────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

**启动顺序**：`docker/entrypoint.sh`（uid 10001）→ 读取 `FLAG` 环境变量（为空时回退镜像内 `/app/flag.txt`）→ 写入 `/flag`（`0600`）→ 删除 `/app/flag.txt` 并 `unset FLAG` → `exec /app/polaris`。应用从 `/flag` 读取 Flag，进程环境里没有 `FLAG`，日志中也不出现 Flag 值。

---

## 四、快速开始

```powershell
cd challenges\crypto-go-gin

# 构建并启动（默认宿主端口 8080；本次验证使用 18012）
docker compose -p crypto-test up -d --build

# 查看状态与日志
docker ps --filter name=crypto-test
docker logs crypto-test-app-1

# 浏览器访问
# http://127.0.0.1:8080       （演示账号 alice / alice123456）

# 健康检查
curl.exe -s http://127.0.0.1:8080/healthz
# {"service":"polaris-account","status":"UP"}

# 一键冒烟测试（含完整攻击链）
python scripts\smoke_test.py --base-url http://127.0.0.1:8080 --expected-flag "flag{dev_crypto_go_gin_2026}"

# 停止并销毁实例
docker compose -p crypto-test down
```

不同宿主端口并行启动：

```powershell
$env:HOST_PORT='18012'; docker compose -p crypto-test up -d
```

### 4.1 注入自定义 Flag（调度器等价操作）

```powershell
# PowerShell
$env:FLAG='flag{qa_crypto_custom_2026}'; $env:HOST_PORT='18022'
docker compose -p crypto-custom up -d
```

```bash
# Bash / Git Bash
FLAG='flag{qa_crypto_custom_2026}' HOST_PORT=18022 docker compose -p crypto-custom up -d
```

`entrypoint.sh` 会把注入值写入 `/flag`，应用的 `/verify` 与管理员控制台随之使用新值（已实测，见 `docs/evidence/custom-flag-exploit-output.txt`）。

### 4.2 调度器对接要点

| 项 | 值 |
|---|---|
| 构建上下文 | 场景目录（`docker-compose.yml` 同级的 `Dockerfile`） |
| 服务名 / 端口 | `app` / `8080` |
| 注入方式 | 环境变量 `FLAG` |
| 健康检查 | `GET /healthz` 返回 `{"status":"UP","service":"polaris-account"}`（compose 用 `/app/polaris healthcheck` 子命令） |
| 通关校验 | `POST /verify`，请求 `{"flag":"..."}`，响应 `{"passed":true|false}` |
| 资源 | `mem_limit: 128m`、`cpus: 1.0`、`pids_limit: 128`、`cap_drop: ALL`、`no-new-privileges` |

---

## 五、接口契约

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/` `/forgot` `/reset` | 登录、忘记密码、重置密码页面（静态 HTML） |
| GET | `/console` | 控制台页面；未登录 302 到 `/` |
| POST | `/api/login` | `{"username","password"}` → 200 并下发 `polaris_session`（HttpOnly、SameSite=Lax、30 分钟）；错误 401 |
| POST | `/api/logout` | 注销当前会话 |
| GET | `/api/me` | 当前会话用户 `{"user":{"username","displayName","role"}}`；未登录 401 |
| GET | `/api/mailbox` | 当前用户站内信箱，倒序 `{"messages":[{"id","subject","body","createdAt"}]}` |
| POST | `/api/password/forgot` | `{"username"}` → 200 一律返回“如果该账号存在，重置令牌已发送至该账号的站内信箱，10 分钟内有效。”（账号存在与否响应完全一致，不可枚举） |
| POST | `/api/password/reset` | `{"username","token","newPassword"}` → 200 成功；400 令牌无效/过期或新密码不合规（8–64 字符）；429 账号被临时锁定 |
| GET | `/api/admin/flag` | 仅 `role=admin` 的会话 → `{"flag":"flag{...}"}`；普通用户 403；未登录 401 |
| GET | `/healthz` | `{"status":"UP","service":"polaris-account"}` |
| POST | `/verify` | 通关校验，只返回 `{"passed":true|false}`，不回显期望值 |

### 5.1 重置密码正常流程示例

```powershell
# 1) 申请重置（alice 自己的账号）
curl.exe -s -X POST http://127.0.0.1:18012/api/password/forgot -H "Content-Type: application/json" -d '{\"username\":\"alice\"}'

# 2) 以 alice 登录并查看站内信箱（令牌只投递给账号本人）
curl.exe -s -c cookies.txt -X POST http://127.0.0.1:18012/api/login -H "Content-Type: application/json" -d '{\"username\":\"alice\",\"password\":\"alice123456\"}'
curl.exe -s -b cookies.txt http://127.0.0.1:18012/api/mailbox
# {"messages":[{"id":1,"subject":"【Polaris】密码重置令牌","body":"您申请了密码重置。本次重置令牌为 701825，10 分钟内有效，仅可使用一次。…","createdAt":"…"}]}

# 3) 提交令牌与新口令
curl.exe -s -X POST http://127.0.0.1:18012/api/password/reset -H "Content-Type: application/json" -d '{\"username\":\"alice\",\"token\":\"701825\",\"newPassword\":\"Alice@2026!\"}'
# {"message":"密码已重置，请使用新密码登录。"}
```

### 5.2 `/verify` 示例

```text
POST /verify {"flag":"flag{definitely_wrong}"}  → {"passed":false}
POST /verify {"flag":"flag{dev_crypto_go_gin_2026}"} → {"passed":true}
POST /verify {"flag":12345} / {} / 非法 JSON      → {"passed":false}
```

---

## 六、漏洞说明

### 6.1 漏洞位置与成因

`src/token.go`：

```go
// ⚠ 故意保留的漏洞（A04:2025 / CWE-338）
func issueResetToken() string {
	seed := time.Now().Unix()                                  // 秒级时间戳，攻击者可猜测
	r := rand.New(rand.NewSource(seed))                        // math/rand，非密码学安全
	return fmt.Sprintf("%0*d", resetTokenDigits, r.Intn(1000000)) // 6 位数字，空间仅 10^6
}
```

三个因素叠加使令牌**可预测**：

1. **弱随机源**：`math/rand` 是可复现的伪随机数生成器，输出完全由种子决定；种子空间只有“秒”这一维；
2. **低熵令牌**：6 位十进制数字只有 10^6 种取值；
3. **时间相关**：种子就是生成时刻的秒，攻击者知道自己发起请求的秒，只需要枚举前后几十个种子。

此外，因为种子只精确到秒，**同一秒内为不同账号生成的令牌完全相同**——这是弱随机数最直观的外部症状（实测中 `alice` 与 `admin` 在同一秒申请时得到过相同的 6 位令牌）。

### 6.2 为什么“正常防线”挡不住

应用本身并不是毫无防护，它已经做了这些：

| 防线 | 实现 | 对预测攻击是否有效 |
|---|---|---|
| 令牌 10 分钟过期 | `resetTokenTTL = 10 * time.Minute` | 无效：攻击者只需在 10 分钟内预测 |
| 令牌一次性 | `rec.Used = true`，成功后作废 | 无效：预测的是尚未使用的新令牌 |
| 同账号 10 分钟最多 5 次失败 | `maxResetFailures = 5` → 429 锁定 10 分钟 | **有效抑制在线爆破**（1 秒猜 1 个也需 2.7 小时），逼攻击者走离线预测 |
| 不区分“账号不存在/令牌错误”响应、忘记密码统一提示 | 防账号枚举 | 无效：`admin` 是公开存在的管理员账号 |
| bcrypt 存口令、会话 HttpOnly Cookie、CSP 等 | 与场景目标无关的加固 | 不改变令牌可预测性 |
| 口令随机生成、不落盘不打印 | `newStore()` 用 `crypto/rand` 生成 24 字节口令 | 无效：攻击者走的是“重置口令”而不是猜口令 |

关键认知：**限频 + 短有效期 + 一次性 都建立在“令牌不可预测”的假设上**；当令牌可预测时，这层防线只是让攻击者从“在线爆破”升级为“离线枚举种子 + 一次命中”。

### 6.3 攻击链（与 `exploit/predict_token.go` 一致）

1. 以 `alice` 登录，申请一次自己的重置，记录本机请求时刻 `t1`；
2. 从自己的站内信箱读到 6 位令牌 `T`；
3. 枚举种子 `s ∈ [t1-5, t1+5]`，计算 `F(s) = fmt.Sprintf("%06d", rand.New(rand.NewSource(s)).Intn(1000000))`，找到 `F(s0) == T`，得到服务器生成令牌时的秒 `s0` 与时钟偏移 `offset = s0 - t1`；
4. 对 `admin` 发起“忘记密码”，令牌进入 `admin` 的信箱（攻击者看不到），但生成时刻约为 `t2 + offset`；
5. 按候选种子（`t2+offset`、`+1`、`-1`、`+2`，最多 4 个，小于 5 次锁定阈值）计算令牌并提交 `/api/password/reset`；
6. 命中后 `admin` 口令被改为攻击者指定的新口令 → 登录 → `GET /api/admin/flag` 读取 Flag → `POST /verify`。

### 6.4 Flag 的暴露面

- Flag 只存在于 `/flag`（`0600`，属主 `uid 10001`）与应用进程内存；
- 进程环境中没有 `FLAG`（entrypoint 已 `unset`）；
- `/healthz`、`/`、静态资源、`/api/me`、`/api/mailbox` 均不返回 Flag；
- 只有携带 `role=admin` 会话的 `GET /api/admin/flag` 才返回 Flag；普通用户返回 403。

---

## 七、攻击步骤（已实测）

### 7.1 一键参考脚本（推荐）

```powershell
# 方式 A：Docker 里编译运行（本机无需安装 Go）
docker run --rm -v "${PWD}\exploit:/w" -w /w golang:1.27.5-bookworm `
  go run predict_token.go -base http://host.docker.internal:18012

# 方式 B：本机已安装 Go 1.27+
cd exploit; go run predict_token.go -base http://127.0.0.1:18012
```

实测输出（`docs/evidence/custom-flag-exploit-output.txt` 为自定义 FLAG 实例的同样流程）：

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

脚本参数：`-base` 实例地址、`-attacker-user/-attacker-pass` 校准用账号（默认 `alice/alice123456`）、`-target` 目标账号（默认 `admin`）、`-new-password` 重置后的新口令。

> 若两次请求跨了秒，脚本会按 `predicted → +1 → -1 → +2` 的顺序尝试候选种子（共 4 次，低于 5 次锁定阈值），仍能命中。

### 7.2 浏览器手动通关

1. 打开 `http://127.0.0.1:18012`，用 `alice / alice123456` 登录 → 进入“账号控制台” → 看到“站内信箱”为空、无管理控制台卡片；
2. 打开 `/forgot`，输入 `alice` → 提示“如果该账号存在，重置令牌已发送至该账号的站内信箱”；
3. 回到 `/console` 刷新 → 站内信箱出现“【Polaris】密码重置令牌”，记下令牌（例如 `701825`）与当前时间；
4. 用 7.1 的脚本（或自己写的种子枚举脚本）对 `admin` 预测并提交令牌；
5. 退出登录，用新口令以 `admin` 登录 → 控制台出现“管理控制台 / 实例 Flag”卡片 → 复制 `flag{...}`；
6. 把 Flag 提交到平台的 Flag 校验入口（后端转发到实例 `POST /verify`）。

### 7.3 一键冒烟测试

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18012 --expected-flag "flag{dev_crypto_go_gin_2026}"
```

覆盖 35 项检查：健康检查、页面与静态资源约束、未登录拦截（302/401）、角色隔离（403）、忘记密码不可枚举、**Go 参考脚本完整攻击链（预测→重置→读 Flag→/verify）**、`/verify` 负例与正例、令牌一次性与重放拒绝、弱口令不消耗令牌、连续 5 次失败触发 429 锁定、Flag 文件不可经 HTTP 读取。实测结果 `35/35 checks passed, 0 failed`（`docs/evidence/smoke-test-output.txt`）。

---

## 八、修复对照

### 8.1 安全令牌生成（文档对照，不应用到当前漏洞版）

```go
// 修复方式：crypto/rand 生成 >= 128-bit 随机令牌；数据库只保存哈希；短有效期 + 一次性 + 按账号限频
func issueResetTokenFixed() (plain string, hash []byte, err error) {
	buf := make([]byte, 32) // 256 bit
	if _, err = rand.Read(buf); err != nil { // crypto/rand，不是 math/rand
		return "", nil, err
	}
	plain = base64.RawURLEncoding.EncodeToString(buf)
	sum := sha256.Sum256([]byte(plain))
	return plain, sum[:], nil
}

func consumeTokenFixed(storedHash []byte, submitted string) bool {
	sum := sha256.Sum256([]byte(submitted))
	return subtle.ConstantTimeCompare(sum[:], storedHash) == 1 // 只比较哈希
}
```

配套要求：

- 数据库只存 `sha256(token)`，不存明文；重置成功后立即删除并记录使用时间；
- 有效期缩短（如 15 分钟）并绑定账号 + 请求来源；一次性使用；
- 按账号 + 按来源 IP 双向限频（滑动窗口 + 指数退避），触发阈值时**记安全日志并告警**；
- 重置成功后注销该账号全部会话并向账号邮箱发送“口令已变更”的通知（本靶场已实现注销会话，可作为对照点）；
- 任何“令牌/验证码/会话 ID”都禁止使用 `math/rand`、时间戳、自增序号等可预测来源。

### 8.2 修复后的回归验证建议

| 用例 | 期望 |
|---|---|
| 连续申请两次令牌 | 两次令牌完全不同，且与时间无关 |
| 预测脚本枚举种子 | 在任意时间窗口内都找不到匹配的种子（`exploit/predict_token.go` 报“没有找到匹配的种子”） |
| 重放已用令牌 | 400 |
| 超过阈值失败 | 429 且安全日志出现失败事件与告警 |
| 令牌熵 | 长度 ≥ 32 字符（≥128 bit），非纯数字 |

---

## 九、验证记录

| 验证项 | 结果 | 证据 |
|---|---|---|
| 镜像构建（`docker compose build`） | 成功，`cns-range/crypto-go-gin:latest` | 本次构建日志（golang:1.27.5-bookworm → debian:bookworm-slim） |
| 容器启动 / 健康检查 | `GET /healthz` → `{"status":"UP","service":"polaris-account"}` | `docs/evidence/smoke-test-output.txt` |
| 端到端冒烟测试 | **35/35 通过** | `docs/evidence/smoke-test-output.txt` |
| 默认 Flag 攻击链 | 预测令牌 → 重置 admin → 读 Flag → `/verify passed=true` | 同上（脚本输出在 “exploit/predict_token.go output” 段） |
| 自定义 Flag（`flag{qa_crypto_custom_2026}`） | 预测 → 重置 → 读取到自定义 Flag → `/verify passed=true` | `docs/evidence/custom-flag-exploit-output.txt` |
| 运行身份与权限 | `uid=10001(polaris)`；`/flag` 为 `-rw------- 10001:10001`；进程环境无 `FLAG`；`CapDrop=[ALL]`、`no-new-privileges`、Memory=134217728、PidsLimit=128 | `docs/evidence/runtime-inspection.txt` |
| 日志保密 | 容器日志中出现 `flag{` 的次数为 0 | `docs/evidence/runtime-inspection.txt` |

---

## 十、边界说明与注意事项

1. **仅限隔离教学环境**：本应用故意保留 CWE-338 弱随机数漏洞，禁止部署到公网或任何真实业务环境；实例使用 `cap_drop: ALL`、`no-new-privileges`、非 root（uid 10001）、128 MB 内存与 128 进程上限，仅本机回环/调度器内网可达。
2. **不做与本场景无关的加固**：没有引入 CSRF Token、HTTPS/HSTS（与场景 3/10 的取舍一致），避免把目标漏洞淹没在无关防护里；`/verify` 与管理员接口仍做了常量时间比较与不回显期望值。
3. **`exploit/` 属于教学复现材料**：只用于对本靶场实例复现攻击链，不得用于任何未授权系统；该目录不进入镜像（`.dockerignore` 已排除）。
4. **冒烟测试依赖 Docker 或 Go**：攻击链需要调用 Go 实现的种子枚举（Go 的 `math/rand` 源码算法不可在标准库外简单复刻）；`smoke_test.py` 默认用 `docker run golang:1.27.5-bookworm` 运行 `exploit/predict_token.go`，设置 `SMOKE_USE_LOCAL_GO=1` 可改用本机 Go。若两者都不可用，攻击链检查会记为 FAIL 而不是跳过。
5. **重复运行冒烟测试前请重建实例**：测试过程会修改 `alice` 与 `admin` 的口令（`admin → Polaris@2026!`、`alice → Alice@2026!`）并锁定 `alice`，属于一次性状态；`docker compose -p crypto-test down && docker compose -p crypto-test up -d` 即可恢复初始状态（应用无持久化卷）。
6. **同秒同令牌**：由于种子精确到秒，同一秒内为不同账号生成的令牌相同——这是合法的漏洞特征而非缺陷，已在此说明并在第六节解释。
