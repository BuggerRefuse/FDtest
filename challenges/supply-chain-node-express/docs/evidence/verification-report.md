# supply-chain-node-express 验证报告

> 验证日期：2026-12-29（Asia/Shanghai）
> 验证对象：`challenges/supply-chain-node-express`（衡云报表脚本工作台；软件供应链失效，OWASP A03:2025 / CWE-1395）
> 结论：**全部通过**。应用锁定旧版 `vm2@3.9.19`，真实 CVE-2023-37466 PoC 在 Node.js 20.20.2 上逃逸 vm2，执行宿主 `child_process` 读取 `/app/flag` 并从 stdout 返回；`/verify` 正反例通过，32/32 冒烟断言全部通过。

## 1. 环境与镜像

| 项目 | 值 |
|---|---|
| 宿主机 | Windows 11，Docker 29.10.2，Docker Compose v5.8.1 |
| 镜像 | `cns-range/supply-chain-node-express:latest`，约 305MB，镜像 ID `df81462b5dbf` |
| 容器 | `cns-supply-chain-app-1`，项目 `cns-supply-chain`，宿主端口 `18011 → 3000`，healthy |
| 运行时 | Node.js 20.20.2，Express 4.22.3，vm2 3.9.19（package-lock 锁定） |
| 资源/安全 | `user=10001:10001`，`mem_limit=256m`，`pids_limit=128`，`cap_drop=ALL`，`no-new-privileges`，`restart=no` |
| 测试命令 | `python scripts\smoke_test.py --base-url http://127.0.0.1:18011 --expected-flag "flag{dev_supply_chain_node_express_2026}"` |

## 2. 构建与启动

```powershell
$env:HOST_PORT = '18011'
docker compose -p cns-supply-chain up -d --build
docker compose -p cns-supply-chain ps
```

镜像构建成功，容器 healthy；`/healthz` 返回 `{"status":"UP","app":"UP","service":"report-script-studio"}`。首页、CSS、JS、favicon 均返回 200，页面使用 `textContent` 渲染结果，无额外 HTML 注入汇点。

## 3. 实际测试结果

```text
=== RESULT: 32/32 checks passed, 0 failed ===
```

完整原始输出见 `smoke-test-output.txt`。关键验证：

- 健康检查/首页/静态资源可访问、CSP/nosniff 等头存在、页面与静态资源不含 Flag。
- `1 + 1` 返回 `result="2"`；`console.log(2)` 输出 `2`；订单聚合脚本输出订单数与合计；正常错误被捕获；死循环 3 秒被终止，服务不崩溃。
- 默认 `vm2@3.9.19` 中 `process`、`require`、`module`、`global` 均为 undefined；直接 `process.env.FLAG` 得到 ReferenceError 且不泄露 Flag。
- 空/非字符串/超长脚本 400，畸形 JSON 400，GET `/api/run` 404；`/verify` 对错误/缺失/空/非字符串/畸形 JSON 均为 `{"passed":false}`。
- 执行公开 CVE-2023-37466 逃逸 PoC，stdout 返回 `flag{dev_supply_chain_node_express_2026}`（与注入值一致），`/verify` 正确值为 true 且不回显；利用后 `1 + 1` 与健康检查仍正常。
- `/flag`、`/flag.txt`、`/app/flag`、`/static/../flag` 等直接访问均 404；未从静态目录读出 Flag。

## 4. 供应链证据

- `dependency-audit.txt`：`package-lock.json` 锁定 express 4.22.3、vm2 3.9.19；`npm audit --omit=dev` 显示 vm2 多个 critical 公告（最高 CVSS 9.8），其中包含 CVE-2023-37466（Promise `@@species` 绕过）、`GHSA-cchq-frgv-rjh5` 等。vm2 的修复路径为移除/替换，不应把同进程 JS 沙箱作为生产安全边界。
- `runtime-inspection.txt`：容器用户 uid 10001、内存 256m、pids 128、`cap_drop=ALL`、`no-new-privileges`、`/app/flag` 0600；Node PID1 的 `env.FLAG` 已被应用删除。
- `escape-context-check.txt`：逃逸成功后确认宿主进程 `process.env.FLAG` 为 undefined，说明直接读环境变量不可用，必须通过逃逸后的 `child_process` 读取 `/app/flag`。

## 5. 漏洞与修复

根因：Supply Chain（依赖被弃用且存在已知 CVE-2023-37466）叠加“把 vm2 同进程 JS 沙箱当成安全边界”。`src/lib/sandbox.js` 每请求使用 `new VM()`，但版本固定为 3.9.19；Promise handler sanitization 可被 `@@species` 绕过，攻击者取得宿主异常 → `process` → `child_process.execSync('cat /app/flag')`，经 console 桥接输出。

修复：

1. 从依赖中移除 vm2（优先独立进程/容器/微虚拟机等 OS 级隔离），不要只把锁版本升级到 3.10.0 后继续信任同进程沙箱。
2. 沙箱执行器不挂载业务 Secret；Flag 放到独立校验服务，网络、文件系统、进程能力最小化。
3. package-lock 完整性校验、私有可信 registry、SBOM、持续 SCA/OSV 扫描、CI 高危门禁；禁止执行不可信 postinstall。
4. 对执行节点做短生命周期、CPU/内存/PID/时长限制，关闭不必要出网；将正常脚本表达式验证迁移到隔离执行器。

## 6. 复现与边界

- 当前主实例保持运行在 `18011` 且 healthy；由于测试只读取 Flag 与执行无副作用 PoC，可重复运行。
- 自定义 Flag 测试实例曾以 `HOST_PORT=18021`（README/脚本中记录）验证隔离，测试后已清理；主实例使用开发默认 Flag。
- 该漏洞会以应用用户 uid 10001 在宿主 Node 进程内执行任意代码，属于本教学场景的预期结果；只允许在本地隔离容器中使用。
