# path-traversal-node-express 验证报告

> 验证日期：2026-12-29（Asia/Shanghai）
> 验证对象：`challenges/path-traversal-node-express`（DocHub 文档中心；路径遍历 / LFI，OWASP A01:2025 / CWE-22）
> 结论：**全部通过**。公开文档下载正常，而 `GET /download?file=../flag` 越出 `/app/docs` 读取 `/app/flag` 并从响应返回运行时 Flag；`/verify` 正反例通过，37/37 冒烟断言全部通过。

## 1. 环境与镜像

| 项目 | 值 |
|---|---|
| 宿主机 | Windows 11，Docker 29.10.2，Docker Compose v5.8.1 |
| 镜像 | `cns-range/path-traversal-node-express:latest`，327,573,754 字节（约 328MB / 312.4MiB），镜像 ID `sha256:dce8b0e6990b8ad745eb0329d4fbe8ccd8ef5d5b14c3e1f73ede8b443cd5defd` |
| 容器 | `cns-path-traversal-app-1`，项目 `cns-path-traversal`，宿主 `18009 → 3000`，healthy |
| 运行时 | Node.js 20.20.2、Express 4.21.2、EJS 3.1.10、Nginx 1.22.1（反向代理 3000 → Express 127.0.0.1:3001） |
| 资源/安全 | `user=1000:1000`，`mem_limit=256m`，`pids_limit=256`，`cap_drop=ALL`，`no-new-privileges`，`restart=no` |
| 测试命令 | `python scripts\smoke_test.py --base-url http://127.0.0.1:18009 --expected-flag "flag{dev_path_traversal_node_express_2026}"` |

## 2. 构建与运行

```powershell
$env:HOST_PORT = '18009'
docker compose -p cns-path-traversal up -d --build
docker compose -p cns-path-traversal ps
```

构建与启动成功，容器 healthy。首页由 Nginx 返回浅色 DocHub 页面，CSS/favicon 可加载；Nginx 带 CSP、nosniff、X-Frame-Options 等基础安全头，隐藏 `X-Powered-By`。

## 3. 实际测试结果

```text
=== RESULT: 37/37 checks passed, 0 failed ===
```

完整输出见 `smoke-test-output.txt`。关键验证：

- `/healthz` 200 且不泄露 Flag；首页列出 3 份公开资料（产品手册、培训资料、季度报告），无题目提示、Flag 表单或 `/verify` 入口；CSS/favicon 均 200。
- 3 份公开文档下载正常（正确 Content-Type、附件名与正文），公开文档不含 Flag；不存在文档 404、缺少/空/非字符串 `file` 参数 400。
- `/flag`、`/flag.txt`、`/app/flag`、`/static/flag`、`/static/flag.txt`、`/docs/flag` 均 404；公开资料也不能通过静态路径直出。
- `../flag`、`..%2Fflag`、`%2e%2e%2fflag`、绝对路径 `/app/flag` 均可读取到运行时 Flag（HTTP 200，附件名 `flag`，42 字节）；双重编码为 404（只做一次 URL 解码的正常行为）。
- 提取的 Flag 等于注入值；`/verify` 正确值 true、错误/缺失/空/非字符串/畸形 JSON 均 false；9 个 verify 响应均不回显 Flag。
- 利用后首页、公开文档下载、健康检查仍正常。

截图：[`01-dochub-home.png`](01-dochub-home.png)（DocHub 首页）、[`02-doc-not-found.png`](02-doc-not-found.png)（404 页面），均为 Edge 无头实际渲染。

## 4. 运行时与证据

- `runtime-inspection.txt`：容器非 root `uid=1000(node)`、无 Linux capabilities、`no-new-privileges`；`/app/flag` 为 `0600 node:node`，`/app`、`/app/docs` 为 root 只读目录，公开文档不可写。
- 容器只发布 18009→3000；Express 只监听 `127.0.0.1:3001`，不直接暴露。
- `http-probes.txt`、`edge-probes.txt` 记录正常下载、越权读取、编码变体、直接路径与错误响应。
- 自定义 Flag 实例 B（项目 `cns-path-traversal-custom`，端口 18019，`FLAG=flag{custom_path_traversal_instance_b_5e8a1f47}`）冒烟 37/37；B 拒绝开发默认值、A 拒绝 B 的值；B 已清理，主实例 A 保持运行。

## 5. 漏洞与修复

根因：`src/app.js` 的 `/download` 直接执行 `path.resolve(DOCS_DIR, requested)`，随后 `fs.stat`/`createReadStream` 读取该路径。缺少目录边界校验/白名单，`../flag` 从 `/app/docs` 上跳到 `/app/flag`；绝对路径参数也会替换基础目录。

修复：

1. 业务只允许按公开文档 ID 查白名单并映射到固定文件名，不接受任意路径。
2. 若必须拼接，使用 `path.resolve(base, userInput)` 后校验 `path.relative(base, resolved)` 不以 `..` 开头、不是绝对路径，并结合 `fs.realpath` 防符号链接。
3. 对非法/越界返回统一 404，不返回路径细节；Flag 不放在 Web 进程可读范围，进一步按权限/挂载隔离。
4. 加测试覆盖 `../`、URL 编码、绝对路径、符号链接、空字节/非字符串参数。

## 6. 边界与复现

- 运行材料、公开文档与截图均来自真实容器与 HTTP/浏览器检查，无 mock。
- 该漏洞只做本地文件读取（LFI），不包含 RCE；`/verify` 接收的是从文件读取响应中提取的 Flag。
- 主实例当前在 `18009` 且 healthy；冒烟测试是只读操作，可重复运行。自定义 Flag 临时实例 B 已验证并清理。
