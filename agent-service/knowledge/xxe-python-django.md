# xxe-python-django XXE（Python / Django）

> 依据：`meta.json`（category=XXE，difficulty=medium，hint=接口解析上传的 XML，通过外部实体读服务器文件）。

- 漏洞点：接口用 `lxml.etree.fromstring`（或未禁用 DTD 的 XML 解析器）解析用户提交的 XML，且会回显解析结果。
- 预期解法：
  ```xml
  <?xml version="1.0" encoding="UTF-8"?>
  <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///flag"> ]>
  <data><name>&xxe;</name></data>
  ```
  把 `&xxe;` 放在服务端会回显的字段里；若被过滤，试参数实体、`file:///proc/self/environ` 探测。
- 常见错误：
  1. 声明了实体但正文没写 `&xxe;`；
  2. 读错路径（先用 `/etc/hostname` 验证有回显）；
  3. `python3.12` 的 `xml.etree.ElementTree` 默认已不解析外部实体，要确认服务端用的是 `lxml` 还是 `ElementTree`（以组员1实现为准）；
  4. 请求头 Content-Type 必须是 `application/xml` 或 `text/xml`。
- 分级提示要点：L1 "XML 里的实体除了内置的，还能自己声明吗？"；L2 给出 `DOCTYPE+ENTITY` 结构；L3 总结。
- 修复建议：使用 `defusedxml`；解析器显式 `resolve_entities=False`；关闭 DTD；限制 XML 大小。
