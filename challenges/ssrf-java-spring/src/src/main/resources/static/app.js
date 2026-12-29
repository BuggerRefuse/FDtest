(function () {
    'use strict';

    var form = document.getElementById('preview-form');
    var input = document.getElementById('url-input');
    var button = document.getElementById('preview-button');
    var exampleButton = document.getElementById('example-button');
    var alertBox = document.getElementById('alert');
    var resultPanel = document.getElementById('result-panel');
    var titleEl = document.getElementById('result-title');
    var statusEl = document.getElementById('result-status');
    var contentEl = document.getElementById('result-content');
    var typeEl = document.getElementById('result-type');
    var sizeEl = document.getElementById('result-size');
    var timeEl = document.getElementById('result-time');

    var EXAMPLE_URL = 'http://127.0.0.1:8080/demo/article.html';
    var loading = false;

    function hideAlert() {
        alertBox.hidden = true;
        alertBox.textContent = '';
    }

    function showAlert(message) {
        alertBox.textContent = message;
        alertBox.hidden = false;
    }

    function formatBytes(bytes) {
        if (!Number.isFinite(bytes) || bytes <= 0) {
            return '';
        }
        if (bytes < 1024) {
            return bytes + ' B';
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024).toFixed(1) + ' KB';
        }
        return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
    }

    function setLoading(value) {
        loading = value;
        button.disabled = value;
        button.textContent = value ? '正在获取…' : '生成预览';
    }

    function renderResult(data) {
        titleEl.textContent = data.title || '未命名链接';
        statusEl.textContent = data.status || '已获取';
        statusEl.className = 'status-pill' + (data.success ? '' : ' failed');
        contentEl.textContent = data.content && data.content.trim()
            ? data.content
            : '该链接没有返回可显示的文本内容。';
        typeEl.textContent = data.contentType ? '类型 ' + data.contentType : '';
        sizeEl.textContent = data.bytes ? '大小 ' + formatBytes(data.bytes) : '';
        timeEl.textContent = Number.isFinite(data.elapsedMs) ? '耗时 ' + data.elapsedMs + ' ms' : '';
        resultPanel.hidden = false;
    }

    async function runPreview() {
        if (loading) {
            return;
        }
        hideAlert();
        var url = input.value.trim();
        if (!url) {
            showAlert('请输入要预览的链接');
            return;
        }
        setLoading(true);
        try {
            var response = await fetch('/api/preview?url=' + encodeURIComponent(url), {
                headers: { 'Accept': 'application/json' }
            });
            var data = null;
            try {
                data = await response.json();
            } catch (error) {
                data = null;
            }
            if (!data) {
                throw new Error('预览失败，请稍后重试');
            }
            renderResult(data);
            if (!data.success) {
                showAlert(data.error || '无法获取该链接的内容，请检查链接是否正确');
            }
        } catch (error) {
            resultPanel.hidden = true;
            showAlert(error && error.message ? error.message : '预览失败，请稍后重试');
        } finally {
            setLoading(false);
        }
    }

    form.addEventListener('submit', function (event) {
        event.preventDefault();
        runPreview();
    });

    exampleButton.addEventListener('click', function () {
        input.value = EXAMPLE_URL;
        input.focus();
        hideAlert();
    });
})();
