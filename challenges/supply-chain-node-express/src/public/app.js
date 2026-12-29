/* 衡云报表 · 报表脚本工作台前端逻辑 */
(function () {
  'use strict';

  var runBtn = document.getElementById('runBtn');
  var scriptInput = document.getElementById('script');
  var chipButtons = Array.prototype.slice.call(document.querySelectorAll('[data-template]'));
  var statusBadge = document.getElementById('statusBadge');
  var metaDuration = document.getElementById('metaDuration');
  var metaCount = document.getElementById('metaCount');
  var metaTime = document.getElementById('metaTime');
  var outputEl = document.getElementById('output');
  var resultEl = document.getElementById('result');
  var errorBlock = document.getElementById('errorBlock');
  var errorEl = document.getElementById('error');
  var runLabel = runBtn.querySelector('.run-btn__label');

  // 默认模板来自页面初始内容，保证没有脚本时编辑器也有完整示例。
  var TEMPLATES = {
    sales: scriptInput.value,
    channel: `// 渠道汇总：按销售额从高到低排序
const channels = [
  { name: '线上商城', revenue: 16000, orders: 86 },
  { name: '线下门店', revenue: 9600, orders: 41 },
  { name: '分销渠道', revenue: 5400, orders: 23 }
];

const ranked = channels.slice().sort((a, b) => b.revenue - a.revenue);
ranked.forEach((item, index) => {
  const revenue = item.revenue.toLocaleString('zh-CN');
  const head = (index + 1) + '. ' + item.name + '  ￥' + revenue;
  console.log(head + ' / ' + item.orders + ' 单');
});

ranked;`,
    format: `// 格式化输出：生成经营日报摘要
const rows = [
  { label: '成交额', value: 31000, unit: '元' },
  { label: '订单量', value: 150, unit: '单' },
  { label: '客单价', value: 206.67, unit: '元' }
];

console.log('— 经营日报 —');
rows.forEach((row) => {
  console.log(row.label + '：' + row.value + ' ' + row.unit);
});
console.log('生成日期：' + new Date().toISOString().slice(0, 10));

rows;`,
    calc: `// 表达式计算：季度毛利率
const revenue = 128000;
const cost = 74200;
const grossProfit = revenue - cost;
const grossMargin = (grossProfit / revenue * 100).toFixed(2);

console.log('毛利：￥' + grossProfit.toLocaleString('zh-CN'));
console.log('毛利率：' + grossMargin + '%');

Number(grossMargin);`
  };

  var isRunning = false;

  function setStatus(kind, text) {
    statusBadge.className = 'status is-' + kind;
    statusBadge.textContent = text;
  }

  function setPlaceholder(el, text) {
    el.textContent = text;
    el.classList.add('is-placeholder');
  }

  function setContent(el, text) {
    el.textContent = text;
    el.classList.remove('is-placeholder');
  }

  function pad2(value) {
    return value < 10 ? '0' + value : String(value);
  }

  function nowTime() {
    var now = new Date();
    return pad2(now.getHours()) + ':' + pad2(now.getMinutes()) + ':' + pad2(now.getSeconds());
  }

  function clearError() {
    errorBlock.hidden = true;
    errorEl.textContent = '';
  }

  function showFailure(message) {
    setStatus('error', '执行失败');
    setPlaceholder(outputEl, '（无标准输出）');
    setPlaceholder(resultEl, '—');
    errorEl.textContent = message;
    errorBlock.hidden = false;
    metaDuration.textContent = '—';
    metaCount.textContent = '0 行';
    metaTime.textContent = nowTime();
  }

  function enterRunning() {
    isRunning = true;
    runBtn.disabled = true;
    runBtn.classList.add('is-loading');
    runLabel.textContent = '运行中…';
    setStatus('running', '运行中');
    clearError();
    setPlaceholder(outputEl, '正在执行脚本…');
    setPlaceholder(resultEl, '—');
    metaDuration.textContent = '—';
    metaCount.textContent = '—';
    metaTime.textContent = '—';
  }

  function leaveRunning() {
    isRunning = false;
    runBtn.disabled = false;
    runBtn.classList.remove('is-loading');
    runLabel.textContent = '运行脚本';
  }

  function renderOutcome(data) {
    var lines = Array.isArray(data.output)
      ? data.output.filter(function (line) {
          return typeof line === 'string';
        })
      : [];

    if (lines.length > 0) {
      setContent(outputEl, lines.join('\n'));
    } else {
      setPlaceholder(outputEl, '（无标准输出）');
    }

    if (data.result === null || typeof data.result === 'undefined') {
      setPlaceholder(resultEl, '（无返回值）');
    } else {
      setContent(resultEl, String(data.result));
    }

    if (typeof data.error === 'string' && data.error.length > 0) {
      errorEl.textContent = data.error;
      errorBlock.hidden = false;
    } else {
      clearError();
    }

    metaDuration.textContent = typeof data.durationMs === 'number' ? data.durationMs + ' ms' : '—';
    metaCount.textContent = lines.length + ' 行';
    metaTime.textContent = nowTime();

    if (data.ok) {
      setStatus('ok', '执行成功');
    } else {
      setStatus('error', '执行失败');
    }
  }

  async function runScript() {
    if (isRunning) return;

    var script = scriptInput.value;
    if (!script || script.trim() === '') {
      setStatus('error', '无法运行');
      setPlaceholder(outputEl, '（无标准输出）');
      setPlaceholder(resultEl, '—');
      errorEl.textContent = '请输入要运行的脚本。';
      errorBlock.hidden = false;
      metaDuration.textContent = '—';
      metaCount.textContent = '—';
      metaTime.textContent = nowTime();
      scriptInput.focus();
      return;
    }

    enterRunning();

    try {
      var response;
      try {
        response = await fetch('/api/run', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json'
          },
          body: JSON.stringify({ script: script })
        });
      } catch (networkError) {
        showFailure('网络请求失败，请确认报表服务是否正在运行。');
        return;
      }

      var data = null;
      try {
        data = await response.json();
      } catch (parseError) {
        data = null;
      }

      if (!response.ok || !data || typeof data !== 'object') {
        var message =
          data && typeof data.error === 'string' && data.error
            ? data.error
            : '报表服务暂时不可用，请稍后重试。';
        showFailure(message);
        return;
      }

      renderOutcome(data);
    } finally {
      leaveRunning();
    }
  }

  chipButtons.forEach(function (button) {
    button.addEventListener('click', function () {
      var key = button.getAttribute('data-template');
      if (!Object.prototype.hasOwnProperty.call(TEMPLATES, key)) return;

      scriptInput.value = TEMPLATES[key];
      chipButtons.forEach(function (other) {
        var active = other === button;
        other.classList.toggle('is-active', active);
        other.setAttribute('aria-pressed', active ? 'true' : 'false');
      });
      scriptInput.focus();
    });
  });

  scriptInput.addEventListener('keydown', function (event) {
    if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
      event.preventDefault();
      runScript();
      return;
    }

    if (
      event.key === 'Tab' &&
      !event.shiftKey &&
      !event.ctrlKey &&
      !event.metaKey &&
      !event.altKey
    ) {
      event.preventDefault();
      scriptInput.setRangeText('  ', scriptInput.selectionStart, scriptInput.selectionEnd, 'end');
    }
  });

  runBtn.addEventListener('click', runScript);
})();
