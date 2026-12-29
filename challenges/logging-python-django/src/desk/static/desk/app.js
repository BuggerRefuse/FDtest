(function () {
    "use strict";

    var page = document.body.getAttribute("data-page");

    function $(id) {
        return document.getElementById(id);
    }

    /* ---------- 支持台首页：登录 / 工单 / 退出 ---------- */
    function initIndex() {
        var loginForm = $("loginForm");
        if (loginForm) {
            var messageEl = $("formMessage");
            var submitBtn = $("submitBtn");

            loginForm.addEventListener("submit", function (event) {
                event.preventDefault();
                messageEl.hidden = true;
                messageEl.textContent = "";

                var username = $("username").value.trim();
                var password = $("password").value;
                if (!username || !password) {
                    messageEl.textContent = "请输入账号和密码。";
                    messageEl.hidden = false;
                    return;
                }

                submitBtn.disabled = true;
                submitBtn.textContent = "登录中…";

                fetch("/api/login", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ username: username, password: password })
                })
                    .then(function (resp) {
                        return resp.json().catch(function () { return {}; }).then(function (data) {
                            return { ok: resp.ok, data: data };
                        });
                    })
                    .then(function (result) {
                        if (!result.ok || !result.data.ok) {
                            messageEl.textContent = result.data.error || "登录失败，请稍后再试。";
                            messageEl.hidden = false;
                            return;
                        }
                        window.location.reload();
                    })
                    .catch(function () {
                        messageEl.textContent = "网络异常，请检查服务是否正常运行。";
                        messageEl.hidden = false;
                    })
                    .then(function () {
                        submitBtn.disabled = false;
                        submitBtn.textContent = "登录支持台";
                    });
            });
        }

        var logoutBtn = $("logoutBtn");
        if (logoutBtn) {
            logoutBtn.addEventListener("click", function () {
                fetch("/api/logout", { method: "POST" })
                    .then(function () { window.location.reload(); })
                    .catch(function () { window.location.href = "/"; });
            });
        }

        var ticketList = $("ticketList");
        if (ticketList) {
            loadTickets(ticketList);
        }
    }

    function priorityBadge(priority) {
        var badge = document.createElement("span");
        if (priority === "高") {
            badge.className = "badge badge-high";
        } else if (priority === "中") {
            badge.className = "badge badge-mid";
        } else {
            badge.className = "badge badge-low";
        }
        badge.textContent = "优先级 " + (priority || "—");
        return badge;
    }

    function renderTickets(ticketList, tickets) {
        ticketList.textContent = "";
        if (!tickets || tickets.length === 0) {
            var empty = document.createElement("li");
            empty.className = "empty";
            empty.textContent = "当前没有待办工单。";
            ticketList.appendChild(empty);
            return;
        }
        tickets.forEach(function (ticket) {
            var item = document.createElement("li");
            item.className = "ticket-item";

            var top = document.createElement("div");
            top.className = "ticket-top";

            var idEl = document.createElement("span");
            idEl.className = "ticket-id";
            idEl.textContent = ticket.id || "TK-0000";

            var titleEl = document.createElement("span");
            titleEl.className = "ticket-title";
            titleEl.textContent = ticket.title || "未命名工单";

            top.appendChild(idEl);
            top.appendChild(titleEl);
            top.appendChild(priorityBadge(ticket.priority));

            var statusBadge = document.createElement("span");
            statusBadge.className = ticket.status === "已解决" ? "badge badge-done" : "badge badge-status";
            statusBadge.textContent = ticket.status || "未知状态";
            top.appendChild(statusBadge);

            var meta = document.createElement("div");
            meta.className = "ticket-meta";

            var reporter = document.createElement("span");
            reporter.textContent = "报障人：" + (ticket.reporter || "—");

            var updated = document.createElement("span");
            updated.textContent = "更新：" + (ticket.updatedAt || "—");

            meta.appendChild(reporter);
            meta.appendChild(updated);

            item.appendChild(top);
            item.appendChild(meta);
            ticketList.appendChild(item);
        });
    }

    function loadTickets(ticketList) {
        fetch("/api/tickets", { cache: "no-store" })
            .then(function (resp) {
                if (resp.status === 401) {
                    window.location.reload();
                    throw new Error("unauthorized");
                }
                return resp.json().catch(function () { return {}; });
            })
            .then(function (data) {
                renderTickets(ticketList, data.tickets);
            })
            .catch(function (err) {
                if (err && err.message !== "unauthorized") {
                    renderTickets(ticketList, []);
                }
            });
    }

    /* ---------- 管理员应急恢复 ---------- */
    function initRecovery() {
        var form = $("recoveryForm");
        var pinInput = $("pin");
        var messageEl = $("recoveryMessage");
        var button = $("recoveryBtn");

        function showMessage(text) {
            messageEl.textContent = text;
            messageEl.hidden = false;
        }

        form.addEventListener("submit", function (event) {
            event.preventDefault();
            messageEl.hidden = true;
            messageEl.textContent = "";

            var pin = pinInput.value.trim();
            if (!/^[0-9]{4}$/.test(pin)) {
                showMessage("请输入 4 位数字恢复 PIN。");
                return;
            }

            button.disabled = true;
            button.textContent = "验证中…";

            fetch("/api/recovery", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ pin: pin })
            })
                .then(function (resp) {
                    return resp.json().catch(function () { return {}; }).then(function (data) {
                        return { ok: resp.ok, data: data };
                    });
                })
                .then(function (result) {
                    if (result.ok && result.data.ok) {
                        window.location.href = result.data.redirect || "/console/";
                        return;
                    }
                    showMessage(result.data.message || "恢复 PIN 不正确。");
                    pinInput.value = "";
                    pinInput.focus();
                })
                .catch(function () {
                    showMessage("网络异常，请检查服务是否正常运行。");
                })
                .then(function () {
                    button.disabled = false;
                    button.textContent = "验证并恢复";
                });
        });
    }

    /* ---------- 管理员控制台 ---------- */
    function initConsole() {
        var logoutBtn = $("logoutBtn");
        if (logoutBtn) {
            logoutBtn.addEventListener("click", function () {
                fetch("/api/logout", { method: "POST" })
                    .then(function () { window.location.href = "/"; })
                    .catch(function () { window.location.href = "/"; });
            });
        }

        var flagValue = $("flagValue");
        var flagMessage = $("flagMessage");

        fetch("/api/admin/flag", { cache: "no-store" })
            .then(function (resp) {
                if (resp.status === 403 || resp.status === 401) {
                    window.location.href = "/recovery/";
                    throw new Error("forbidden");
                }
                return resp.json().catch(function () { return {}; }).then(function (data) {
                    return { ok: resp.ok, data: data };
                });
            })
            .then(function (result) {
                if (result.ok && result.data.flag) {
                    flagValue.textContent = result.data.flag;
                } else {
                    flagValue.textContent = "—";
                    flagMessage.textContent = result.data.error || "读取实例 Flag 失败，请稍后重试。";
                    flagMessage.hidden = false;
                }
            })
            .catch(function (err) {
                if (err && err.message !== "forbidden") {
                    flagValue.textContent = "—";
                    flagMessage.textContent = "网络异常，请检查服务是否正常运行。";
                    flagMessage.hidden = false;
                }
            });
    }

    if (page === "index") {
        initIndex();
    } else if (page === "recovery") {
        initRecovery();
    } else if (page === "console") {
        initConsole();
    }
})();