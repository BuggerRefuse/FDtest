# sqli-java-spring SQL注入（Java / Spring Boot + MySQL）

> 已按 `challenges/sqli-java-spring/README.md`（组员1 落地版本）校准。
> 入口：① `POST /login`（表单字段 username/password，接口返回 200/302）② `GET /api/assets?id=`（需先登录）。

- 漏洞点 1（登录绕过）：`AuthService.authenticate()` 把 username/password 字符串拼进 `SELECT ... WHERE username = '<u>' AND password = '<p>'`。
  - 预期 payload：`admin' or '1'='1`，密码任意（如 `whatever`）。原理：`AND` 优先级高于 `OR`，条件变成 `username='admin' OR ('1'='1' AND password='whatever')`，命中 admin 行。
  - 其他可用：`admin' -- `（`--` 后必须有空格）、`' OR 1=1 -- `、`admin' or '1'='1'#`。
- 漏洞点 2（UNION 拖 flag）：登录后的资产查询 `GET /api/assets?id=` 把 id 原样拼成 `SELECT id, asset_name, category, owner FROM assets WHERE id = <id>`；flag 在 `range_app.secret_flags`（`id=1` 的 `flag` 列，只有 2 列）。
  - 预期 payload：`-1 UNION SELECT 1,flag,3,4 FROM secret_flags-- -`（4 列对应资产查询，flag 出现在「资产名称」列）。
- 常见错误：
  1. `--` 后漏空格 → MySQL 不认注释；前端/表单提交时注意空格编码；
  2. UNION 列数不对 → 先用 `ORDER BY n` 探列数（本场景 4 列）；
  3. 登录绕过没成功还去测 UNION（`/api/assets` 需要 ADMIN 会话）；
  4. 用 `admin' -- ` 时忘记补空格导致 500 报错（可读回显的拼接 SQL 来调试）。
- 分级提示要点：L1 关注输入是否原样拼进查询/特殊字符；L2 指出引号闭合与 `-- ` 需要空格，或 UNION 列数；L3 只总结根因并引导代完成。
- 修复建议：JDBC `PreparedStatement` / MyBatis `#{}` 参数化；密码慢哈希（bcrypt/Argon2）不再明文比对；id 按数值类型绑定并校验；最小权限；错误信息不外泄。EOF
cat > cmdi-go-gin.md <<'EOF'
