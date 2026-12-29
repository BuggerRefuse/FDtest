# path-traversal-node-express 路径遍历（Node.js / Express）

> 依据：`meta.json`（category=路径遍历，difficulty=medium，hint=下载接口通过文件名读文件，跳出公开目录读 flag）。

- 漏洞点：下载接口 `res.sendFile(path.join(BASE, req.query.file))`，未限制目录跳出。
- 预期解法：`?file=../../flag` 或 `?file=../../../../flag`，按部署深度多试几层；若被过滤 `../`，尝试 `..%2f..%2f`、`....//....//flag`、绝对路径 `/flag`（`path.join` 不会重置，需要 `path.resolve` 或拼接生效时才行）。
- 常见错误：
  1. 层数不对 → 从 1 层到 6 层都试，或先读 `../package.json` 确认能跳出；
  2. 被 URL 解码两次导致过滤逻辑绕过不了 → 试编码、双写；
  3. flag 不在根目录 → 读 `/proc/self/environ` 或 `/app/flag` 等探测。
- 分级提示要点：L1 "文件名里能不能带路径分隔符？"；L2 指出 `../` 与编码绕过；L3 总结。
- 修复建议：`path.basename()` 取文件名 + 白名单；`path.resolve` 后校验结果以 base 目录开头；文件 id 映射而非真实路径。
