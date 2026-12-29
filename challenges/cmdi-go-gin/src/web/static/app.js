(function () {
    'use strict';

    var form = document.getElementById('diagnoseForm');
    var hostInput = document.getElementById('host');
    var submitBtn = document.getElementById('submitBtn');
    var submitLabel = submitBtn.querySelector('.btn-label');
    var formMessage = document.getElementById('formMessage');
    var resultCard = document.getElementById('resultCard');
    var statusBadge = document.getElementById('statusBadge');
    var resultTarget = document.getElementById('resultTarget');
    var resultExit = document.getElementById('resultExit');
    var resultDuration = document.getElementById('resultDuration');
    var resultOutput = document.getElementById('resultOutput');
    var resultFoot = document.getElementById('resultFoot');
    var copyBtn = document.getElementById('copyBtn');

    var idleLabel = submitLabel.textContent;
    var lastOutput = '';

    function showMessage(message) {
        formMessage.textContent = message;
        formMessage.hidden = false;
    }

    function clearMessage() {
        formMessage.textContent = '';
        formMessage.hidden = true;
    }

    function setLoading(loading) {
        submitBtn.disabled = loading;
        submitBtn.classList.toggle('is-loading', loading);
        submitLabel.textContent = loading ? '诊断中…' : idleLabel;
    }

    // 所有来自服务端的字段都只通过 textContent 写入，不拼接或解析 HTML。
    function applyResult(data) {
        lastOutput = typeof data.output === 'string' ? data.output : '';
        resultTarget.textContent = typeof data.host === 'string' ? data.host : '';
        resultExit.textContent = String(data.exitCode === undefined ? '—' : data.exitCode);
        resultDuration.textContent = String(data.durationMs === undefined ? '—' : data.durationMs) + ' ms';
        resultOutput.textContent = lastOutput || '（无输出）';

        resultFoot.hidden = true;
        resultFoot.textContent = '';

        if (data.timedOut) {
            statusBadge.textContent = '诊断超时';
            statusBadge.className = 'badge badge-timeout';
            resultFoot.textContent = '探测在限定时间内未完成，已终止本次诊断。';
            resultFoot.hidden = false;
        } else if (data.exitCode === 0) {
            statusBadge.textContent = '目标可达';
            statusBadge.className = 'badge badge-ok';
        } else {
            statusBadge.textContent = '诊断异常';
            statusBadge.className = 'badge badge-error';
            resultFoot.textContent = '探测未成功完成，请检查目标地址或网络连通性后重试。';
            resultFoot.hidden = false;
        }

        if (data.truncated) {
            resultFoot.textContent = '输出内容较长，页面仅展示前 64 KiB。';
            resultFoot.hidden = false;
        }

        resultCard.hidden = false;
        copyBtn.hidden = !lastOutput || !navigator.clipboard;
    }

    form.addEventListener('submit', async function (event) {
        event.preventDefault();
        clearMessage();

        var host = hostInput.value.trim();
        if (!host) {
            showMessage('请输入目标主机或 IP 地址。');
            hostInput.focus();
            return;
        }

        setLoading(true);
        try {
            var response = await fetch('/api/diagnose', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify({ host: host })
            });

            var data = null;
            try {
                data = await response.json();
            } catch (parseError) {
                data = null;
            }

            if (!response.ok || !data) {
                showMessage((data && typeof data.error === 'string' && data.error) || '诊断请求失败，请稍后重试。');
                return;
            }
            applyResult(data);
        } catch (networkError) {
            showMessage('无法连接诊断服务，请检查网络后重试。');
        } finally {
            setLoading(false);
        }
    });

    document.querySelectorAll('.chip').forEach(function (chip) {
        chip.addEventListener('click', function () {
            hostInput.value = chip.dataset.host || '';
            hostInput.focus();
        });
    });

    copyBtn.addEventListener('click', async function () {
        if (!lastOutput || !navigator.clipboard) {
            return;
        }
        try {
            await navigator.clipboard.writeText(lastOutput);
            copyBtn.textContent = '已复制';
        } catch (copyError) {
            copyBtn.textContent = '复制失败';
        }
        window.setTimeout(function () {
            copyBtn.textContent = '复制输出';
        }, 1500);
    });
})();
