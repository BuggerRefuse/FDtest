/* FlowDesk 任务中心前端脚本：所有服务端数据均通过 textContent 写入，不做 HTML 字符串拼接。 */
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

    function statusInfo(status) {
        const map = {
            SUCCESS: { label: "成功", cls: "success" },
            RUNNING: { label: "运行中", cls: "running" },
            FAILED: { label: "失败", cls: "failed" },
            QUEUED: { label: "排队中", cls: "queued" },
        };
        return map[status] || { label: status || "未知", cls: "queued" };
    }

    function initLogin() {
        const form = byId("loginForm");
        const message = byId("formMessage");
        const button = byId("submitBtn");
        form.addEventListener("submit", async function (event) {
            event.preventDefault();
            message.hidden = true;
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

    function renderDetail(task) {
        const card = byId("detailCard");
        card.hidden = false;
        byId("detailTitle").textContent = task.title || "任务详情";
        const info = statusInfo(task.status);
        const badge = byId("detailStatus");
        badge.textContent = info.label;
        badge.className = "badge " + info.cls;
        byId("detailId").textContent = task.id === undefined ? "—" : "#" + task.id;
        byId("detailOwner").textContent = task.owner || "—";
        byId("detailTime").textContent = formatTime(task.updatedAt) || "—";
        byId("detailResult").textContent = task.result || "（该任务没有输出）";
        card.scrollIntoView({ behavior: "smooth", block: "nearest" });
    }

    function renderTasks(tasks) {
        const list = byId("taskList");
        while (list.firstChild) {
            list.removeChild(list.firstChild);
        }
        if (!tasks || tasks.length === 0) {
            const empty = document.createElement("li");
            empty.className = "empty";
            empty.textContent = "暂无任务。";
            list.appendChild(empty);
            return;
        }
        tasks.forEach(function (task) {
            const item = document.createElement("li");

            const button = document.createElement("button");
            button.type = "button";
            button.className = "task-item";
            button.setAttribute("data-task-id", String(task.id));

            const main = document.createElement("span");
            main.className = "task-main";
            const title = document.createElement("span");
            title.className = "task-title";
            title.textContent = task.title || "未命名任务";
            const summary = document.createElement("span");
            summary.className = "task-summary";
            summary.textContent = task.summary || "";
            main.appendChild(title);
            main.appendChild(summary);

            const side = document.createElement("span");
            side.className = "task-side";
            const info = statusInfo(task.status);
            const badge = document.createElement("span");
            badge.className = "badge " + info.cls;
            badge.textContent = info.label;
            const id = document.createElement("span");
            id.className = "task-id";
            id.textContent = "#" + task.id;
            side.appendChild(badge);
            side.appendChild(id);

            button.appendChild(main);
            button.appendChild(side);

            button.addEventListener("click", async function () {
                const siblings = list.querySelectorAll(".task-item.selected");
                siblings.forEach(function (el) {
                    el.classList.remove("selected");
                });
                button.classList.add("selected");
                try {
                    const resp = await fetch("/api/tasks/" + encodeURIComponent(String(task.id)), {
                        credentials: "same-origin",
                        headers: { "Accept": "application/json" },
                    });
                    const data = await resp.json();
                    if (resp.status === 200 && data.task) {
                        renderDetail(data.task);
                    }
                } catch (err) {
                    /* 详情加载失败时保持当前视图 */
                }
            });

            item.appendChild(button);
            list.appendChild(item);
        });
    }

    async function initConsole() {
        byId("logoutBtn").addEventListener("click", async function () {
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
        byId("userChip").textContent = (user.displayName || user.username || "未知用户") + " · " + (user.role === "developer" ? "开发成员" : (user.role || "成员"));
        byId("welcomeTitle").textContent = (user.displayName || user.username || "") + " 的任务";

        try {
            const resp = await fetch("/api/tasks", { credentials: "same-origin", headers: { "Accept": "application/json" } });
            const data = await resp.json();
            renderTasks(data.tasks || []);
        } catch (err) {
            renderTasks([]);
        }
    }

    function boot() {
        const page = document.body.getAttribute("data-page");
        if (page === "login") {
            initLogin();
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