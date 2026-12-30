'use strict';

/**
 * CNS-A 靶场场景 #9：路径遍历 / LFI（Node.js · Express · EJS · Nginx）
 * DocHub 文档中心 —— 教学专用，故意保留任意文件读取漏洞。
 *
 * 架构：Nginx（0.0.0.0:3000）→ Express（127.0.0.1:3001）。
 * 公开资料目录：/app/docs；flag 文件：/app/flag（入口脚本从 FLAG 写入，0600）。
 */

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const express = require('express');
const { DOCUMENTS } = require('./documents');

const app = express();
const PORT = Number.parseInt(process.env.PORT || '3001', 10) || 3001;
const LISTEN_HOST = '127.0.0.1';

const APP_ROOT = __dirname;
const DOCS_DIR = path.join(APP_ROOT, 'docs');
const PUBLIC_DIR = path.join(APP_ROOT, 'public');

// Flag 由容器入口通过环境变量注入；真实值同时位于 /app/flag（0600）。
// 这里只读取环境变量做通关校验，绝不把值写入页面、日志或响应头。
const FLAG = (process.env.FLAG || '').trim();

const DOWNLOAD_TYPES = {
  '.txt': 'text/plain; charset=utf-8',
  '.md': 'text/markdown; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.html': 'text/html; charset=utf-8',
  '.pdf': 'application/pdf',
};

function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function buildDocumentView(doc) {
  let sizeLabel = '—';
  try {
    sizeLabel = formatBytes(fs.statSync(path.join(DOCS_DIR, doc.filename)).size);
  } catch (err) {
    // 资料文件缺失时页面仍可渲染，只显示占位大小。
  }
  return {
    ...doc,
    sizeLabel,
    downloadUrl: `/download?file=${encodeURIComponent(doc.filename)}`,
  };
}

const DOCUMENT_VIEWS = DOCUMENTS.map(buildDocumentView);
const LATEST_UPDATED = DOCUMENT_VIEWS.reduce(
  (latest, doc) => (doc.updatedAt > latest ? doc.updatedAt : latest),
  '',
);

// 关闭框架指纹；Nginx 额外添加 CSP、nosniff、X-Frame-Options、Referrer-Policy。
app.disable('x-powered-by');
app.set('view engine', 'ejs');
app.set('views', path.join(APP_ROOT, 'views'));

app.use(express.json({ limit: '16kb', strict: true }));

// 仅 CSS / favicon 等静态资源；公开资料目录 /app/docs 与 flag 均不在这里。
app.use(
  '/static',
  express.static(PUBLIC_DIR, {
    index: false,
    dotfiles: 'ignore',
    fallthrough: true,
    maxAge: '1h',
  }),
);

// ---------------------------------------------------------------------------
// 健康检查与页面
// ---------------------------------------------------------------------------

app.get('/healthz', (req, res) => {
  // 只暴露服务存活状态，不含 flag、绝对路径或文档清单。
  res.json({ status: 'UP', app: 'UP', service: 'dochub' });
});

app.get('/', (req, res) => {
  res.render('index', {
    documents: DOCUMENT_VIEWS,
    total: DOCUMENT_VIEWS.length,
    latestUpdated: LATEST_UPDATED,
  });
});

// ---------------------------------------------------------------------------
// 文档下载（故意存在路径遍历 / 本地文件读取漏洞）
// ---------------------------------------------------------------------------

function renderDocumentNotFound(res) {
  if (res.headersSent) {
    res.destroy();
    return;
  }
  for (const header of ['Content-Length', 'Content-Disposition', 'Content-Type', 'Cache-Control']) {
    res.removeHeader(header);
  }
  res.status(404).render('error', {
    code: 404,
    title: '未找到该文档',
    message: '这份资料不存在或已被移除，请返回资料列表查看可用资源。',
  });
}

function streamDocument(res, filePath) {
  // 文件不存在、是目录、路径非法或不可读时统一返回 404 页面，不让异常冒泡崩溃。
  try {
    fs.stat(filePath, (statErr, stats) => {
      try {
        if (statErr || !stats.isFile()) {
          renderDocumentNotFound(res);
          return;
        }

        const extension = path.extname(filePath).toLowerCase();
        const contentType = DOWNLOAD_TYPES[extension] || 'application/octet-stream';
        const downloadName = path.basename(filePath) || 'download';

        // 先让 Express 生成兼容中文/特殊字符的 Content-Disposition；再覆盖 Content-Type。
        try {
          res.attachment(downloadName);
        } catch (err) {
          res.setHeader('Content-Disposition', 'attachment');
        }
        res.setHeader('Content-Type', contentType);
        res.setHeader('Content-Length', stats.size);
        res.setHeader('Cache-Control', 'private, no-store');

        const stream = fs.createReadStream(filePath);
        stream.on('error', () => {
          // 读取阶段失败（如权限不足）：未发送响应头时回退 404 页面，否则中断连接。
          renderDocumentNotFound(res);
        });
        res.on('close', () => stream.destroy());
        stream.pipe(res);
      } catch (err) {
        renderDocumentNotFound(res);
      }
    });
  } catch (err) {
    // 例如含 NUL 字节的路径会让 fs.stat 同步抛错；按不存在处理。
    renderDocumentNotFound(res);
  }
}

app.get('/download', (req, res) => {
  const requested = req.query.file;
  if (typeof requested !== 'string' || requested.trim() === '') {
    return res.status(400).render('error', {
      code: 400,
      title: '下载参数有误',
      message: '缺少要下载的文件名，请返回资料列表重新选择。',
    });
  }

  // ==========================================================================
  // 故意保留的漏洞：仅把用户输入拼接到公开目录后直接读取，
  // 没有校验解析结果是否仍位于 DOCS_DIR 内，也没有白名单 / 过滤 ".."。
  // 例：file=../flag → path.resolve('/app/docs', '../flag') = '/app/flag'
  // 另外 path.resolve 会把绝对路径参数当作根路径，file=/app/flag 同样可读。
  // 修复方式见 README「修复对照」；本交付不改变此漏洞行为。
  // ==========================================================================
  const filePath = path.resolve(DOCS_DIR, requested);
  return streamDocument(res, filePath);
});

// ---------------------------------------------------------------------------
// 通关校验：恒定时间比较（与入口/Compose 注入的 FLAG 比较）
// ---------------------------------------------------------------------------

function verifyFlag(candidate) {
  if (typeof candidate !== 'string') return false;
  const submitted = candidate.trim();
  if (submitted.length === 0 || FLAG.length === 0) return false;

  // 先各自做 SHA-256，摘要长度固定为 32 字节；再用 timingSafeEqual 比较，
  // 避免长度不等时提前返回带来的长度泄露，也不需要填充。
  const submittedDigest = crypto.createHash('sha256').update(submitted, 'utf8').digest();
  const expectedDigest = crypto.createHash('sha256').update(FLAG, 'utf8').digest();
  return crypto.timingSafeEqual(submittedDigest, expectedDigest);
}

app.post('/verify', (req, res) => {
  const raw = req.body && typeof req.body === 'object' ? req.body.flag : undefined;
  // 缺失、空串、非字符串、错误值统一返回 200 {"passed":false}；不回显任何期望值。
  res.status(200).json({ passed: verifyFlag(raw) });
});

// ---------------------------------------------------------------------------
// 404 与统一错误处理
// ---------------------------------------------------------------------------

app.use((req, res) => {
  res.status(404).render('error', {
    code: 404,
    title: '页面不存在',
    message: '您访问的页面不存在或已被移动，请返回文档中心。',
  });
});

// eslint-disable-next-line no-unused-vars
app.use((err, req, res, next) => {
  if (res.headersSent) {
    return next(err);
  }

  const isParseError = Boolean(
    err
    && (err.type === 'entity.parse.failed'
      || (err instanceof SyntaxError && err.status === 400 && 'body' in err)),
  );
  const isTooLarge = Boolean(err && err.type === 'entity.too.large');
  const isVerifyRequest = req.path === '/verify' || req.path === '/verify/';

  // 平台/测试的 /verify 约定：任何无法解析的请求体都视为未通过，返回 200 JSON。
  if ((isParseError || isTooLarge) && isVerifyRequest) {
    return res.status(200).json({ passed: false });
  }
  if (isParseError || isTooLarge) {
    const code = isTooLarge ? 413 : 400;
    return res.status(code).render('error', {
      code,
      title: '请求格式有误',
      message: '提交的数据无法解析，请检查后重试。',
    });
  }

  // 只记录异常类型，不记录请求体、flag 或文件内容。
  console.error(`[dochub] request failed: ${(err && (err.name || err.code)) || 'Error'}`);
  return res.status(500).render('error', {
    code: 500,
    title: '页面暂时不可用',
    message: '服务遇到了一点问题，请稍后重试。',
  });
});

// ---------------------------------------------------------------------------
// 启动与优雅退出
// ---------------------------------------------------------------------------

if (require.main === module) {
  const server = app.listen(PORT, LISTEN_HOST, () => {
    console.log(`[dochub] Express listening on http://${LISTEN_HOST}:${PORT} (documents: ${DOCS_DIR})`);
  });

  const shutdown = (signal) => {
    console.log(`[dochub] received ${signal}, shutting down...`);
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 3000).unref();
  };

  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('SIGINT', () => shutdown('SIGINT'));
}

module.exports = { app, verifyFlag };
