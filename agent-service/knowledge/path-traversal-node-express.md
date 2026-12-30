# path-traversal-node-express 路径遍历（Node.js / Express）

> 依据 `meta.json`（category=路径遍历，difficulty=medium，hint=下载接口通过文件名读文件，跳出公开目录读 flag）。源码未落地，以下为预判。

- 漏洞点：下载接口把 `file` 参数拼进 `path.join(BASE, file)` 读文件，未限制跳出公开目录。
- 预期解法：`?file=../../flag`（按部署深度多试几层 `../`）；若被过滤 `../`，试 `..%2f..%2f`、`....//....//flag`、`..%252f`，或绝对路径 `/flag`（仅当代码用 `path.resolve` 拼接时有效）。
- 常见错误：
  1. 层数不对 → 先 `?file=../package.json` 确认能跳出，再逐层加 `../`；
  2. 被过滤没试编码/双写绕过；
  3. flag 不在根目录 → 试 `/app/flag` 或读 `/proc/self/environ` 探测。
- 分级提示要点：L1 「文件名里能不能带路径分隔符？」；L2 指出 `../` 与编码绕过；L3 总结。
- 修复建议：`path.basename()` 取文件名 + 白名单；`path.resolve` 后校验结果以基目录开头；用文件 id 映射而非真实路径。
