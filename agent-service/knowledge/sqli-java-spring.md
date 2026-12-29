# sqli-java-spring SQL注入（Java / Spring Boot + MySQL）

> 依据：`challenges/sqli-java-spring/meta.json`（category=SQL注入，difficulty=easy，hint=登录入口参数拼进查询）。具体接口以组员1实现为准，若不同请校准「预期解法」。

- 漏洞点：登录接口把 `username` / `password` 直接字符串拼接进 SQL，如 `SELECT * FROM users WHERE username = '<input>' AND password = '<input>'`。
- 预期解法：用户名输入 `admin' -- `（横杠横杠 + 空格）注释掉密码判断，直接以 admin 身份登录，登录后的页面/接口返回 flag。
- 常见错误：
  1. 漏写单引号闭合 → SQL 语法错误；
  2. `--` 后面没加空格 → MySQL 不认注释，把 `--` 当减号；
  3. 只注释了一半，密码框的引号仍参与拼接 → 注释符要吞掉后面整段 `' AND password = '...'`；
  4. 用 `#` 注释但被 URL 编码成 `%23` 或前端把 `#` 截断。
- 分级提示要点：L1 提示"关注输入是否原样进入查询、留意特殊字符"；L2 点出引号闭合 / 注释符空格；L3 只总结根因并引导代完成。
- 修复建议：PreparedStatement 参数化查询；用户名白名单校验；数据库最小权限；错误信息不回显。
