'use strict';

/**
 * 报表脚本执行器（教学靶场场景 11）。
 *
 * 注意：本文件故意使用已停止维护且受 CVE-2023-37466 影响的旧版 vm2@3.9.19，
 * 把 VM 当作安全边界来运行用户脚本。该依赖在 package.json / package-lock.json
 * 中精确锁定，目的是让“旧版依赖导致沙箱逃逸”的供应链风险可复现。
 * 这是教学靶场的刻意设计，绝不能用于生产环境。
 */

const { VM } = require('vm2');

const SCRIPT_TIMEOUT_MS = 3000;
const MAX_SCRIPT_LENGTH = 20000;
const MAX_OUTPUT_LINES = 200;
const MAX_OUTPUT_CHARS = 16000;
const MAX_RESULT_CHARS = 8000;
const MAX_ERROR_CHARS = 2000;

// 沙箱内没有 console；预置一层轻量 console，把输出通过宿主桥接函数送回。
// 格式化在沙箱内完成，宿主只接收字符串，避免把 util.inspect 等宿主能力暴露给脚本。
const CONSOLE_PRELUDE = `
(function () {
  function describe(value) {
    if (typeof value === 'string') return value;
    if (value === null) return 'null';
    if (typeof value === 'undefined') return 'undefined';
    if (typeof value === 'bigint') return value.toString() + 'n';
    if (typeof value === 'number' || typeof value === 'boolean') return String(value);
    if (typeof value === 'symbol') return String(value);
    if (typeof value === 'function') return '[Function ' + (value.name || 'anonymous') + ']';
    if (typeof value === 'object') {
      try {
        const json = JSON.stringify(value);
        if (typeof json === 'string') return json;
      } catch (error) {
        // 循环引用等情况退回 String()
      }
      try {
        return String(value);
      } catch (error) {
        return '[Object]';
      }
    }
    return String(value);
  }
  function emit(level) {
    return function () {
      const args = Array.prototype.slice.call(arguments);
      let line;
      try {
        line = args.map(describe).join(' ');
      } catch (error) {
        line = '[无法格式化输出]';
      }
      try {
        __report(level, line);
      } catch (error) {
        // 输出桥接失败时静默忽略，不影响脚本主流程
      }
    };
  }
  globalThis.console = {
    log: emit('log'),
    info: emit('log'),
    debug: emit('debug'),
    warn: emit('warn'),
    error: emit('error')
  };
})();
`;

function truncate(text, max) {
  if (typeof text !== 'string') return '';
  if (text.length <= max) return text;
  return text.slice(0, max) + '\n…（内容过长，已截断）';
}

function describeError(err) {
  try {
    if (err && typeof err.message === 'string' && err.message) {
      const name = typeof err.name === 'string' && err.name ? err.name : 'Error';
      return truncate(name + ': ' + err.message, MAX_ERROR_CHARS);
    }
    return '脚本执行失败。';
  } catch (error) {
    return '脚本执行失败。';
  }
}

function describeResult(value) {
  if (value === undefined) return null;
  if (value === null) return 'null';
  const type = typeof value;
  if (type === 'string') return truncate(value, MAX_RESULT_CHARS);
  if (type === 'number' || type === 'boolean' || type === 'bigint') return String(value);
  if (type === 'symbol') return String(value);
  if (type === 'function') return '[Function]';
  try {
    const json = JSON.stringify(value);
    if (typeof json === 'string') return truncate(json, MAX_RESULT_CHARS);
  } catch (error) {
    // 返回的对象无法 JSON 化时继续尝试 String()
  }
  try {
    return truncate(String(value), MAX_RESULT_CHARS);
  } catch (error) {
    return '[无法序列化的对象]';
  }
}

/**
 * 在 vm2 的默认 VM 中运行一段报表脚本。
 *
 * 故意不做任何沙箱加固：不限制 eval / wasm / async，也不裁剪内置能力，
 * 使公开的 CVE-2023-37466 利用链可以按原样触发。返回结构统一为：
 *   { ok, output: string[], result: string|null, error: string|null, durationMs, timedOut }
 *
 * @param {string} script 用户提交的 JavaScript 脚本
 */
async function runReportScript(script) {
  const startedAt = process.hrtime.bigint();
  const output = [];
  let outputChars = 0;
  let outputTruncated = false;

  const record = (level, message) => {
    let text;
    try {
      text = typeof message === 'string' ? message : String(message);
    } catch (error) {
      text = '[输出无法转换]';
    }
    if (output.length >= MAX_OUTPUT_LINES || outputChars >= MAX_OUTPUT_CHARS) {
      outputTruncated = true;
      return;
    }
    const remaining = MAX_OUTPUT_CHARS - outputChars;
    if (text.length > remaining) {
      text = text.slice(0, Math.max(0, remaining)) + '…';
      outputTruncated = true;
    }
    output.push(text);
    outputChars += text.length + 1;
  };

  let result = null;
  let error = null;
  let timedOut = false;

  const sandbox = {
    __report: (level, message) => {
      const safeLevel = typeof level === 'string' ? level : 'log';
      record(safeLevel, typeof message === 'string' ? message : '');
    }
  };

  // 每个请求创建一个全新的 VM，避免脚本间状态互相影响。
  const vm = new VM({
    timeout: SCRIPT_TIMEOUT_MS,
    sandbox
  });

  try {
    const value = vm.run(CONSOLE_PRELUDE + '\n' + script + '\n', 'report-script.js');
    result = describeResult(value);
  } catch (err) {
    error = describeError(err);
    if (/timed out|timeout/i.test(error || '')) timedOut = true;
  }

  // 给 async/await、Promise 等异步回调一点收尾时间，让它们的 console 输出也能被收集。
  await new Promise((resolve) => setTimeout(resolve, 120));

  if (outputTruncated) {
    output.push('…（输出过多，已截断）');
  }

  const elapsedNs = process.hrtime.bigint() - startedAt;
  const durationMs = Number(elapsedNs / 1000000n);

  return {
    ok: error === null,
    output,
    result,
    error,
    durationMs: Math.max(0, Math.round(durationMs)),
    timedOut
  };
}

module.exports = {
  runReportScript,
  SCRIPT_TIMEOUT_MS,
  MAX_SCRIPT_LENGTH
};
