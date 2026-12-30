# supply-chain-node-express 软件供应链失效（旧版 vm2 沙箱逃逸，Node.js / Express）

> 依据 `meta.json`（category=软件供应链失效，difficulty=hard，OWASP 2025 A03，hint=报表脚本运行在旧版 vm2 沙箱中，尝试利用沙箱逃逸读取容器里的 flag）。源码未落地，以下为预判。

- 漏洞点：报表/自定义脚本接口用旧版 `vm2` 沙箱执行用户 JS，依赖版本存在已知沙箱逃逸漏洞（CVE-2023-37466 / 32395 等）。
- 预期解法：提交利用 `Promise` 链或 `constructor.constructor` 的逃逸 payload，拿到宿主 `process` 后执行 `require('child_process').execSync('cat /flag').toString()`，把结果作为报表输出/回显；flag 路径以实际容器为准（`/flag` 或 `/app/flag`）。
  - 经典思路：`async function fn(){ (function stack(){ (function stack(){ ... })(); })(); }` 类 payload，或用 `this.constructor.constructor('return process')().mainModule.require('child_process')`。
- 常见错误：
  1. 直接写 `require('fs')` 在 vm2 里不可用 → 必须先逃逸拿宿主 `process`；
  2. 用了新版已修复的 payload 写法 → 看 `package.json` 里 vm2 版本，选对应公开 PoC；
  3. 命令没有回显 → 用 `execSync(...).toString()` 并返回/打印；
  4. 路径写错 → 先 `execSync('ls /')` 探测。
- 分级提示要点：L1 「沙箱里的 JS 真的和宿主机隔离吗，vm2 版本是多少」；L2 指出已知逃逸 CVE 与拿 `process` 的方向；L3 总结。
- 修复建议：升级或移除 vm2（已停止维护），改用 `isolated-vm` 或独立进程/容器 + 无网络无密钥；依赖版本锁定与 SCA 扫描；最小权限运行。
