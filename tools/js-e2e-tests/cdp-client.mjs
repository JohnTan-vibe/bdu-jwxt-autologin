import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

export function findChromiumExecutable() {
  const candidates = [
    process.env.CHROME_PATH,
    '/opt/ms-playwright/chromium-1255/chrome-linux64/chrome',
    '/opt/ms-playwright/chromium-1255/chrome-linux/chrome',
  ].filter(Boolean);

  for (const p of candidates) {
    if (fs.existsSync(p)) return p;
  }

  // Fallback scan under /opt/ms-playwright
  const root = '/opt/ms-playwright';
  if (fs.existsSync(root)) {
    for (const entry of fs.readdirSync(root)) {
      if (entry.startsWith('chromium-')) {
        for (const sub of ['chrome-linux64/chrome', 'chrome-linux/chrome']) {
          const full = path.join(root, entry, sub);
          if (fs.existsSync(full)) return full;
        }
      }
    }
  }
  throw new Error('Could not locate Chromium executable in /opt/ms-playwright');
}

export class CdpClient {
  constructor(wsUrl) {
    this.wsUrl = wsUrl;
    this.ws = null;
    this.nextId = 1;
    this.pending = new Map();
    this.listeners = new Map();
  }

  async connect() {
    this.ws = new WebSocket(this.wsUrl);
    await new Promise((resolve, reject) => {
      const onOpen = () => {
        cleanup();
        resolve();
      };
      const onErr = (err) => {
        cleanup();
        reject(err);
      };
      const cleanup = () => {
        this.ws.removeEventListener('open', onOpen);
        this.ws.removeEventListener('error', onErr);
      };
      this.ws.addEventListener('open', onOpen);
      this.ws.addEventListener('error', onErr);
    });

    this.ws.addEventListener('message', (event) => {
      const msg = JSON.parse(String(event.data));
      if (msg.id) {
        const entry = this.pending.get(msg.id);
        if (entry) {
          this.pending.delete(msg.id);
          if (msg.error) {
            entry.reject(new Error(`CDP error ${msg.error.code}: ${msg.error.message}`));
          } else {
            entry.resolve(msg.result);
          }
        }
      } else if (msg.method) {
        const key = `${msg.sessionId ?? ''}:${msg.method}`;
        const set = this.listeners.get(key);
        if (set) {
          for (const fn of [...set]) fn(msg.params);
        }
        const anySet = this.listeners.get(`*:${msg.method}`);
        if (anySet) {
          for (const fn of [...anySet]) fn(msg.params, msg.sessionId);
        }
      }
    });
  }

  send(method, params = {}, sessionId = undefined) {
    const id = this.nextId++;
    const payload = { id, method, params };
    if (sessionId) payload.sessionId = sessionId;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify(payload));
    });
  }

  on(method, fn, sessionId = '') {
    const key = `${sessionId}:${method}`;
    let set = this.listeners.get(key);
    if (!set) {
      set = new Set();
      this.listeners.set(key, set);
    }
    set.add(fn);
    return () => set.delete(fn);
  }

  async close() {
    if (this.ws && this.ws.readyState < 2) {
      this.ws.close();
    }
  }
}

export async function launchChromium() {
  const executable = findChromiumExecutable();
  const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'jwxt-e2e-chrome-'));
  const proc = spawn(
    executable,
    [
      '--headless=new',
      '--no-sandbox',
      '--disable-setuid-sandbox',
      '--disable-dev-shm-usage',
      '--disable-gpu',
      '--no-first-run',
      '--ignore-certificate-errors',
      '--remote-debugging-port=0',
      `--user-data-dir=${userDataDir}`,
      'about:blank',
    ],
    { stdio: ['ignore', 'ignore', 'pipe'] }
  );

  const wsUrl = await new Promise((resolve, reject) => {
    let stderr = '';
    const timer = setTimeout(() => {
      reject(new Error(`Timed out waiting for Chromium DevTools URL. stderr=${stderr}`));
    }, 15000);

    proc.stderr.on('data', (chunk) => {
      stderr += String(chunk);
      const match = stderr.match(/DevTools listening on (ws:\/\/[^\s]+)/);
      if (match) {
        clearTimeout(timer);
        resolve(match[1]);
      }
    });

    proc.once('exit', (code) => {
      clearTimeout(timer);
      reject(new Error(`Chromium exited early with code ${code}. stderr=${stderr}`));
    });
  });

  const client = new CdpClient(wsUrl);
  await client.connect();

  return {
    executable,
    client,
    async newPage({ onLoadScript = null, initScript = null, userAgent = null } = {}) {
      const { browserContextId } = await client.send('Target.createBrowserContext');
      const { targetId } = await client.send('Target.createTarget', {
        url: 'about:blank',
        browserContextId,
      });
      const { sessionId } = await client.send('Target.attachToTarget', {
        targetId,
        flatten: true,
      });

      await client.send('Page.enable', {}, sessionId);
      await client.send('Runtime.enable', {}, sessionId);
      await client.send('Network.enable', {}, sessionId);
      await client.send('Security.enable', {}, sessionId);
      await client.send('Security.setIgnoreCertificateErrors', { ignore: true }, sessionId);

      if (userAgent) {
        await client.send('Network.setUserAgentOverride', { userAgent }, sessionId);
      }

      if (initScript) {
        await client.send('Page.addScriptToEvaluateOnNewDocument', { source: initScript }, sessionId);
      }

      let loadCount = 0;
      const loadWaiters = [];
      let injectionChain = Promise.resolve();
      const unsubLoad = client.on(
        'Page.loadEventFired',
        () => {
          loadCount++;
          if (onLoadScript) {
            injectionChain = injectionChain
              .then(() =>
                client.send(
                  'Runtime.evaluate',
                  { expression: onLoadScript, returnByValue: true },
                  sessionId
                )
              )
              .catch(() => {});
          }
          for (const w of loadWaiters.splice(0)) w(loadCount);
        },
        sessionId
      );

      return {
        sessionId,
        async goto(url) {
          const before = loadCount;
          await client.send('Page.navigate', { url }, sessionId);
          await this.waitForLoadAfter(before);
          await injectionChain;
        },
        async waitForLoadAfter(beforeCount, timeoutMs = 8000) {
          if (loadCount > beforeCount) return;
          await new Promise((resolve, reject) => {
            const timer = setTimeout(() => reject(new Error(`Load timeout after count=${beforeCount}`)), timeoutMs);
            loadWaiters.push(() => {
              clearTimeout(timer);
              resolve();
            });
          });
        },
        async evaluate(expression) {
          const res = await client.send(
            'Runtime.evaluate',
            { expression, returnByValue: true, awaitPromise: true },
            sessionId
          );
          if (res.exceptionDetails) {
            throw new Error(`Page eval error: ${JSON.stringify(res.exceptionDetails)}`);
          }
          return res.result ? res.result.value : undefined;
        },
        async waitFor(predicateExpr, { timeoutMs = 6000, intervalMs = 80 } = {}) {
          const deadline = Date.now() + timeoutMs;
          let lastErr = null;
          while (Date.now() < deadline) {
            try {
              const ok = await this.evaluate(predicateExpr);
              if (ok) return true;
            } catch (e) {
              lastErr = e;
            }
            await new Promise((r) => setTimeout(r, intervalMs));
          }
          throw new Error(`waitFor timed out (${timeoutMs}ms): ${predicateExpr}${lastErr ? ` lastErr=${lastErr.message}` : ''}`);
        },
        async setCookie(name, value, url) {
          await client.send('Network.setCookie', { name, value, url, path: '/' }, sessionId);
        },
        async getUrl() {
          return this.evaluate('location.href');
        },
        async close() {
          unsubLoad();
          try {
            await client.send('Target.closeTarget', { targetId });
          } catch {}
          try {
            await client.send('Target.disposeBrowserContext', { browserContextId });
          } catch {}
        },
      };
    },
    async close() {
      try {
        await client.send('Browser.close');
      } catch {}
      await client.close();
      if (proc.exitCode === null) {
        proc.kill('SIGTERM');
        await new Promise((resolve) => {
          const timer = setTimeout(() => {
            try { proc.kill('SIGKILL'); } catch {}
            resolve();
          }, 3000);
          proc.once('exit', () => {
            clearTimeout(timer);
            resolve();
          });
        });
      }
      try {
        fs.rmSync(userDataDir, { recursive: true, force: true, maxRetries: 6, retryDelay: 100 });
      } catch {
        // Ignore residual temp lock cleanup warnings after browser shutdown.
      }
    },
  };
}
