# csrf-java-spring CSRF（Java / Spring Boot）

> 依据 `meta.json`（category=CSRF，difficulty=medium，hint=修改资料的接口没校验请求来源，让已登录管理员触发状态变更）。该场景源码尚未落地，以下为预判，组员1 实现后需校准。

- 漏洞点：修改资料接口（如 `POST /profile/update`）只依赖登录态 Cookie/Session，没有 CSRF Token，也不校验 Origin/Referer。
- 预期解法：在可存 HTML 的入口（留言/反馈/个人简介）放一个自动提交表单，指向修改资料接口，把管理员资料改掉（例如改绑邮箱/把资料改成带出信息的内容）；管理员 bot 登录后访问该页面自动提交。
  ```html
  <form action="/profile/update" method="POST">
    <input name="email" value="attacker@example.com"><input name="bio" value="pwned">
  </form><script>document.forms[0].submit()</script>
  ```
- 常见错误：
  1. 字段名或请求方法猜错 → 先看页面表单的字段名与 `action`，或抓一次自己提交的请求照抄；
  2. 以为 `<script>` 一定执行，但管理员 bot 只看页面不执行脚本 → 优先用自动提交表单或 `<img src>` 触发 GET 型接口；
  3. 改完不知道去哪看结果 → flag 往往出现在管理员视角的某页/资料页，或通过你改绑的字段带回来；
  4. 管理员 bot 只在特定时机访问 → 找「报告给管理员/提交反馈」类按钮触发。
- 分级提示要点：L1 「改资料接口信任了浏览器自动带上的凭证」；L2 指出表单自动提交 + 正确字段名；L3 引导代完成。
- 修复建议：同步 Token 模式 CSRF Token 或 `SameSite=Lax/Strict` Cookie；校验 Origin/Referer；敏感操作二次确认。
