# 漏洞场景接入说明

每个场景一个目录，目录名就是场景 `id`，例如 `challenges/sqli-java-spring/`。

## 目录要求

```text
challenges/<id>/
├── docker-compose.yml
├── Dockerfile
├── meta.json
├── flag.txt
└── src/
```

- 单容器和多容器场景都必须提供 `docker-compose.yml`，多容器场景由 compose 内部网络隔离。
- 调度器为每个实例生成独立 `FLAG` 环境变量，应用启动时读取 `FLAG` 并写入自己的 flag 位置。
- 每个场景必须实现 `POST /verify`，请求体 `{"flag":"..."}`，返回 `{"passed": true|false}`。
- `meta.json` 字段按 `shared/schemas/scenario.schema.json` 填写。
- 当前共有 15 个正式场景目录（`_template/` 不计），**15/15 已全部完成**：SQL 注入、XSS、文件上传、SSRF、命令注入、不安全反序列化、IDOR、CSRF、路径遍历、XXE、旧版 vm2 供应链失效、可预测密码重置令牌、JWT 验签绕过、失败尝试不记录、异常条件失败开放。每个场景均已交付完整应用源码、Dockerfile、compose、`meta.json`、Flag 注入、`/verify` 与验证文档，平台场景卡片可自动变为“可启动”。

## 新场景步骤

1. 复制 `_template/` 为 `challenges/<new-id>/`。
2. 修改 `meta.json` 的 `id` 和场景信息，保证 `id` 与目录名一致。
3. 放入漏洞应用源码、`Dockerfile` 和 `docker-compose.yml`。
4. 确保应用监听 `appPort` 并实现 `/verify`。
5. 重启不需要，刷新网页场景大厅即可看到新场景。

`_template/` 目录不会被场景扫描器识别为正式场景。
