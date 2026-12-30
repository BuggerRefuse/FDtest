(function () {
    'use strict';

    const form = document.getElementById('feedbackForm');
    const titleInput = document.getElementById('title');
    const contentInput = document.getElementById('content');
    const submitButton = document.getElementById('submitButton');
    const resetButton = document.getElementById('resetButton');
    const formMessage = document.getElementById('formMessage');

    const emptyStatus = document.getElementById('emptyStatus');
    const statusPanel = document.getElementById('statusPanel');
    const submissionId = document.getElementById('submissionId');
    const statusBadge = document.getElementById('statusBadge');
    const statusDetail = document.getElementById('statusDetail');
    const noticeBody = document.getElementById('noticeBody');
    const noticeMeta = document.getElementById('noticeMeta');
    const refreshNotice = document.getElementById('refreshNotice');

    let pollTimer = null;
    let pollAttempts = 0;

    const STATUS_META = {
        pending: { label: '排队中', className: 'pending', detail: '已进入审核队列，请稍候。' },
        processing: { label: '审核中', className: 'processing', detail: '审核工作台正在查看您的反馈。' },
        viewed: { label: '已审核', className: 'success', detail: '本次反馈已处理，暂无新的公开公告。' },
        completed: { label: '已审核', className: 'success', detail: '反馈已处理，公告状态已更新。' },
        failed: { label: '审核暂时不可用', className: 'failed', detail: '审核工作台暂时无法完成预览，请稍后重试。' }
    };

    function showMessage(text, kind) {
        formMessage.textContent = text;
        formMessage.className = 'form-message ' + (kind || 'info');
        formMessage.hidden = false;
    }

    function clearMessage() {
        formMessage.hidden = true;
        formMessage.textContent = '';
    }

    function setBusy(busy) {
        submitButton.disabled = busy;
        submitButton.textContent = busy ? '提交中…' : '提交反馈';
    }

    function applyStatus(data) {
        emptyStatus.hidden = true;
        statusPanel.hidden = false;
        submissionId.textContent = data.id || '—';
        const meta = STATUS_META[data.status] || {
            label: data.status || '未知',
            className: 'pending',
            detail: '正在等待处理结果。'
        };
        statusBadge.textContent = meta.label;
        statusBadge.className = 'status-badge ' + meta.className;
        statusDetail.textContent = data.error || meta.detail;
    }

    function stopPolling() {
        if (pollTimer) {
            window.clearTimeout(pollTimer);
            pollTimer = null;
        }
    }

    function showNoticePlaceholder() {
        noticeMeta.textContent = '公告标题将在管理员处理反馈后更新';
        noticeBody.replaceChildren();
        const empty = document.createElement('p');
        empty.className = 'notice-empty';
        empty.textContent = '管理员尚未公开新的公告信息。';
        noticeBody.append(empty);
    }

    async function loadNotice() {
        try {
            const response = await fetch('/api/public/flag', { cache: 'no-store' });
            if (response.ok) {
                const data = await response.json();
                noticeMeta.textContent = '管理员已公开新的公告内容';
                noticeBody.replaceChildren();
                const wrap = document.createElement('div');
                wrap.className = 'notice-content';
                const label = document.createElement('span');
                label.className = 'notice-label';
                label.textContent = '公告已发布';
                const value = document.createElement('p');
                value.className = 'notice-value';
                value.textContent = data.flag || '';
                wrap.append(label, value);
                noticeBody.append(wrap);
                return true;
            }
            if (response.status === 404) {
                showNoticePlaceholder();
            }
        } catch (error) {
            noticeMeta.textContent = '暂时无法获取公告状态';
        }
        return false;
    }

    async function pollStatus(id) {
        stopPolling();
        try {
            const response = await fetch('/api/submissions/' + encodeURIComponent(id), { cache: 'no-store' });
            if (!response.ok) {
                throw new Error('STATE_LOOKUP_FAILED');
            }
            const data = await response.json();
            applyStatus(data);
            if (data.status === 'completed') {
                await loadNotice();
                return;
            }
            if (data.status === 'viewed' || data.status === 'failed') {
                return;
            }
        } catch (error) {
            statusDetail.textContent = '暂时无法获取处理进度，请稍后手动重试。';
            return;
        }
        pollAttempts += 1;
        if (pollAttempts < 45) {
            pollTimer = window.setTimeout(function () { pollStatus(id); }, 900);
        } else {
            statusDetail.textContent = '处理时间比预期更长，您可以稍后刷新查看结果。';
        }
    }

    async function submitFeedback(event) {
        event.preventDefault();
        clearMessage();
        const title = titleInput.value.trim();
        const content = contentInput.value;
        if (!title) {
            showMessage('请填写反馈主题。', 'error');
            titleInput.focus();
            return;
        }
        if (!content.trim()) {
            showMessage('请填写反馈正文。', 'error');
            contentInput.focus();
            return;
        }

        stopPolling();
        setBusy(true);
        try {
            const response = await fetch('/api/submissions', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ title: title, content: content })
            });
            let data = null;
            try {
                data = await response.json();
            } catch (error) {
                data = null;
            }
            if (!response.ok) {
                showMessage((data && data.error) || '提交失败，请稍后重试。', 'error');
                return;
            }
            showMessage('反馈已提交，审核工作台将自动处理。', 'info');
            applyStatus(data);
            pollAttempts = 0;
            pollStatus(data.id);
        } catch (error) {
            showMessage('网络连接异常，请稍后再试。', 'error');
        } finally {
            setBusy(false);
        }
    }

    form.addEventListener('submit', submitFeedback);
    resetButton.addEventListener('click', function () {
        form.reset();
        clearMessage();
        stopPolling();
    });
    refreshNotice.addEventListener('click', function () {
        refreshNotice.disabled = true;
        loadNotice().finally(function () {
            window.setTimeout(function () { refreshNotice.disabled = false; }, 400);
        });
    });

    // The initial page never exposes a private announcement.
    loadNotice();
}());
