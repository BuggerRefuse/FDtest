# cmdi-go-gin 命令注入（Go / Gin）

> 已按 `challenges/cmdi-go-gin/README.md` 校准。入口：`POST /api/diagnose`，JSON 请求体 `{"host":"..."}`，响应 `{exitCode, output, ...}`；flag 在容器 `/flag`。

- 漏洞点：`diagnose.go` 把 `host` 直接拼进 `/bin/sh -c "ping -c 2 -W 1 <host>"` 执行，回显命令输出。
- 预期解法：`POST /api/diagnose {"host":"127.0.0.1; cat /flag"}` → `output` 中 ping 统计后出现 flag（`exitCode:0`）。其他可用：`127.0.0.1; id`、`127.0.0.1 && cat /flag`。
- 常见错误：
  1. 用 `&&` 但前面 ping 失败/超时导致 cat 不执行 → 用 `;`；
  2. 空格被前端或 JSON 转义吃掉 → 用 `;cat${IFS}/flag`；
  3. 以为 flag 在 `/app/flag` 或环境变量可回显 → 本场景 flag 在 `/flag`，如不确定先 `; ls -l /` 探测；
  4. 只提交单个 IP 没加分隔符，或不知道要点「开始诊断」触发请求。
- 分级提示要点：L1 输入会被拼进系统命令，想想命令分隔符；L2 指出 `;` 与 `/flag`；L3 总结根因并引导代完成。
- 修复建议：不经 shell，改 `exec.CommandContext(ctx, "ping", "-c", "2", "-W", "1", host)` 参数数组；输入白名单（只允许 IP/域名格式）；容器非 root、`cap_drop: ALL`；输出限长与超时。EOF
cat > deserialize-python-django.md <<'EOF'
