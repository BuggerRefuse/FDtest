# file-upload-python-django 文件上传（Python / Django）

> 依据：`meta.json`（category=文件上传，difficulty=medium，hint=头像上传对类型和后缀校验不严，让服务端执行你上传的内容）。

- 漏洞点：上传接口只检查 `Content-Type` 或后缀黑名单（拦 .php/.jsp），上传目录可能被当作可执行/可加载目录。
- 预期解法（以组员1实现为准）：上传一个服务端会"执行/加载"的脚本（如 `.py` / `.pyc` 或模板文件），再访问对应 URL 触发执行，命令中读取 flag；若只能静态访问，则尝试上传带脚本的 HTML/SVG 做存储型 XSS 或路径穿越覆盖。
- 常见错误：
  1. 只改后缀不改 Content-Type，或只改 Content-Type 不改后缀 → 两处都要对；
  2. 用双后缀（`a.php.jpg`）但服务端按最后一段判断；
  3. 上传后不知道访问路径 → 看响应返回的文件 URL；
  4. 文件名带空格/中文导致访问失败。
- 分级提示要点：L1 "校验的是文件的内容还是名字？"；L2 指出服务端信任客户端 Content-Type、后缀判断位置；L3 总结。
- 修复建议：后缀白名单 + 服务端 MIME 魔数校验；上传后重命名（UUID）；存储目录禁止执行权限、与应用目录隔离；`Content-Disposition: attachment`。
