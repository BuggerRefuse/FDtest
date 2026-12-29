/* Polaris 账号中心前端脚本：所有服务端数据均通过 textContent 写入，不做 HTML 字符串拼接。 */
(function () {
    "use strict";

    function byId(id) {
        return document.getElementById(id);
    }

    function showMessage(el, text, kind) {
        if (!el) {
            return;
        }
        el.textContent = text;
        el.className = "notice " + (kind || "ok");
        el.hidden = false;
    }

    function hideMessage(el) {
        if (el) {
            el.hidden = true;
        }
    }

    async function postJSON(url, payload) {
        const resp = await fetch(url, {
            method: "POST",
            credentials: "same-origin",
            headers: { "Content-Type": "application/json", "Accept": "application/json" },
            body: JSON.stringify(payload),
        });
        let data = {};
        try {
            data = await resp.json();
        } catch (err) {
            data = {};
        }
        return { status: resp.status, data: data };
    }

    function initLogin() {
        const form = byId("loginForm");
        const message = byId("formMessage");
        const button = byId("submitBtn");
        form.addEventListener("submit", async function (event) {
            event.preventDefault();
            hideMessage(message);
            const username = byId("username").value.trim();
            const password = byId("password").value;
            if (!username || !password) {
                showMessage(message, "请输入账号和密码。", "error");
                return;
            }
            button.disabled = true;
            try {
                const res = await postJSON("/api/login", { username: username, password: password });
                if (res.status === 200) {
                    window.location.href = "/console";
                    return;
                }
                showMessage(message, res.data.error || "登录失败，请稍后重试。", "error");
            } catch (err) {
                showMessage(message, "网络异常，请稍后重试。", "error");
            } finally {
                button.disabled = false;
            }
        });
    }

    function initForgot() {
        const form = byId("forgotForm");
        const message = byId("formMessage");
        const button = byId("submitBtn");
        form.addEventListener("submit", async function (event) {
            event.preventDefault();
            hideMessage(message);
            const username = byId("username").value.trim();
            if (!username) {
                showMessage(message, "请输入要找回的账号名。", "error");
                return;
            }
            button.disabled = true;
            try {
                const res = await postJSON("/api/password/forgot", { username: username });
                if (res.status === 200) {
                    showMessage(message, res.data.message || "重置令牌已发送至站内信箱。", "ok");
                } else {
                    showMessage(message, res.data.error || "请求失败，请稍后重试。", "error");
                }
            } catch (err) {
                showMessage(message, "网络异常，请稍后重试。", "error");
            } finally {
                button.disabled = false;
            }
        });
    }

    function initReset() {
        const form = byId("resetForm");
        const message = byId("formMessage");
        const button = byId("submitBtn");
        form.addEventListener("submit", async function (event) {
            event.preventDefault();
            hideMessage(message);
            const username = byId("username").value.trim();
            const token = byId("token").value.trim();
            const newPassword = byId("newPassword").value;
            if (!username || !token || !newPassword) {
                showMessage(message, "请填写账号、重置令牌和新密码。", "error");
                return;
            }
            button.disabled = true;
            try {
                const res = await postJSON("/api/password/reset", {
                    username: username,
                    token: token,
                    newPassword: newPassword,
                });
                if (res.status === 200) {
                    showMessage(message, res.data.message || "密码已重置，请使用新密码登录。", "ok");
                    form.reset();
                } else {
                    showMessage(message, res.data.error || "重置失败，请检查令牌后重试。", "error");
                }
            } catch (err) {
                showMessage(message, "网络异常，请稍后重试。", "error");
            } finally {
                button.disabled = false;
            }
        });
    }

    function renderMailbox(messages) {
        const list = byId("mailboxList");
        while (list.firstChild) {
            list.removeChild(list.firstChild);
        }
        if (!messages || messages.length === 0) {
            const empty = document.createElement("p");
            empty.className = "empty";
            empty.textContent = "信箱为空。";
            list.appendChild(empty);
            return;
        }
        messages.forEach(function (msg) {
            const item = document.createElement("article");
            item.className = "mail-item";

            const top = document.createElement("div");
            top.className = "mail-top";
            const subject = document.createElement("span");
            subject.className = "mail-subject";
            subject.textContent = msg.subject || "（无主题）";
            const time = document.createElement("span");
            time.className = "mail-time";
            time.textContent = formatTime(msg.createdAt);
            top.appendChild(subject);
            top.appendChild(time);

            const body = document.createElement("p");
            body.className = "mail-body";
            body.textContent = msg.body || "";

            item.appendChild(top);
            item.appendChild(body);
            list.appendChild(item);
        });
    }

    function formatTime(value) {
        if (!value) {
            return "";
        }
        const date = new Date(value);
        if (isNaN(date.getTime())) {
            return String(value);
        }
        return date.toLocaleString("zh-CN", { hour12: false });
    }

    async function initConsole() {
        const logoutBtn = byId("logoutBtn");
        logoutBtn.addEventListener("click", async function () {
            try {
                await postJSON("/api/logout", {});
            } catch (err) {
                /* 忽略网络异常，直接回登录页 */
            }
            window.location.href = "/";
        });

        const meResp = await fetch("/api/me", { credentials: "same-origin", headers: { "Accept": "application/json" } });
        if (meResp.status === 401) {
            window.location.replace("/");
            return;
        }
        const meData = await meResp.json();
        const user = meData.user || {};
        byId("userChip").textContent = (user.displayName || user.username || "未知用户") + " · " + (user.role === "admin" ? "管理员" : "普通成员");
        byId("welcomeTitle").textContent = "你好，" + (user.displayName || user.username || "");
        byId("welcomeSub").textContent = user.role === "admin"
            ? "当前账号拥有管理员角色，可查看管理控制台。"
            : "当前账号为普通成员，仅可查看本人账号信息与站内信箱。";
        byId("accountName").textContent = user.username || "—";
        byId("accountDisplay").textContent = user.displayName || "—";
        byId("accountRole").textContent = user.role || "—";

        try {
            const mailResp = await fetch("/api/mailbox", { credentials: "same-origin", headers: { "Accept": "application/json" } });
            const mailData = await mailResp.json();
            renderMailbox(mailData.messages || []);
        } catch (err) {
            renderMailbox([]);
        }

        if (user.role === "admin") {
            const card = byId("adminCard");
            card.hidden = false;
            try {
                const flagResp = await fetch("/api/admin/flag", { credentials: "same-origin", headers: { "Accept": "application/json" } });
                const flagData = await flagResp.json();
                byId("flagValue").textContent = flagData.flag || "（读取失败）";
            } catch (err) {
                byId("flagValue").textContent = "（读取失败）";
            }
        }
    }

    function boot() {
        const page = document.body.getAttribute("data-page");
        if (page === "login") {
            initLogin();
        } else if (page === "forgot") {
            initForgot();
        } else if (page === "reset") {
            initReset();
        } else if (page === "console") {
            initConsole();
        }
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", boot);
    } else {
        boot();
    }
})();