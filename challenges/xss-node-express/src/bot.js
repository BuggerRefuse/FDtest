'use strict';

/*
 * 管理员审核机器人：使用真实无头 Chromium 登录并访问留言板。
 *
 * 行为与真实管理员一致：
 *   1. 以 admin 身份登录，拿到 HttpOnly 的会话 Cookie 与可被 JS 读取的 admin_flag Cookie
 *   2. 打开留言板首页（存储型 XSS 在此触发）
 *   3. 停留约 2 秒等待页面上的脚本 / fetch 回传完成，然后关闭浏览器
 *
 * 每个新留言都会排队触发一次访问；同一时间只运行一个 Chromium 实例以控制内存。
 */

const puppeteer = require('puppeteer-core');

const CHROMIUM_ARGS = [
  '--no-sandbox',
  '--disable-setuid-sandbox',
  '--disable-gpu',
  '--disable-dev-shm-usage',
  '--disable-extensions',
  '--disable-background-networking',
  '--disable-component-update',
  '--disable-default-apps',
  '--disable-sync',
  '--disable-domain-reliability',
  '--disable-client-side-phishing-detection',
  '--disable-software-rasterizer',
  '--metrics-recording-only',
  '--mute-audio',
  '--no-first-run',
  '--no-default-browser-check',
  '--hide-scrollbars',
  '--renderer-process-limit=1',
  '--js-flags=--max-old-space-size=32',
  '--window-size=1280,800',
];

function parseSetCookie(header) {
  if (!header) return null;
  const first = header.split(';')[0];
  const idx = first.indexOf('=');
  if (idx <= 0) return null;
  return {
    name: first.slice(0, idx).trim(),
    value: first.slice(idx + 1).trim(),
  };
}

class AdminBot {
  constructor(options) {
    this.enabled = options.enabled !== false;
    this.baseUrl = String(options.baseUrl || 'http://127.0.0.1:3000').replace(/\/$/, '');
    this.username = options.username || 'admin';
    this.password = options.password || '';
    this.chromiumPath = options.chromiumPath || '/usr/bin/chromium';
    this.log = typeof options.log === 'function' ? options.log : () => {};

    this.queue = [];
    this.running = false;
    this.closed = false;
    this.currentBrowser = null;
    this.status = {
      enabled: this.enabled,
      state: this.enabled ? 'idle' : 'disabled',
      pending: 0,
      runs: 0,
      lastCommentId: null,
      lastVisitAt: null,
      lastError: null,
    };
  }

  getStatus() {
    return { ...this.status, pending: this.queue.length };
  }

  schedule(commentId) {
    if (!this.enabled || this.closed) return;
    this.queue.push(commentId);
    this.status.pending = this.queue.length;
    if (!this.running) {
      setImmediate(() => this.drain());
    }
  }

  async drain() {
    if (this.running || this.closed) return;
    this.running = true;
    while (this.queue.length > 0 && !this.closed) {
      const commentId = this.queue.shift();
      this.status.pending = this.queue.length;
      await this.visit(commentId);
    }
    this.running = false;
  }

  async loginViaHttp() {
    const body = new URLSearchParams({ username: this.username, password: this.password }).toString();
    const resp = await fetch(`${this.baseUrl}/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body,
      redirect: 'manual',
    });
    if (resp.status !== 302 && resp.status !== 303 && resp.status !== 200) {
      throw new Error(`admin login failed with HTTP ${resp.status}`);
    }
    const rawCookies = typeof resp.headers.getSetCookie === 'function'
      ? resp.headers.getSetCookie()
      : [resp.headers.get('set-cookie')].filter(Boolean);
    const cookies = rawCookies.map(parseSetCookie).filter(Boolean);
    if (!cookies.some((cookie) => cookie.name === 'sid')) {
      throw new Error('admin login did not return session cookie');
    }
    return cookies;
  }

  async visit(commentId) {
    this.status.state = 'visiting';
    this.status.lastCommentId = commentId;
    this.status.lastError = null;
    let browser = null;
    try {
      const cookies = await this.loginViaHttp();

      browser = await puppeteer.launch({
        executablePath: this.chromiumPath,
        headless: true,
        args: CHROMIUM_ARGS,
        defaultViewport: { width: 1280, height: 800 },
        timeout: 30000,
        protocolTimeout: 30000,
      });
      this.currentBrowser = browser;
      const page = await browser.newPage();
      await page.setCookie(
        ...cookies.map((cookie) => ({
          name: cookie.name,
          value: cookie.value,
          url: `${this.baseUrl}/`,
          httpOnly: cookie.name === 'sid',
        }))
      );

      // 管理员浏览留言板：页面里已存储的 XSS 脚本会在此处执行
      await page.goto(`${this.baseUrl}/`, { waitUntil: 'networkidle2', timeout: 20000 });
      // 等待异步外带（fetch / Image / setTimeout 等）完成
      await new Promise((resolve) => setTimeout(resolve, 2200));

      this.status.runs += 1;
      this.status.lastVisitAt = new Date().toISOString();
      this.status.state = 'done';
      this.log(`admin reviewed comment #${commentId} (cookies issued: ${cookies.map((c) => c.name).join(', ')})`);
    } catch (err) {
      this.status.state = 'error';
      this.status.lastError = String((err && err.message) || err).slice(0, 200);
      this.log(`visit for comment #${commentId} failed: ${this.status.lastError}`);
    } finally {
      if (browser) {
        try {
          await browser.close();
        } catch (err) {
          /* ignore */
        }
      }
      this.currentBrowser = null;
    }
  }

  async shutdown() {
    this.closed = true;
    this.queue = [];
    if (this.currentBrowser) {
      try {
        await this.currentBrowser.close();
      } catch (err) {
        /* ignore */
      }
      this.currentBrowser = null;
    }
  }
}

module.exports = { AdminBot };
