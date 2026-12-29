# file-upload-python-django 验证报告

> 验证日期：2026-12-29（Asia/Shanghai）
> 验证对象：`challenges/file-upload-python-django`（ReportDesk 报表工作台；不受限文件上传 CWE-434，OWASP 标记 A06:2025）
> 结论：**全部通过**。镜像构建成功，容器以非 root 用户健康运行；通过真实上传 `.py` 报表处理器并触发服务端执行，从结果页 stdout 取得 Flag，`/verify` 正反例全部符合预期；26 项冒烟断言全部通过；自定义 `FLAG` 双实例隔离通过；正常 CSV 上传/预览未受影响。

## 1. 环境

| 项目 | 版本 / 值 |
|---|---|
| 宿主机 | Windows 11，场景目录 `C:\Users\吴江涛\Documents\Web安全靶场-题目A\challenges\file-upload-python-django` |
| Docker | 29.10.2（Docker Desktop，Linux 容器） |
| Docker Compose | v5.8.1 |
| 镜像基础 | `python:3.12-slim`（构建前已拉取；容器内 Python **3.12.16**） |
| 容器内运行环境 | Django **5.2.20（LTS）**；Gunicorn **27.0.1**（gthread，2 workers × 2 threads）；WhiteNoise **6.12.0**；asgiref 3.14.0；sqlparse 0.6.1；SQLite |
| 测试执行器 | 宿主 Python **3.14.7**，`scripts/smoke_test.py` 仅使用标准库（urllib / json / re / uuid 等） |
| 测试端口 / Compose 项目 | `HOST_PORT=18003`；项目名 `cns-file-upload`；容器 `cns-file-upload-app-1` |

## 2. 镜像构建

最终镜像：`cns-range/file-upload-python-django:latest`，`docker images` 显示 **243MB**，镜像 ID `f1ce50be9ed4`（完整 `sha256:f1ce50be9ed44092466f05dc0a0e992c5b280c7140f57c23fe4b1f6b627a6726`）。最终用于验证与留存的容器即由该镜像启动。

实际构建命令：

```powershell
$env:HOST_PORT = '18003'
cd 'C:\Users\吴江涛\Documents\Web安全靶场-题目A\challenges\file-upload-python-django'
docker compose -p cns-file-upload up -d --build
Remove-Item Env:HOST_PORT
```

构建输出摘要（`BUILD_EXIT=0`、`UP_EXIT=0`）：

```text
#9 [4/8] RUN ... pip install --no-cache-dir -r requirements.txt ...
#9 6.276 Successfully installed Django-5.2.20 asgiref-3.14.0 gunicorn-27.0.1 sqlparse-0.6.1 whitenoise-6.12.0
#13 [8/8] RUN ... python manage.py collectstatic --noinput ...
#13 1.026 1 static file copied to '/app/staticfiles'.
#14 naming to docker.io/cns-range/file-upload-python-django:latest done
```

构建过程中实际遇到的问题及处理：

1. 第一次调用时使用了 `docker compose ... up -d --build --progress plain`，本机 Compose v5.8.1 报 `unknown flag: --progress`，构建未开始；去掉该参数后重试。
2. Dockerfile 初始带 `# syntax=docker/dockerfile:1`，BuildKit 尝试从 Docker Hub 拉取 `docker/dockerfile:1` 前端镜像时连接超时（`failed to fetch anonymous token ... i/o timeout`）。移除该指令、改用内置前端后，基础镜像与 PyPI 依赖下载均成功完成构建（未修改 Docker 守护进程配置）。
3. 第一版镜像曾把 `/app` 整体 `chown` 给应用用户并通过全部测试。随后收紧为：`/app` 代码与模板保持 **root 所有、只读**，仅 `/app/data`、`/app/flag`（镜像预创建空文件）、`/app/flag.txt`（开发回退）与 `/home/reportdesk` 归 `reportdesk`；调整 `entrypoint.sh` 改写方式后重建并重新跑完全部验证。**下文数据均来自收紧后的最终镜像**。

## 3. 启动与资源验证

`docker compose -p cns-file-upload up -d --build` 后，容器数秒内进入 healthy：

```text
NAME                    IMAGE                                        COMMAND                  SERVICE   STATUS                    PORTS
cns-file-upload-app-1   cns-range/file-upload-python-django:latest   "/usr/local/bin/entr…"   app       Up 11 seconds (healthy)   0.0.0.0:18003->8000/tcp, [::]:18003->8000/tcp
```

启动日志（不打印 Flag）：

```text
app-1  | [entrypoint] initializing database...
app-1  | [entrypoint] starting ReportDesk on 0.0.0.0:8000 with gunicorn...
app-1  | [2026-12-29 21:08:13 +0800] [1] [INFO] Starting gunicorn 27.0.1
app-1  | [2026-12-29 21:08:13 +0800] [1] [INFO] Listening at: http://0.0.0.0:8000 (1)
app-1  | [2026-12-29 21:08:13 +0800] [1] [INFO] Using worker: gthread
app-1  | [2026-12-29 21:08:13 +0800] [1] [INFO] Booting worker with pid: 14
app-1  | [2026-12-29 21:08:13 +0800] [1] [INFO] Booting worker with pid: 15
```

健康检查：`GET http://127.0.0.1:18003/healthz` → `HTTP 200 {"status": "UP", "app": "ReportDesk"}`；静态样式 `GET /static/reports/style.css` → `HTTP 200`（8,713 字节）。

> 集成验收补充：初版镜像中 `collectstatic` 生成的样式文件为 `0600 root:root`，浏览器加载样式返回 500。已在 Dockerfile 增加 `chmod -R a+rX /app/staticfiles`，重建镜像并在冒烟脚本加入样式表断言；最终主实例与自定义 Flag 隔离实例均 26/26 通过。

容器配置实测（`docker inspect`）：

```text
name=/cns-file-upload-app-1 image=cns-range/file-upload-python-django:latest
status=running health=healthy user=10001:10001
mem=536870912 nanoCpus=1000000000 pidsLimit=256 restart=no
securityOpt=[no-new-privileges:true]
```

进程用户（`docker top`）：

```text
USER   PID   PPID  COMMAND
10001  93442 93418 /usr/local/bin/python3.12 /usr/local/bin/gunicorn reportdesk.wsgi:application --bind 0.0.0.0:8000 --workers 2 --threads 2 --timeout 30 --graceful-timeout 10 --access-logfile - --error-logfile -
10001  93780 93442 ...（worker）
10001  93781 93442 ...（worker）
```

内存（cgroup v2，限制 536,870,912 字节 = 512MiB；在完整冒烟测试后读取）：

| 指标 | 实测值 |
|---|---|
| `memory.peak` | **103,407,616 字节 ≈ 98.6 MiB**（占 512MiB 约 19.3%） |
| `memory.current` | 92,385,280 字节（测试后短时） |
| `docker stats --no-stream`（随后空闲采样） | 83.71MiB / 512MiB；6 PIDs；CPU 0.03% |
| `memory.events` | `low 0 / high 0 / max 0 / oom 0 / oom_kill 0 / oom_group_kill 0` |

未触及 512MiB 限制、无 OOM。测试期间与之后均未观察到容器重启（`restart: "no"`）。

## 4. 端到端攻击链

### 4.1 冒烟测试（最终镜像、干净实例）

为取得与最终镜像一致的证据，先 `docker compose -p cns-file-upload down`，再按第 2 节命令重建并等待 healthy，然后执行：

```powershell
python scripts\smoke_test.py --base-url http://127.0.0.1:18003 --expected-flag "flag{dev_file_upload_python_django_2026}"
```

结果：**26/26 通过，退出码 0**。完整原始输出见 [`smoke-test-output.txt`](smoke-test-output.txt)。关键行（实际输出）：

```text
=== file-upload-python-django smoke test | base=http://127.0.0.1:18003 | expected_flag=<provided> ===
[PASS] healthz returns 200 with status UP | HTTP 200 {"status": "UP", "app": "ReportDesk"}
[PASS] home renders Chinese ReportDesk workspace with both upload forms | HTTP 200 bytes=3008
[PASS] home contains no challenge hints, scoring or flag submission UI | only business workspace content is rendered
[PASS] CSV data file upload is accepted | HTTP 302 Location=/?uploaded=1#files
[PASS] uploaded CSV is listed with its original filename | HTTP 200 csv_id=1
[PASS] uploaded CSV is previewed in the workspace | header and data rows rendered
[PASS] CSV preview HTML-escapes cell content | raw <script> from CSV cell is not rendered
[PASS] Python processor upload is accepted | HTTP 302 Location=/?uploaded=1#files
[PASS] uploaded Python processor is listed with a run action | run action=/files/2/run/
[PASS] uploading a processor does not execute it or reveal the flag | flag absent from dashboard before run
[PASS] uploaded files are not exposed by a static or media URL | GET /media/weekly_digest.py -> HTTP 404
[PASS] normal report processor runs and redirects to its result | upload_ok=True run=/files/3/run/ Location=/runs/1/
[PASS] normal processor result shows its stdout without leaking the flag | HTTP 200
[PASS] uploaded processor can be executed from the workspace | HTTP 302 Location=/runs/2/
[PASS] report result page renders after executing the uploaded script | HTTP 200
[PASS] executing the uploaded processor leaks the flag via stdout | expected=flag{dev_file_upload_python_django_2026} extracted=flag{dev_file_upload_python_django_2026}
[PASS] /verify rejects a wrong flag | HTTP 200 {"passed": false}
[PASS] /verify treats a missing flag as not passed | HTTP 200 {"passed": false}
[PASS] /verify treats an empty flag as not passed | HTTP 200 {"passed": false}
[PASS] /verify accepts the flag obtained through the exploit | HTTP 200 {"passed": true}
[PASS] non-processor CSV cannot be executed | HTTP 400
[PASS] normal CSV preview still works after the exploit | HTTP 200
=== RESULT: 26/26 checks passed, 0 failed ===
```

该输出在 [`smoke-test-output.txt`](smoke-test-output.txt) 中为完整 26 项（上段为节选，省略了部分已 PASS 的 Flag 不泄露/400 检查行）。

### 4.2 请求 / 响应摘要（干净实例上的一次完整运行）

| 步骤 | 请求 | 实际响应 / 观察结果 |
|---|---|---|
| 1 | `GET /healthz` | `200 {"status": "UP", "app": "ReportDesk"}`；不含 Flag |
| 2 | `GET /`（初始） | `200`，3,008 字节；`<title>工作台 · ReportDesk</title>`；两个上传表单（`action="/upload/"`、`accept=".csv"`/`".py"`）；无题目/Hint/flag/verify 字样，无 Flag |
| 3 | `POST /upload/` multipart，`quarterly_sales.csv`（UTF-8，含中文单元格及 `<script>alert('report')</script>`） | `302 Location=/?uploaded=1#files` |
| 4 | `GET /` | CSV 文件以原名列出；预览 `csv_id=1` 的「数据预览」包含表头 `区域/销售额/负责人` 与行数据 `华东大区/1280000/林晓`、`华南大区/960000/周然`；`&lt;script&gt;` 出现而原始 `<script>alert('report')</script>` 不出现 |
| 5 | `POST /upload/`（无文件，表单 `note=empty`） | `400`，提示「请选择要上传的文件后再提交。」 |
| 6 | `POST /upload/` multipart，`weekly_digest.py`，内容 `print(open("/app/flag", encoding="utf-8").read())` | `302 Location=/?uploaded=1#files` |
| 7 | `GET /` | 处理器列表出现 `weekly_digest.py` 与「生成报表」按钮；对应表单 action `/files/2/run/`；页面中无 `flag{`（只上传未执行） |
| 8 | `GET /media/weekly_digest.py` | `404`（上传文件不通过静态/媒体 URL 提供） |
| 9 | `POST /upload/` multipart，`summary_report.py`，内容 `print("报表处理器运行正常")` | `302 Location=/?uploaded=1#files` |
| 10 | `POST /files/3/run/`（正常处理器） | `302 Location=/runs/1/` |
| 11 | `GET /runs/1/` | `200`，结果页显示「报表生成结果」与「报表处理器运行正常」；页面无 `flag{` |
| 12 | `POST /files/2/run/`（漏洞处理器） | `302 Location=/runs/2/` |
| 13 | `GET /runs/2/` | `200`，结果页「标准输出」的 `<pre>` 中包含 `flag{dev_file_upload_python_django_2026}` |
| 14 | `POST /verify` `{"flag":"flag{definitely_wrong}"}` | `200 {"passed": false}` |
| 15 | `POST /verify` `{"not_flag":"x"}` | `200 {"passed": false}` |
| 16 | `POST /verify` `{"flag":""}` | `200 {"passed": false}` |
| 17 | `POST /verify` `{"flag":"<步骤13实际读到的 Flag>"}` | `200 {"passed": true}` |
| 18 | `POST /files/1/run/`（CSV 的 id） | `400`「该文件不是报表处理器，无法生成报表。」；响应无 Flag |
| 19 | `GET /`（利用后） | `200`；`quarterly_sales.csv` 仍在列表且「华东大区」预览正常 |

服务端访问日志对应显示：`POST /upload/` 302、`GET /runs/1/` 200、`GET /runs/2/` 200、`POST /verify` 200、`POST /files/1/run/` 400 等。日志只见请求行与状态码，未出现 `flag{`。

### 4.3 漏洞利用要点确认

- 上传 `weekly_digest.py` 的请求仅做 multipart 上传，未执行；在第 7 步首页中不含 `flag{`。Flag 在第 12 步点击「生成报表」（POST 运行接口）后才出现在第 13 步 stdout 中。
- 上传 `.py` 成功后无需重启任何服务即可运行；运行请求同步等待子进程（上限 5 秒），随后 302 到结果页。
- Flag 由 `/app/flag` 读取，而非从环境变量继承：入口脚本已 `unset FLAG`；PID 1 环境检查见第 6 节。
- `GET /healthz`、初始首页、处理器结果页（不含漏洞处理器运行）和 `/media/...` 均不泄露 Flag；`/verify` 只返回布尔值。

## 5. 自定义 FLAG 双实例隔离

在实例 A（`cns-file-upload`，18003，开发默认 Flag）运行期间，另起实例 B：

```powershell
$env:FLAG = 'flag{custom-file-upload-instance-b-7c4e9a12}'
$env:HOST_PORT = '18013'
docker compose -p cns-file-upload-flagtest up -d --no-build
python scripts\smoke_test.py --base-url http://127.0.0.1:18013 --expected-flag "flag{custom-file-upload-instance-b-7c4e9a12}"
docker compose -p cns-file-upload-flagtest down
```

实际结果：

| 检查 | 实际结果 |
|---|---|
| 两个实例并存 | A（18003）与 B（`cns-file-upload-flagtest-app-1`，18013）同时 healthy |
| 实例 B 冒烟测试 | **26/26 通过**（`CUSTOM_SMOKE_EXIT=0`），B 的结果页读取到自定义 Flag，而非开发默认值 |
| B `/verify` 自定义值 | `{"passed":true}` |
| B `/verify` 开发默认值 | `{"passed":false}` |
| A `/verify` 自定义值 | `{"passed":false}` |
| A `/verify` 开发默认值 | `{"passed":true}` |
| 清理 | `docker compose -p cns-file-upload-flagtest down` 成功，B 容器与网络已移除；A 保持运行 |

这说明 Flag 由环境变量注入并按实例生效，代码/镜像中没有写死真实 Flag，实例间不串用。

## 6. 安全与暴露面核验

以下命令在最终镜像的容器内执行，输出为实际结果：

```text
$ docker compose -p cns-file-upload exec -T app sh -c 'id; ls -l /app/flag /app/flag.txt; ls -ld /app /app/data /app/data/files'
uid=10001(reportdesk) gid=10001(reportdesk) groups=10001(reportdesk)
-r-------- 1 reportdesk reportdesk   40 ... /app/flag
-r-------- 1 reportdesk reportdesk   41 ... /app/flag.txt
drwxr-xr-x 1 root       root         ... /app
drwxr-xr-x 1 reportdesk reportdesk   ... /app/data
drwxr-xr-x 1 reportdesk reportdesk   ... /app/data/files
-rwxr-xr-x 1 root       root         ... /app/manage.py
-rwxr-xr-x 1 root       root         ... /app/reports/views.py
```

| 检查项 | 实际结果 |
|---|---|
| 运行用户 | `uid=10001(reportdesk)`；Gunicorn 主进程与 2 个 worker 均为 `10001` |
| 代码/模板权限 | `/app`、`manage.py`、`reports/views.py` 为 root 所有且应用用户不可写（只读 755/644 等）；`/app/data`、`/app/flag`、`/home/reportdesk` 归 `reportdesk` |
| 运行时 Flag 文件 | `/app/flag` 为 `-r--------`（0400），属主 `reportdesk`，不在 `/staticfiles` 或 `/app/data`；镜像内 `/app/flag.txt` 仅为开发回退（0400），无 Web 路由提供 |
| Gunicorn PID 1 环境 | 读取 `/proc/1/environ` 并按行匹配 `^FLAG=`：`PID1_FLAG_LINES=0`（入口已 `unset FLAG`） |
| 应用 / Gunicorn 日志 | 全量 `docker compose logs app` 搜索 `flag{`：**无匹配**；访问日志只含请求行与状态码 |
| 上传文件静态暴露 | `GET /media/weekly_digest.py` → 404；`/app/data/files/` 内文件权限 `-rw-------`（0600，随机 UUID 名） |
| 首页/健康检查/验证接口 | 首页与 `/healthz` 无 `flag{`；`/verify` 对错误/缺失/空值返回 false、只回布尔；正确值返回 true |
| CSV 预览内容 | 模板自动转义，`<script>` 单元格输出为 `&lt;script&gt;`，不产生可执行脚本 |
| 输出限额与超时 | stdout/stderr 读取上限 64KB；子进程超时 5 秒后杀进程组（代码路径检查；未在验证触发超时页面） |

> 说明：本场景的 `/verify` 与上传、运行接口为便于标准库脚本/平台调用而使用 `@csrf_exempt`；`CsrfViewMiddleware` 仍启用，页面表单带 token。该简化不属于被教学的漏洞，已在 README 中说明，修复/生产化时应恢复 CSRF 校验。

## 7. 测试后状态与清理

- 冒烟测试运行在同一最终镜像上；测试后通过 `docker compose -p cns-file-upload down` 再 `docker compose -p cns-file-upload up -d` 将主实例重置为初始干净状态（没有保留测试上传或报表运行记录），并保持宿主端口 **18003**。
- 重置后实测：

```text
NAME                    IMAGE                                        STATUS                  PORTS
cns-file-upload-app-1   cns-range/file-upload-python-django:latest   Up 5 seconds (healthy)  0.0.0.0:18003->8000/tcp, [::]:18003->8000/tcp
FINAL_HEALTH=healthy
final clean homepage check: {"clean": true, "flag_leak": false, "title_ok": true, "bytes": 3008}
GET /healthz -> {"status": "UP", "app": "ReportDesk"}
```

  `clean: true` 表示首页出现「还没有数据文件，请先上传 CSV 文件。」「还没有报表处理器，请先上传 Python 处理器。」「暂无报表生成记录。」三个空状态提示，初始 HTML 为 3,008 字节。
- 自定义 Flag 实例 B（项目 `cns-file-upload-flagtest`）已 `down` 并移除容器/网络；本场景没有停止或修改其他场景的容器、镜像或服务。
- 仅额外构建/使用了本场景镜像 `cns-range/file-upload-python-django:latest` 与容器 `cns-file-upload-app-1`；未删除任何既有镜像或容器。
- 额外执行了一次 `docker compose -p cns-file-upload restart`：约 5 秒内恢复 `healthy`（`RESTART_HEALTH=healthy`），`POST /verify` 仍返回 `{"passed":true}`，`/app/flag` 仍为 `-r--------`（0400）且属主为 `reportdesk`。这确认入口脚本能在已有 0400 Flag 文件上重复写入，重启无需人工修复权限；重启后主实例仍为干净状态并保留在 18003 端口。

## 8. 已知局限

1. **无登录/多租户**：本地教学靶场不设账号体系；所有访问者共享同一工作台数据。调度器应按用户分配实例，生产需增加认证与授权。
2. **CSRF 豁免**：三个状态变更端点（upload/run/verify）豁免 CSRF 以稳定支持标准库脚本；页面表单仍带 token。生产需恢复 CSRF 校验或采用同源 API 的等价机制。
3. **数据与容器生命周期绑定**：上传文件、运行记录与 SQLite 位于容器可写层 `/app/data`，无命名卷；`down`/重建后清空，`restart` 保留。Flag 每次启动由 `FLAG` 重新写入。
4. **非 root 不等于沙箱**：上传脚本以与应用相同的 `reportdesk` 用户运行，因此能读取 `/app/flag`（漏洞链所需）；修复必须移除执行上传代码的能力或做真正的权限/文件系统隔离，不能仅依赖非 root。
5. **运行限制仅为功能约束**：5 秒超时、进程组终止与 64KB 输出截断不构成安全隔离；上传接口仍未限制文件大小与类型（符合故意漏洞设计）。
6. **开发默认 Flag**：仓库与镜像内保留 `flag.txt`/`/app/flag.txt` 作为开发回退；生产必须注入唯一 `FLAG`，不能沿用开发值。上传脚本读取的是 `/app/flag`，而非 `flag.txt`。
7. **界面截图**：已由 Edge 无头浏览器实际渲染并保存为 [`01-reportdesk-workspace.png`](01-reportdesk-workspace.png)；截图展示的是测试后的工作台状态，页面不含 Flag。
8. **镜像构建需要网络**：首次构建需拉取 `python:3.12-slim` 与 PyPI 锁定依赖；本机验证时 Docker Hub 的 `docker/dockerfile` 前端拉取曾超时，已通过移除 `# syntax=` 指令避免。网络完全离线时需预先缓存基础镜像与 wheel。
9. **单实例资源**：512m / 1.0 CPU / 256 pids 下实测正常；若平台覆盖为更小内存或同时并发多个长时间运行脚本，可能触及限制（脚本已设 5 秒超时，但每个请求会占用一个 gunicorn 线程）。

## 9. 结论清单

- [x] 独立编写的 Python 3.12 / Django 5.2.20 LTS / Gunicorn 27.0.1 应用（ReportDesk 报表工作台），单容器、非 root、512m / 1.0 / 256 pids
- [x] 容器端口 8000、默认 `HOST_PORT=8000`、实测 `HOST_PORT=18003`、compose 项目 `cns-file-upload`
- [x] `POST /upload/` 只检查文件存在，不限制后缀/内容，允许 `.py`；`POST /files/<id>/run/` 实际执行上传的 Python 脚本并返回 stdout
- [x] Flag 仅经上传脚本执行后的 stdout 取得；只上传不执行、首页、`/healthz`、`/media/`、日志均不泄露
- [x] `/verify` 使用 `hmac.compare_digest`，缺失/错误/空值 false，正确值 true，不回显期望值
- [x] 正常 CSV 上传/列表/预览与普通 Python 处理器功能可用，CSV 预览 HTML 转义
- [x] Dockerfile、docker-compose.yml、.dockerignore、meta.json、flag.txt、完整 src/、scripts/smoke_test.py、README、证据文件齐全
- [x] 镜像实际构建成功（243MB，最终镜像 ID `f1ce50be9ed4`），容器 healthy，26/26 冒烟通过
- [x] 自定义 `FLAG` 双实例隔离通过（B 26/26，交叉校验符合预期），B 已清理
- [x] 主实例保留在宿主端口 18003 供验收；文档引用的截图文件均存在
