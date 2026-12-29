# csrf-java-spring CSRF（Java / Spring Boot）

> 依据：`meta.json`（category=CSRF，difficulty=medium，hint=修改资料的接口没校验请求来源，让已登录管理员触发一次状态变更）。

- 漏洞点：`/profile/update`（或同类"修改邮箱/个人资料"接口）只依赖登录态 Cookie/Session，没有 CSRF Token，也不校验 Origin/Referer。
- 预期解法：在可存 HTML 的入口（留言/反馈/个人简介）放一个自动提交的表单，指向修改资料接口，把管理员邮箱/展示名改成能带出 flag 的值；管理员 bot 登录后访问该页面自动提交。
  ```html
  <form action="http://场景地址/profile/update" method="POST">
    <input name="email" value="attacker@x.com"><input name="bio" value="pwned">
  </form><script>document.forms[0].submit()</script>
  ```
- 常见错误：
  1. 用了接口不接受的字段名或 GET，而接口只收 POST；
  2. 以为 `<script>` 一定执行，但管理员 bot 只看页面不执行脚本 → 优先用"自动提交表单"或 `<img src>` 触发 GET 型接口；
  3. 忘了管理员 bot 只会在特定页面/时间访问，需要等或触发"报告给管理员"按钮；
  4. 改完不知道去哪看结果（flag 往往出现在管理员视角的某页或通过改绑邮箱接收）。
- 分级提示要点：L1 "改资料接口信任了浏览器自动带上的凭证"；L2 指明表单自动提交 + 字段名；L3 引导代完成。
- 修复建议：同步 Token 模式 CSRF Token 或 SameSite=Lax/Strict Cookie；校验 Origin/Referer；敏感操作二次确认。
