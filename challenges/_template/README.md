# 场景模板

复制本目录后修改目录名与 `meta.json` 的 `id`，再补充 `Dockerfile` 和 `src/`。

- 应用监听端口必须与 `meta.json` 的 `appPort` 一致。
- 应用读取环境变量 `FLAG`，写入数据库、`/flag` 或 Redis 等预期位置。
- 实现 `POST /verify`，接收 `{"flag":"..."}`，返回 `{"passed":true|false}`。
- 多容器场景在 `docker-compose.yml` 里增加内网服务，不要把内网服务端口暴露到宿主机。
