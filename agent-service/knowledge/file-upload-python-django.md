# file-upload-python-django 文件上传（Python / Django）

> 已按 `challenges/file-upload-python-django/README.md` 校准。入口：`POST /upload/`（表单文件字段，multipart）；执行：`POST /files/<id>/run/`；flag 在容器 `/app/flag`。

- 漏洞点：上传接口只检查「带了文件」，不限后缀/MIME/内容，随机名保存到 `/app/data/files/`；后缀 `.py` 被识别为「报表处理器」，`POST /files/<id>/run/` 用 `sys.executable` 子进程执行该脚本（5 秒超时），stdout 显示在 `/runs/<id>/` 页面。
- 预期解法：上传一个打印 flag 的 Python 文件，如 `print(open("/app/flag").read())`，文件名任意但后缀必须是 `.py`；上传后在工作台该文件显示「生成报表」→ 点它（即 POST `/files/<id>/run/`），结果页标准输出即 flag。
- 常见错误：
  1. 上传了 `.php`/`.jsp` → 本场景是 Django + Python 解释器，必须 `.py`；
  2. 只上传没点「生成报表」/没调 `/run/` → 脚本未执行拿不到 flag；
  3. 脚本用了 `os.system("cat /app/flag")` 但 stdout 不回显 → 用 `print(...)` 直接吐到 stdout；
  4. 以为走「上传数据文件」表单不行 → 服务端按后缀判断，两个表单都会把 `.py` 当报表处理器；浏览器 `accept` 只是提示，可用 curl 直接 POST `/upload/`。
- 分级提示要点：L1 「服务端信任文件的后缀和用途吗」；L2 指出 `.py` 处理器 + `/run/` 触发；L3 总结。
- 修复建议：后缀/MIME 白名单；上传后不落可执行目录、随机名；上传文件不在服务端用解释器执行（改隔离容器/沙箱）；flag 与不可信代码执行拆分信任域。EOF
cat > ssrf-java-spring.md <<'EOF'
