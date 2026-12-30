# xxe-python-django XXE（Python / Django）

> 依据 `meta.json`（category=XXE，difficulty=medium，hint=接口解析上传的 XML，通过外部实体读服务器文件）。源码未落地，以下为预判。

- 漏洞点：XML 解析接口（上传或 POST XML 文本）使用可解析外部实体的解析器（如 `lxml` 默认或未禁用 DTD），且会回显解析结果。
- 预期解法：
  ```xml
  <?xml version="1.0" encoding="UTF-8"?>
  <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///flag"> ]>
  <data><name>&xxe;</name></data>
  ```
  把 `&xxe;` 放在服务端会回显的字段里；路径按需试 `file:///app/flag`、`file:///etc/passwd` 验证回显。
- 常见错误：
  1. 声明了实体但正文没写 `&xxe;`；
  2. `Content-Type` 不是 `application/xml` 或 `text/xml`；
  3. 服务端用 `xml.etree.ElementTree`（Python 3.12 默认不解析外部实体）→ 需换参数实体/看实际解析器（以组员1 实现为准）；
  4. 路径错 → 先用 `/etc/hostname` 验证有回显再读 flag。
- 分级提示要点：L1 「XML 里除了内置实体还能自己声明吗？」；L2 给出 `DOCTYPE+ENTITY` 结构；L3 总结。
- 修复建议：用 `defusedxml`；解析器显式 `resolve_entities=False`；关闭 DTD；限制 XML 大小。
