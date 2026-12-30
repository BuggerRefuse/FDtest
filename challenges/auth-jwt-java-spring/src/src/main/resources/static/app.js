(function () {
    "use strict";

    var TOKEN_KEY = "lumen_token";
    var page = document.body.getAttribute("data-page");

    function $(id) {
        return document.getElementById(id);
    }

    /* ---------- 登录页 ---------- */
    function initLogin() {
        var form = $("loginForm");
        var messageEl = $("formMessage");
        var submitBtn = $("submitBtn");

        function showError(text) {
            messageEl.textContent = text;
            messageEl.hidden = false;
        }

        function clearError() {
            messageEl.hidden = true;
            messageEl.textContent = "";
        }

        form.addEventListener("submit", function (event) {
            event.preventDefault();
            clearError();

            var username = $("username").value.trim();
            var password = $("password").value;
            if (!username || !password) {
                showError("请输入账号和密码。");
                return;
            }

            submitBtn.disabled = true;
            submitBtn.textContent = "登录中…";

            fetch("/api/auth/login", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ username: username, password: password })
            })
                .then(function (resp) {
                    return resp.json().catch(function () { return {}; }).then(function (data) {
                        return { ok: resp.ok, status: resp.status, data: data };
                    });
                })
                .then(function (result) {
                    if (!result.ok || !result.data.token) {
                        showError(result.data.error || "登录失败，请稍后再试。");
                        return;
                    }
                    try {
                        localStorage.setItem(TOKEN_KEY, result.data.token);
                    } catch (e) {
                        showError("浏览器禁止使用本地存储，无法保存登录状态。");
                        return;
                    }
                    window.location.href = "/console";
                })
                .catch(function () {
                    showError("网络异常，请检查服务是否正常运行。");
                })
                .then(function () {
                    submitBtn.disabled = false;
                    submitBtn.textContent = "登录";
                });
        });
    }

    /* ---------- 控制台页 ---------- */
    function readToken() {
        try {
            return localStorage.getItem(TOKEN_KEY) || "";
        } catch (e) {
            return "";
        }
    }

    function clearToken() {
        try {
            localStorage.removeItem(TOKEN_KEY);
        } catch (e) {
            /* 忽略 */
        }
    }

    function decodePart(part) {
        var normalized = part.replace(/-/g, "+").replace(/_/g, "/");
        while (normalized.length % 4 !== 0) {
            normalized += "=";
        }
        var binary = atob(normalized);
        var bytes = new Uint8Array(binary.length);
        for (var i = 0; i < binary.length; i += 1) {
            bytes[i] = binary.charCodeAt(i);
        }
        var text = new TextDecoder("utf-8").decode(bytes);
        try {
            return JSON.stringify(JSON.parse(text), null, 2);
        } catch (e) {
            return text;
        }
    }

    function renderToken(token) {
        var parts = token.split(".");
        $("tokenRaw").textContent = token;
        $("tokenHeader").textContent = parts.length === 3 ? decodePart(parts[0]) : "（令牌格式异常）";
        $("tokenPayload").textContent = parts.length === 3 ? decodePart(parts[1]) : "（令牌格式异常）";
    }

    function apiGet(path, token) {
        return fetch(path, {
            method: "GET",
            headers: { "Authorization": "Bearer " + token },
            cache: "no-store"
        }).then(function (resp) {
            if (resp.status === 401) {
                clearToken();
                window.location.replace("/");
                throw new Error("unauthorized");
            }
            return resp.json().catch(function () { return {}; }).then(function (data) {
                return { ok: resp.ok, status: resp.status, data: data };
            });
        });
    }

    function renderServices(services) {
        var list = $("serviceList");
        list.textContent = "";
        if (!services || services.length === 0) {
            var empty = document.createElement("li");
            empty.className = "empty";
            empty.textContent = "暂无服务数据。";
            list.appendChild(empty);
            return;
        }
        services.forEach(function (svc) {
            var li = document.createElement("li");
            li.className = "service-item";

            var name = document.createElement("span");
            name.className = "service-name";
            name.textContent = svc.name || "未命名服务";

            var meta = document.createElement("span");
            meta.className = "service-meta";

            var latency = document.createElement("span");
            latency.textContent = "延迟 " + (typeof svc.latencyMs === "number" ? svc.latencyMs + " ms" : "—");

            var badge = document.createElement("span");
            var status = svc.status === "UP" ? "up" : "degraded";
            badge.className = "badge " + status;
            badge.textContent = svc.status === "UP" ? "正常" : "降级";

            meta.appendChild(latency);
            meta.appendChild(badge);
            li.appendChild(name);
            li.appendChild(meta);
            list.appendChild(li);
        });
    }

    function renderAlerts(alerts) {
        var list = $("alertList");
        list.textContent = "";
        if (!alerts || alerts.length === 0) {
            var empty = document.createElement("li");
            empty.className = "empty";
            empty.textContent = "暂无告警。";
            list.appendChild(empty);
            return;
        }
        alerts.forEach(function (item) {
            var li = document.createElement("li");
            li.className = "alert-item";

            var time = document.createElement("span");
            time.className = "alert-time";
            time.textContent = item.time || "--:--";

            var badge = document.createElement("span");
            badge.className = "badge " + (item.level === "warning" ? "warning" : "info");
            badge.textContent = item.level === "warning" ? "告警" : "通知";

            var text = document.createElement("span");
            text.className = "alert-text";
            text.textContent = item.text || "";

            li.appendChild(time);
            li.appendChild(badge);
            li.appendChild(text);
            list.appendChild(li);
        });
    }

    function loadAdminFlag(token) {
        var card = $("adminCard");
        card.hidden = false;
        return apiGet("/api/admin/flag", token)
            .then(function (result) {
                if (result.ok && result.data.flag) {
                    $("flagValue").textContent = result.data.flag;
                } else {
                    $("flagValue").textContent = result.data.error || "无权访问管理控制台。";
                }
            })
            .catch(function (err) {
                if (err && err.message !== "unauthorized") {
                    $("flagValue").textContent = "读取失败，请稍后重试。";
                }
            });
    }

    function initConsole() {
        var token = readToken();
        if (!token) {
            window.location.replace("/");
            return;
        }
        renderToken(token);

        $("logoutBtn").addEventListener("click", function () {
            clearToken();
            window.location.replace("/");
        });

        apiGet("/api/auth/me", token)
            .then(function (result) {
                if (!result.ok) {
                    throw new Error("me-failed");
                }
                var user = result.data.user || {};
                var role = user.role || "USER";
                var username = user.username || "";
                $("accountName").textContent = username || "—";
                $("accountRole").textContent = role;
                $("accountUid").textContent = typeof user.uid === "number" ? String(user.uid) : "—";
                $("userChip").textContent = username + " · " + role;
                $("welcomeTitle").textContent = role === "ADMIN" ? "欢迎回来，管理员" : "欢迎回来，值班工程师";
                $("welcomeSub").textContent = role === "ADMIN"
                    ? "当前令牌拥有管理员权限，可查看管理控制台中的实例 Flag。"
                    : "当前令牌为普通值班角色，仅可查看值班概览与服务告警。";

                if (role === "ADMIN") {
                    return loadAdminFlag(token);
                }
                return null;
            })
            .catch(function () {
                $("welcomeSub").textContent = "会话校验失败，请退出后重新登录。";
            });

        apiGet("/api/overview", token)
            .then(function (result) {
                if (!result.ok) {
                    throw new Error("overview-failed");
                }
                renderServices(result.data.services);
                renderAlerts(result.data.alerts);
            })
            .catch(function (err) {
                if (err && err.message !== "unauthorized") {
                    renderServices([]);
                    renderAlerts([]);
                }
            });
    }

    if (page === "login") {
        initLogin();
    } else if (page === "console") {
        initConsole();
    }
})();