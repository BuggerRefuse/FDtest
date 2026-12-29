(function () {
    "use strict";

    var LOGIN_MESSAGES = {
        "1": { text: "用户名或密码错误，请检查后重试。", type: "error" },
        "login_required": { text: "请先登录后再查看订单。", type: "info" },
        "loggedout": { text: "您已退出登录，期待您的下次访问。", type: "success" }
    };

    function setText(element, value) {
        if (element) {
            element.textContent = value === null || value === undefined ? "" : String(value);
        }
    }

    function showAlert(element, message, type) {
        if (!element) {
            return;
        }
        element.className = "alert " + (type || "error");
        element.textContent = message;
        element.hidden = false;
    }

    function hideAlert(element) {
        if (element) {
            element.hidden = true;
        }
    }

    function redirectToLogin() {
        window.location.replace("/?error=login_required");
    }

    /* ---------- Login page ---------- */

    function initLoginPage() {
        var alertBox = document.getElementById("login-alert");
        var form = document.getElementById("login-form");
        var usernameInput = document.getElementById("username");
        var passwordInput = document.getElementById("password");
        var fillButton = document.getElementById("fill-demo");

        if (!form || !usernameInput || !passwordInput) {
            return;
        }

        // 仅按固定错误码映射文案，不把 URL 参数原样写入页面。
        var params = new URLSearchParams(window.location.search);
        var errorCode = params.get("error");
        if (errorCode && Object.prototype.hasOwnProperty.call(LOGIN_MESSAGES, errorCode)) {
            var item = LOGIN_MESSAGES[errorCode];
            showAlert(alertBox, item.text, item.type);
        }

        if (fillButton) {
            fillButton.addEventListener("click", function () {
                usernameInput.value = "alice";
                passwordInput.value = "alice123";
                passwordInput.focus();
            });
        }

        form.addEventListener("submit", function () {
            // 让浏览器原生的 required 校验先通过；随后短暂禁用按钮，避免重复触发。
            var submitButton = form.querySelector('button[type="submit"]');
            if (submitButton) {
                window.setTimeout(function () {
                    submitButton.disabled = true;
                }, 0);
            }
        });
    }

    /* ---------- Orders page ---------- */

    function initOrdersPage() {
        var els = {
            avatar: document.getElementById("user-avatar"),
            userName: document.getElementById("user-display-name"),
            username: document.getElementById("user-username"),
            today: document.getElementById("today-label"),
            statTotal: document.getElementById("stat-total"),
            statActive: document.getElementById("stat-active"),
            statAmount: document.getElementById("stat-amount"),
            countNote: document.getElementById("order-count-note"),
            refresh: document.getElementById("refresh-button"),
            refreshLabel: document.getElementById("refresh-label"),
            ordersAlert: document.getElementById("orders-alert"),
            ordersLoading: document.getElementById("orders-loading"),
            ordersEmpty: document.getElementById("orders-empty"),
            tableWrap: document.getElementById("orders-table-wrap"),
            tbody: document.getElementById("orders-tbody"),
            overlay: document.getElementById("detail-overlay"),
            dialog: document.getElementById("detail-dialog"),
            close: document.getElementById("detail-close"),
            detailLoading: document.getElementById("detail-loading"),
            detailAlert: document.getElementById("detail-alert"),
            detailContent: document.getElementById("detail-content"),
            detailOrderNo: document.getElementById("detail-order-no"),
            detailProduct: document.getElementById("detail-product"),
            detailPlan: document.getElementById("detail-plan"),
            detailStatus: document.getElementById("detail-status"),
            detailAmount: document.getElementById("detail-amount"),
            detailDate: document.getElementById("detail-date"),
            detailCustomer: document.getElementById("detail-customer"),
            detailCompany: document.getElementById("detail-company"),
            detailPhone: document.getElementById("detail-phone"),
            detailRemark: document.getElementById("detail-remark")
        };

        var state = {
            loadingOrders: false,
            modalOpen: false,
            detailToken: 0,
            lastTrigger: null
        };

        function formatAmount(value) {
            var number = Number(value);
            if (!Number.isFinite(number)) {
                return "—";
            }
            return "¥" + number.toLocaleString("zh-CN", {
                minimumFractionDigits: 2,
                maximumFractionDigits: 2
            });
        }

        function formatDate(value) {
            var text = value === null || value === undefined ? "" : String(value);
            var match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(text);
            if (!match) {
                return text || "—";
            }
            return match[1] + "年" + Number(match[2]) + "月" + Number(match[3]) + "日";
        }

        function formatToday() {
            try {
                var formatter = new Intl.DateTimeFormat("zh-CN", {
                    year: "numeric",
                    month: "long",
                    day: "numeric",
                    weekday: "long"
                });
                setText(els.today, formatter.format(new Date()));
            } catch (error) {
                setText(els.today, "");
            }
        }

        function statusTone(status) {
            if (status === "已完成") {
                return "success";
            }
            if (status === "处理中") {
                return "info";
            }
            if (status === "待确认") {
                return "warning";
            }
            return "neutral";
        }

        async function fetchJson(url) {
            var response = await fetch(url, {
                method: "GET",
                credentials: "same-origin",
                cache: "no-store",
                headers: { "Accept": "application/json" }
            });
            var data = null;
            try {
                data = await response.json();
            } catch (error) {
                data = null;
            }
            return { ok: response.ok, status: response.status, data: data };
        }

        function setStats(orders) {
            var total = orders.length;
            var active = orders.filter(function (order) {
                return order.status === "处理中" || order.status === "待确认";
            }).length;
            var amount = orders.reduce(function (sum, order) {
                var number = Number(order.amount);
                return sum + (Number.isFinite(number) ? number : 0);
            }, 0);

            setText(els.statTotal, String(total));
            setText(els.statActive, String(active));
            setText(els.statAmount, formatAmount(amount));
        }

        function buildOrderRow(order) {
            var tr = document.createElement("tr");

            var tdNo = document.createElement("td");
            tdNo.className = "order-no-cell";
            setText(tdNo, order.orderNo || "—");
            tr.appendChild(tdNo);

            var tdProduct = document.createElement("td");
            var productName = document.createElement("div");
            productName.className = "product-name";
            setText(productName, order.productName || "—");
            var planName = document.createElement("div");
            planName.className = "plan-name";
            setText(planName, order.planName || "");
            tdProduct.appendChild(productName);
            tdProduct.appendChild(planName);
            tr.appendChild(tdProduct);

            var tdAmount = document.createElement("td");
            tdAmount.className = "amount-cell";
            setText(tdAmount, formatAmount(order.amount));
            tr.appendChild(tdAmount);

            var tdDate = document.createElement("td");
            tdDate.className = "date-cell";
            setText(tdDate, order.createdAt || "—");
            tr.appendChild(tdDate);

            var tdStatus = document.createElement("td");
            var pill = document.createElement("span");
            pill.className = "status-pill " + statusTone(order.status);
            setText(pill, order.status || "未知");
            tdStatus.appendChild(pill);
            tr.appendChild(tdStatus);

            var tdAction = document.createElement("td");
            tdAction.className = "col-action";
            var button = document.createElement("button");
            button.type = "button";
            button.className = "btn soft small view-detail";
            button.dataset.orderId = String(order.id);
            button.setAttribute("aria-label", "查看订单 " + (order.orderNo || order.id) + " 的详情");
            button.textContent = "查看详情";
            tdAction.appendChild(button);
            tr.appendChild(tdAction);

            return tr;
        }

        function renderOrders(orders) {
            var list = Array.isArray(orders) ? orders : [];
            setStats(list);
            setText(
                els.countNote,
                list.length === 0 ? "当前账户下暂无订单" : "共 " + list.length + " 笔订单 · 按时间倒序"
            );
            els.tbody.replaceChildren();

            if (list.length === 0) {
                els.ordersEmpty.hidden = false;
                els.tableWrap.hidden = true;
                return;
            }

            var fragment = document.createDocumentFragment();
            list.forEach(function (order) {
                fragment.appendChild(buildOrderRow(order));
            });
            els.tbody.appendChild(fragment);
            els.ordersEmpty.hidden = true;
            els.tableWrap.hidden = false;
        }

        async function loadProfile() {
            try {
                var result = await fetchJson("/api/me");
                if (result.status === 401) {
                    redirectToLogin();
                    return;
                }
                if (!result.ok || !result.data) {
                    setText(els.userName, "当前用户");
                    setText(els.username, "");
                    return;
                }
                var name = result.data.displayName || result.data.username || "当前用户";
                setText(els.userName, name);
                setText(els.username, result.data.username ? "@" + result.data.username : "");
                setText(els.avatar, Array.from(String(name))[0] || "U");
            } catch (error) {
                setText(els.userName, "当前用户");
                setText(els.username, "");
            }
        }

        async function loadOrders() {
            if (state.loadingOrders) {
                return;
            }
            state.loadingOrders = true;
            hideAlert(els.ordersAlert);
            setText(els.countNote, "正在获取订单信息…");
            els.ordersLoading.hidden = false;
            els.ordersEmpty.hidden = true;
            els.tableWrap.hidden = true;
            els.refresh.disabled = true;
            els.refresh.classList.add("is-busy");
            setText(els.refreshLabel, "刷新中…");

            try {
                var result = await fetchJson("/api/orders");
                if (result.status === 401) {
                    redirectToLogin();
                    return;
                }
                if (!result.ok || !result.data || !Array.isArray(result.data.orders)) {
                    setText(els.countNote, "订单加载失败");
                    showAlert(els.ordersAlert, "订单加载失败，请稍后重试。", "error");
                    return;
                }
                renderOrders(result.data.orders);
            } catch (error) {
                setText(els.countNote, "订单加载失败");
                showAlert(els.ordersAlert, "无法连接服务，请检查网络后重试。", "error");
            } finally {
                state.loadingOrders = false;
                els.ordersLoading.hidden = true;
                els.refresh.disabled = false;
                els.refresh.classList.remove("is-busy");
                setText(els.refreshLabel, "刷新");
            }
        }

        function clearOrderHash() {
            if (/^#order-\d+$/.test(window.location.hash)) {
                window.history.replaceState(null, "", window.location.pathname + window.location.search);
            }
        }

        function writeOrderHash(orderId) {
            var nextHash = "#order-" + orderId;
            if (window.location.hash !== nextHash) {
                try {
                    window.history.replaceState(
                        null,
                        "",
                        window.location.pathname + window.location.search + nextHash
                    );
                } catch (error) {
                    // 忽略历史 API 不可用的情况，不影响详情展示。
                }
            }
        }

        function fillDetail(order) {
            setText(els.detailOrderNo, order.orderNo || "订单编号 —");
            setText(els.detailProduct, order.productName || "—");
            setText(els.detailPlan, order.planName || "");
            els.detailStatus.className = "status-pill " + statusTone(order.status);
            setText(els.detailStatus, order.status || "未知");
            setText(els.detailAmount, formatAmount(order.amount));
            setText(els.detailDate, formatDate(order.createdAt));
            setText(els.detailCustomer, order.customerName || "—");
            setText(els.detailCompany, order.customerCompany || "—");
            setText(els.detailPhone, order.contactPhone || "—");
            setText(els.detailRemark, order.remark || "暂无备注");
        }

        async function openDetail(rawOrderId, options) {
            var orderId = String(rawOrderId === null || rawOrderId === undefined ? "" : rawOrderId);
            if (!/^\d+$/.test(orderId)) {
                return;
            }
            var settings = options || {};
            if (settings.trigger) {
                state.lastTrigger = settings.trigger;
            } else if (!state.modalOpen) {
                state.lastTrigger = null;
            }
            var token = ++state.detailToken;
            state.modalOpen = true;

            els.overlay.hidden = false;
            document.body.classList.add("modal-open");
            if (settings.updateHash !== false) {
                writeOrderHash(orderId);
            }

            els.detailLoading.hidden = false;
            els.detailContent.hidden = true;
            hideAlert(els.detailAlert);
            els.detailStatus.className = "status-pill";
            window.requestAnimationFrame(function () {
                try {
                    els.close.focus({ preventScroll: true });
                } catch (error) {
                    // 忽略焦点调用失败。
                }
            });

            try {
                var result = await fetchJson("/api/orders/" + encodeURIComponent(orderId));
                if (token !== state.detailToken) {
                    return;
                }
                if (result.status === 401) {
                    closeDetail({ restoreFocus: false, clearHash: false });
                    redirectToLogin();
                    return;
                }
                els.detailLoading.hidden = true;
                if (!result.ok || !result.data) {
                    var message = result.status === 404
                        ? "未找到该订单，请检查订单编号后重试。"
                        : "订单详情加载失败，请稍后重试。";
                    showAlert(els.detailAlert, message, "error");
                    return;
                }
                fillDetail(result.data);
                els.detailContent.hidden = false;
            } catch (error) {
                if (token !== state.detailToken) {
                    return;
                }
                els.detailLoading.hidden = true;
                showAlert(els.detailAlert, "无法连接服务，请稍后重试。", "error");
            }
        }

        function closeDetail(options) {
            var settings = options || {};
            state.detailToken += 1;
            if (!state.modalOpen) {
                if (settings.clearHash !== false) {
                    clearOrderHash();
                }
                return;
            }
            state.modalOpen = false;
            els.overlay.hidden = true;
            document.body.classList.remove("modal-open");
            if (settings.clearHash !== false) {
                clearOrderHash();
            }
            if (settings.restoreFocus !== false) {
                var target = state.lastTrigger;
                state.lastTrigger = null;
                if (target && document.contains(target) && typeof target.focus === "function") {
                    try {
                        target.focus({ preventScroll: true });
                    } catch (error) {
                        // 忽略焦点恢复失败。
                    }
                }
            }
        }

        function syncDetailFromHash() {
            var match = /^#order-(\d+)$/.exec(window.location.hash);
            if (match) {
                openDetail(match[1], { updateHash: false });
            } else if (state.modalOpen) {
                closeDetail({ clearHash: false, restoreFocus: false });
            }
        }

        function trapDialogFocus(event) {
            if (event.key !== "Tab" || els.overlay.hidden) {
                return;
            }
            var focusable = els.dialog.querySelectorAll(
                'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), ' +
                'textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
            );
            var visible = Array.prototype.filter.call(focusable, function (node) {
                return node.getClientRects().length > 0;
            });
            if (visible.length === 0) {
                event.preventDefault();
                els.dialog.focus();
                return;
            }
            var first = visible[0];
            var last = visible[visible.length - 1];
            if (event.shiftKey && (document.activeElement === first || document.activeElement === els.dialog)) {
                event.preventDefault();
                last.focus();
            } else if (!event.shiftKey && document.activeElement === last) {
                event.preventDefault();
                first.focus();
            }
        }

        formatToday();

        if (els.tbody) {
            els.tbody.addEventListener("click", function (event) {
                var target = event.target;
                if (!target || typeof target.closest !== "function") {
                    return;
                }
                var button = target.closest("button[data-order-id]");
                if (!button) {
                    return;
                }
                openDetail(button.dataset.orderId, { updateHash: true, trigger: button });
            });
        }

        if (els.refresh) {
            els.refresh.addEventListener("click", function () {
                loadOrders();
            });
        }

        if (els.close) {
            els.close.addEventListener("click", function () {
                closeDetail();
            });
        }

        if (els.overlay) {
            els.overlay.addEventListener("click", function (event) {
                if (event.target === els.overlay) {
                    closeDetail();
                }
            });
        }

        if (els.dialog) {
            els.dialog.addEventListener("keydown", trapDialogFocus);
        }

        document.addEventListener("keydown", function (event) {
            if (event.key === "Escape" && state.modalOpen) {
                closeDetail();
            }
        });

        window.addEventListener("hashchange", syncDetailFromHash);

        Promise.all([loadProfile(), loadOrders()]).then(function () {
            syncDetailFromHash();
        });
    }

    function init() {
        var page = document.body ? document.body.dataset.page : "";
        if (page === "orders") {
            initOrdersPage();
        } else if (page === "login") {
            initLoginPage();
        }
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", init);
    } else {
        init();
    }
})();
