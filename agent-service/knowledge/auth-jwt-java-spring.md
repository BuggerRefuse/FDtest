# auth-jwt-java-spring 身份验证失效（JWT 验签绕过，Java / Spring Boot）

> 依据 `meta.json`（category=身份验证失效，difficulty=medium，OWASP 2025 A07，hint=管理接口信任 JWT 中的角色声明，尝试构造签名无效但角色为 admin 的令牌）。源码未落地，以下为预判。

- 漏洞点：服务端只解码 JWT 的 payload 不做验签（或接受 `alg:none`），且直接信任 payload 里的 role 声明做权限判断。
- 预期解法：先用自己账号登录拿一个正常 token，解码看 payload 字段名（如 `sub/username/role/exp`）；再伪造：
  - header `{"alg":"none","typ":"JWT"}`（或把原 alg 改 `none`），payload 里 `role` 改成 `admin`（或 `ADMIN`），第三段签名留空；用 Base64URL（去掉 `=`）拼接 `header.payload.`，带它访问管理接口拿 flag。
  - 若服务端仍验签但密钥弱，可试 `HS256` 弱密钥爆破或算法混淆（RS256→HS256）。
- 常见错误：
  1. Base64URL 没去掉末尾 `=` 或用了标准 Base64 的 `+` `/`；
  2. `alg` 大小写不对 / 服务端要求保留签名段占位；
  3. payload 里角色值大小写不对（看正常 token 或前端返回的 role 写法）；
  4. 用了旧 token 的 `exp` 已过期 → 重新登录拿新 token 再改。
- 分级提示要点：L1 「服务端拿到 token 后有没有验证签名？」；L2 指出 `alg:none`/修改 role 声明；L3 总结。
- 修复建议：服务端固定算法白名单并强制验签（拒绝 `none`）；角色以服务端数据库为准而非 token 声明；密钥足够强、设过期与吊销。
