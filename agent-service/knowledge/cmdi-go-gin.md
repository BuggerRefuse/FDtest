# cmdi-go-gin 命令注入（Go / Gin）

> 依据：`meta.json`（category=命令注入，difficulty=easy，hint=诊断接口把输入拼接进系统命令，读取容器内 flag 文件）。

- 漏洞点：诊断接口（如 ping / nslookup / curl 检测）用 `exec.Command("sh","-c","ping -c 1 " + input)` 把用户输入拼进 shell 命令。
- 预期解法：输入 `127.0.0.1; cat /flag`（若 flag 只在环境变量里则 `; echo $FLAG`），利用 `;` 追加命令，回显或写文件后读取。
- 常见错误：
  1. 用 `&&` 但前面的 ping 失败导致后面不执行；
  2. URL 表单提交时 `;`、空格没编码 → 改成 `%3B`、`+` 或 `;cat${IFS}/flag`；
  3. 不知道 flag 路径，没有先 `ls /` 或 `env` 探测；
  4. 被过滤器拦截空格/分号时没有尝试 `$IFS`、`${IFS}`、换行符 `%0a` 等绕过。
- 分级提示要点：L1 "输入会被拼进系统命令，想想命令分隔符"；L2 指明分隔符与 flag 位置；L3 总结。
- 修复建议：不要经过 shell，`exec.Command("ping", "-c", "1", input)` 参数数组执行；输入白名单（只允许 IP/域名格式）；容器以非 root、最小权限运行。
