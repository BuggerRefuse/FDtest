'use strict';

/**
 * 衡云报表 · 自动化报表脚本工作台
 *
 * 教学靶场场景 11（软件供应链失效：旧版 vm2 沙箱逃逸）。
 * 服务本身是正常可用的报表脚本工作台；真正被刻意保留的缺陷在
 * src/lib/sandbox.js 与 package.json 锁定的旧版 vm2@3.9.19。
 */

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const express = require('express');

const {
  runReportScript,
  MAX_SCRIPT_LENGTH,
  SCRIPT_TIMEOUT_MS
} = require('./lib/sandbox');

const APP_DIR = __dirname;
const PORT = Number.parseInt(process.env.PORT || '3000', 10);
const HOST = process.env.HOST || '0.0.0.0';
const SERVICE_NAME = 'report-script-studio';
const BODY_LIMIT = '64kb';

function normalizeFlag(value) {
  return typeof value === 'string' ? value.trim() : '';
}

/**
 * 读取当前实例的期望 Flag：优先环境变量 FLAG（调度器注入），
 * 本地直接运行时可回退到开发默认 flag.txt 或 /app/flag。
 * 读取后把 FLAG 从 process.env 中移除，避免被子进程继续继承；
 * /verify 使用进程内存中的常量完成比较。
 */
function loadExpectedFlag() {
  const fromEnv = normalizeFlag(process.env.FLAG);
  if (fromEnv) {
    delete process.env.FLAG;
    return fromEnv;
  }

  const candidates = [
    path.join(APP_DIR, 'flag.txt'),
    path.join(APP_DIR, '..', 'flag.txt'),
    '/app/flag'
  ];
  for (const candidate of candidates) {
    try {
      const value = normalizeFlag(fs.readFileSync(candidate, 'utf8'));
      if (value) return value;
    } catch (error) {
      // 继续尝试下一个来源
    }
  }
  return '';
}

const EXPECTED_FLAG = loadExpectedFlag();

/** 恒定时间比较：先做定长 SHA-256 摘要，再使用 timingSafeEqual。 */
function constantTimeEquals(submitted, expected) {
  if (typeof submitted !== 'string' || typeof expected !== 'string') return false;
  if (submitted === '' || expected === '') return false;
  const a = crypto.createHash('sha256').update(submitted, 'utf8').digest();
  const b = crypto.createHash('sha256').update(expected, 'utf8').digest();
  return crypto.timingSafeEqual(a, b);
}

const app = express();
app.disable('x-powered-by');

// 基础安全响应头（纵深防御；不能阻止本场景刻意保留的 vm2 逃逸）。
app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader(
    'Content-Security-Policy',
    "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
      "font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'self'; " +
      "frame-ancestors 'none'"
  );
  next();
});

app.use(express.json({ limit: BODY_LIMIT, strict: true }));

// ---------------------------------------------------------------------------
// 静态资源与首页
// ---------------------------------------------------------------------------

app.use(
  '/static',
  express.static(path.join(APP_DIR, 'public'), {
    index: false,
    redirect: false,
    dotfiles: 'deny',
    fallthrough: true,
    etag: true,
    lastModified: true,
    maxAge: 0
  })
);

app.get('/', (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  res.sendFile(path.join(APP_DIR, 'views', 'index.html'));
});

// ---------------------------------------------------------------------------
// 健康检查
// ---------------------------------------------------------------------------

app.get('/healthz', (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  res.status(200).json({
    status: 'UP',
    app: 'UP',
    service: SERVICE_NAME
  });
});

// ---------------------------------------------------------------------------
// 报表脚本运行接口（故意存在 vm2 沙箱逃逸）
// ---------------------------------------------------------------------------

app.post('/api/run', async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');

  const body =
    req.body && typeof req.body === 'object' && !Array.isArray(req.body) ? req.body : {};
  const script = body.script;

  const failure = (status, error, timedOut) =>
    res.status(status).json({
      ok: false,
      output: [],
      result: null,
      error,
      durationMs: 0,
      timedOut: Boolean(timedOut)
    });

  if (typeof script !== 'string' || script.trim() === '') {
    return failure(400, '请输入要运行的脚本。');
  }
  if (script.length > MAX_SCRIPT_LENGTH) {
    return failure(400, '脚本过长，最多支持 ' + MAX_SCRIPT_LENGTH + ' 个字符。');
  }

  try {
    const outcome = await runReportScript(script);
    return res.status(200).json(outcome);
  } catch (error) {
    // 不记录脚本内容与可能含敏感信息的异常消息；仅记录错误码。
    console.error(
      '[report-studio] script runner failed:',
      error && typeof error.code === 'string' ? error.code : 'internal-error'
    );
    return failure(500, '脚本执行服务暂时不可用，请稍后重试。');
  }
});

// ---------------------------------------------------------------------------
// 通关校验
// ---------------------------------------------------------------------------

app.post('/verify', (req, res) => {
  res.setHeader('Cache-Control', 'no-store');

  const body = req.body;
  let passed = false;

  if (body && typeof body === 'object' && typeof body.flag === 'string') {
    passed = constantTimeEquals(body.flag.trim(), EXPECTED_FLAG);
  }

  res.status(200).json({ passed });
});

// ---------------------------------------------------------------------------
// 404 与统一错误处理
// ---------------------------------------------------------------------------

app.use((req, res) => {
  if (req.path.startsWith('/api/') || req.path === '/verify') {
    return res.status(404).json({ ok: false, error: '接口不存在。' });
  }
  return res.status(404).type('text/plain; charset=utf-8').send('404 Not Found');
});

// eslint-disable-next-line no-unused-vars
app.use((err, req, res, next) => {
  const isParseError =
    err &&
    (err.type === 'entity.parse.failed' ||
      (err instanceof SyntaxError && typeof err.status === 'number' && err.status === 400));

  if (req.path === '/verify') {
    // 畸形 JSON、超大请求体等一律视为校验失败，不泄露内部细节。
    return res.status(200).json({ passed: false });
  }

  if (isParseError) {
    return res.status(400).json({ ok: false, error: '请求体不是有效的 JSON。' });
  }

  if (err && err.type === 'entity.too.large') {
    return res.status(413).json({ ok: false, error: '请求内容过大。' });
  }

  console.error(
    '[report-studio] request failed:',
    err && typeof err.type === 'string' ? err.type : err && typeof err.code === 'string' ? err.code : 'internal-error'
  );
  return res.status(500).json({ ok: false, error: '服务内部错误，请稍后重试。' });
});

// ---------------------------------------------------------------------------
// 启动与优雅退出
// ---------------------------------------------------------------------------

if (!Number.isInteger(PORT) || PORT <= 0 || PORT > 65535) {
  console.error('[report-studio] invalid PORT, expected 1-65535');
  process.exit(1);
}

const server = app.listen(PORT, HOST, () => {
  // 仅记录非敏感运行信息，绝不打印 FLAG。
  console.log(
    '[report-studio] listening on http://' + HOST + ':' + PORT +
      ' (service=' + SERVICE_NAME + ', flag=' + (EXPECTED_FLAG ? 'loaded' : 'missing') +
      ', scriptTimeoutMs=' + SCRIPT_TIMEOUT_MS + ')'
  );
});

server.on('error', (error) => {
  console.error('[report-studio] listen failed:', error && error.code ? error.code : 'unknown');
  process.exit(1);
});

function shutdown(signal) {
  console.log('[report-studio] received ' + signal + ', shutting down');
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 5000).unref();
}

process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
