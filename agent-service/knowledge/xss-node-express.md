# xss-node-express 存储型XSS（Node.js / Express）

> 已按 `challenges/xss-node-express/README.md` 校准。入口：`POST /api/comments`（JSON `{"nickname","content"}`）或首页表单；flag 在管理员 Cookie `admin_flag`（非 HttpOnly）；回传接收端 `/collect?data=`，查看 `/api/collections`。

- 漏洞点：留言板用 EJS `<%- comment.content %>` 原样输出，存储型 XSS；每条新留言都会自动排队触发管理员审核机器人访问首页，机器人已登录并带 `admin_flag` Cookie。
- 预期解法：
  ```html
  <script>fetch('/collect?data=' + encodeURIComponent(document.cookie))</script>
  ```
  作为留言 content 提交（nickname 任意）→ 等约 3~6 秒机器人访问 → 查看 `GET /api/collections`（或 `/api/comments`、`/inbox`），从 `data` 里取 `admin_flag=...` 即 flag。
- 常见错误：
  1. 用了需要点击的写法（`onclick`）或 `javascript:` → 机器人只访问不点；应使用 `<script>` 或 `<img src=x onerror=...>`；
  2. 外带到外部收集服务（机器人容器访问不到）→ 回传到同源 `/collect`；
  3. 提交完立刻查 → 等 3~6 秒（可查 `GET /api/bot/status` 的 `state`）；
  4. 只回传 `document.cookie` 没编码 → `encodeURIComponent` 避免特殊字符截断。
- 分级提示要点：L1 你写的留言最终出现在谁的浏览器里；L2 脚本要自动执行并把 Cookie 带回同源 `/collect`；L3 总结。
- 修复建议：模板输出转义（`<%= %>` 或转义函数）；CSP 禁内联脚本；Cookie 加 `HttpOnly`；录入端白名单清洗。EOF
