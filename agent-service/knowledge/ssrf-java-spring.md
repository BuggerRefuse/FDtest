# ssrf-java-spring SSRF（Java / Spring Boot）

> 已按 `challenges/ssrf-java-spring/README.md` 校准。入口：`GET /api/preview?url=...`（把 URL 交给服务端 curl，仅禁 `file://`）；compose 内网有 Redis 服务 `redis:6379`，flag 存在 Redis key `range:flag`。

- 漏洞点：预览接口不校验主机、端口、协议，可访问内网服务；flag 在 Redis 的 `range:flag` 里，HTTP 访问 Redis 不会直接返回 flag，需要用 `gopher://` 走 RESP 协议。
- 预期解法：
  ```
  GET /api/preview?url=gopher://redis:6379/_GET%20range%3Aflag%0D%0A
  ```
  （`gopher://` 后面的 `_` 后跟 RESP 原文，`%20` 空格、`%0D%0A` 回车换行），响应里 `$<len>` 之后的字符串就是 flag。
- 常见错误：
  1. 直接 `http://redis:6379/` 拿不到 flag（Redis 不是 HTTP 服务）；
  2. gopher 的 URL 编码没做：空格 `%20`、换行 `%0D%0A`、冒号 `%3A`，整个 payload 做一次 URL 编码；
  3. 用了 `127.0.0.1` 找不到 redis → 服务名是 `redis`；
  4. `file://` 被 `--proto` 排除了，别在这条路上耗。
- 分级提示要点：L1 服务端会替你去请求任意地址，它能访问哪些内网地址；L2 指出 redis 服务名与 gopher 协议；L3 总结。
- 修复建议：协议白名单（仅 http/https）；解析后 IP 禁止私有/回环段；禁止重定向或每跳重新校验；白名单域名；最小网络隔离。EOF
cat > xss-node-express.md <<'EOF'
