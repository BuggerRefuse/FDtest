'use strict';

// 容器内健康检查：请求本机 /healthz，只有 200 且 status === "UP" 才退出 0。
// 不依赖 curl / wget，避免为健康检查额外安装工具。

const http = require('http');

const port = Number.parseInt(process.env.PORT || '3000', 10);
const timeoutMs = 2500;

const request = http.get(
  {
    host: '127.0.0.1',
    port,
    path: '/healthz',
    timeout: timeoutMs,
    headers: { Accept: 'application/json', Connection: 'close' }
  },
  (response) => {
    let body = '';
    response.setEncoding('utf8');
    response.on('data', (chunk) => {
      body += chunk;
      if (body.length > 8192) {
        request.destroy();
      }
    });
    response.on('end', () => {
      try {
        const payload = JSON.parse(body);
        if (response.statusCode === 200 && payload && payload.status === 'UP') {
          process.exit(0);
        }
      } catch (error) {
        // fallthrough
      }
      process.exit(1);
    });
  }
);

request.on('timeout', () => {
  request.destroy();
  process.exit(1);
});

request.on('error', () => {
  process.exit(1);
});
