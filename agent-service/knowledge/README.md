# 场景教学知识（Agent 提示质量的核心）

每个 `<sceneId>.md` 给大模型提供该靶场的「漏洞点 / 预期解法 / 常见错误 / 分级提示要点 / 修复建议」，
内容仅在服务端 Prompt 中作为"内部教学知识"注入，禁止整段输出给用户。

| 场景 | 状态 | 依据 |
|---|---|---|
| sqli-java-spring | 已校准 | challenges/sqli-java-spring/README.md（登录绕过 + UNION 注入） |
| cmdi-go-gin | 已校准 | challenges/cmdi-go-gin/README.md |
| deserialize-python-django | 已校准 | challenges/deserialize-python-django/README.md |
| file-upload-python-django | 已校准 | challenges/file-upload-python-django/README.md |
| ssrf-java-spring | 已校准 | challenges/ssrf-java-spring/README.md（gopher 打 Redis） |
| xss-node-express | 已校准 | challenges/xss-node-express/README.md |
| csrf-java-spring | 预判（待落地校准） | meta.json hint |
| idor-java-spring | 预判（待落地校准） | meta.json hint |
| path-traversal-node-express | 预判（待落地校准） | meta.json hint |
| xxe-python-django | 预判（待落地校准） | meta.json hint |
| auth-jwt-java-spring | 预判（待落地校准） | meta.json hint（OWASP 2025 A07） |
| crypto-go-gin | 预判（待落地校准） | meta.json hint（OWASP 2025 A04） |
| exceptional-go-gin | 预判（待落地校准） | meta.json hint（OWASP 2025 A10） |
| logging-python-django | 预判（待落地校准） | meta.json hint（OWASP 2025 A09） |
| supply-chain-node-express | 预判（待落地校准） | meta.json hint（OWASP 2025 A03） |

新增场景步骤：复制一份同 id 的 `<sceneId>.md`，按 `challenges/<id>/README.md` 的「漏洞点 / 攻击步骤」填写，再跑 `python3 tests/e2e_test.py`。
