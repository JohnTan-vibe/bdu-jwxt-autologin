import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './cdp-client.mjs';
import { CoordinatorSim } from './coordinator-sim.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(__dirname, '../..');
const AUTOLOGIN_JS_PATH = path.join(REPO_ROOT, 'app/src/main/assets/autologin.js');
const MOCK_SERVER_SCRIPT = path.join(REPO_ROOT, 'tools/mock-jwxt-server/server.py');

const HTTP_PORT = 19080;
const HTTPS_PORT = 19443;
const BASE_HTTP = `http://127.0.0.1:${HTTP_PORT}`;
const BASE_HTTPS = `https://127.0.0.1:${HTTPS_PORT}`;

const rawAutoLoginJs = fs.readFileSync(AUTOLOGIN_JS_PATH, 'utf8');
const wrappedAutoLoginJs = `(function(){try{\n${rawAutoLoginJs}\n}catch(e){console.error('[E2E autologin err]',e);}})();`;

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

async function waitForServer(url, timeoutMs = 10000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(url);
      if (res.ok) return;
    } catch {}
    await sleep(100);
  }
  throw new Error(`Mock server did not become ready at ${url}`);
}

async function resetMockStats() {
  const res = await fetch(`${BASE_HTTP}/__reset`, { method: 'POST' });
  assert.equal(res.status, 200);
}

async function getMockStats() {
  const res = await fetch(`${BASE_HTTP}/__stats`);
  return res.json();
}

function startBridgeServer(getCoordinator) {
  const server = http.createServer((req, res) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
    res.setHeader('Cache-Control', 'no-store');
    if (req.method === 'OPTIONS') {
      res.writeHead(204);
      res.end();
      return;
    }
    const coord = getCoordinator();
    const url = new URL(req.url, 'http://127.0.0.1');
    if (!coord) {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end('{"active":false,"currentStep":0,"totalSteps":0,"retryDelayMs":0,"autoEnterTarget":"","autoEnterPending":false,"autoDismissPopups":true,"group":null}');
      return;
    }
    if (url.pathname === '/state') {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(coord.getStateJson());
      return;
    }
    if (url.pathname === '/debounce') {
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end(String(coord.getRemainingDebounceMs()));
      return;
    }
    if (url.pathname === '/claim') {
      const step = Number(url.searchParams.get('step'));
      const ok = coord.claimStep(step);
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end(ok ? 'true' : 'false');
      return;
    }
    if (url.pathname === '/claimAutoEnter') {
      const ok = coord.claimAutoEnter();
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end(ok ? 'true' : 'false');
      return;
    }
    if (url.pathname === '/popupDismissed') {
      coord.reportPopupDismissed();
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end('ok');
      return;
    }
    if (url.pathname === '/settled') {
      const pw = url.searchParams.get('pw') === '1';
      coord.reportPageSettled(pw);
      res.writeHead(200, { 'Content-Type': 'text/plain' });
      res.end('ok');
      return;
    }
    res.writeHead(404);
    res.end('not found');
  });

  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      resolve({ server, port });
    });
  });
}

function makeBridgeInitScript(bridgePort) {
  const base = `http://127.0.0.1:${bridgePort}`;
  return `
    (function() {
      function syncGet(path) {
        var xhr = new XMLHttpRequest();
        xhr.open('GET', '${base}' + path, false);
        xhr.send(null);
        return xhr.responseText;
      }
      function syncPost(path) {
        var xhr = new XMLHttpRequest();
        xhr.open('POST', '${base}' + path, false);
        xhr.send(null);
        return xhr.responseText;
      }
      window.AndroidAutoLogin = {
        getStateJson: function() { return syncGet('/state'); },
        claimStep: function(expectedStep) { return syncPost('/claim?step=' + encodeURIComponent(String(expectedStep))) === 'true'; },
        getRemainingDebounceMs: function() { return Number(syncGet('/debounce')) || 0; },
        reportPageSettled: function(hasPw) { syncPost('/settled?pw=' + (hasPw ? '1' : '0')); },
        claimAutoEnter: function() { return syncPost('/claimAutoEnter') === 'true'; },
        reportPopupDismissed: function() { syncPost('/popupDismissed'); }
      };
    })();
  `;
}

function twoLayerGroups(overrides = {}) {
  return [
    { name: '网关认证', username: '2024001', password: 'pass1', ...(overrides.l1 || {}) },
    { name: '教务系统', username: '2024001', password: 'pass2', ...(overrides.l2 || {}) },
  ];
}

async function waitForStatus(coord, targetType, timeoutMs = 6000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (coord.status.type === targetType) return;
    await sleep(60);
  }
  throw new Error(`Expected coordinator status ${targetType}, got ${JSON.stringify(coord.status)}`);
}

async function main() {
  const serverProc = spawn(
    'python3',
    [MOCK_SERVER_SCRIPT, '--host', '127.0.0.1', '--http-port', String(HTTP_PORT), '--https-port', String(HTTPS_PORT), '--quiet'],
    { stdio: ['ignore', 'pipe', 'pipe'] }
  );
  let serverErr = '';
  serverProc.stderr.on('data', (d) => (serverErr += String(d)));

  let currentCoord = null;
  const { server: bridgeServer, port: bridgePort } = await startBridgeServer(() => currentCoord);
  const bridgeInitScript = makeBridgeInitScript(bridgePort);
  const browser = await launchChromium();

  const results = [];

  async function runTest(name, fn) {
    await resetMockStats();
    currentCoord = null;
    const start = Date.now();
    try {
      await fn();
      const ms = Date.now() - start;
      results.push({ name, ok: true, ms });
      console.log(`PASS (${ms}ms) ${name}`);
    } catch (err) {
      const ms = Date.now() - start;
      results.push({ name, ok: false, ms, error: err });
      console.error(`FAIL (${ms}ms) ${name}\n  ${err.stack || err.message}`);
    }
  }

  try {
    await waitForServer(`${BASE_HTTP}/__stats`);
    console.log(`Chromium: ${browser.executable}`);
    console.log(`Mock server: ${BASE_HTTP} & ${BASE_HTTPS}`);

    // 1. 2-layer HTTP redirect happy path + captcha decoy ignored + single-step credential isolation
    await runTest('1. 2-layer HTTP redirect happy path (captcha decoy ignored & credential isolation)', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/`, passwordGroups: twoLayerGroups() });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        await waitForStatus(currentCoord, 'Completed');
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer1_success, 1);
        assert.equal(stats.counts.layer2_post, 1);
        assert.equal(stats.counts.layer2_success, 1);
        // Verify credential isolation: step 0 never saw pass2, step 1 never saw pass1, exhausted sees null.
        const stateReads = currentCoord.trace.filter((e) => e.op === 'getStateJson');
        assert.ok(stateReads.some((e) => e.currentStep === 0 && e.exposedPassword === 'pass1'));
        assert.ok(stateReads.some((e) => e.currentStep === 1 && e.exposedPassword === 'pass2'));
        assert.ok(stateReads.every((e) => !(e.currentStep === 0 && e.exposedPassword === 'pass2')));
        assert.ok(stateReads.every((e) => !(e.currentStep === 1 && e.exposedPassword === 'pass1')));
        assert.ok(stateReads.every((e) => !(!e.active && e.exposedPassword !== null)));
      } finally {
        await page.close();
      }
    });

    // 2. Valid cookie directly reaches homepage without submitting credentials
    await runTest('2. Valid cookie reaches homepage directly without submitting (Idle)', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/`, passwordGroups: twoLayerGroups() });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/`);
        assert.equal(await page.evaluate('location.pathname'), '/home');
        await sleep(300);
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 0);
        assert.equal(stats.counts.layer2_post, 0);
        assert.equal(currentCoord.status.type, 'Idle');
        assert.equal(currentCoord.currentStep, 0);
      } finally {
        await page.close();
      }
    });

    // 3. Cookie expiry triggers fresh sequential login
    await runTest('3. Cookie expiry triggers fresh sequential 2-layer login', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/`, passwordGroups: twoLayerGroups() });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/cookie-expired`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        await waitForStatus(currentCoord, 'Completed');
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1);
      } finally {
        await page.close();
      }
    });

    // 4. Wrong Layer 2 password triggers EXACTLY 1 POST attempt and stops (anti-lockout)
    await runTest('4. Wrong Layer 2 password triggers EXACTLY 1 POST attempt (anti-lockout)', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/`,
        passwordGroups: twoLayerGroups({ l2: { password: 'WRONG_PASSWORD' } }),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/`);
        await page.waitFor('location.pathname === "/layer2" && !!document.getElementById("l2-error")', { timeoutMs: 8000 });
        await waitForStatus(currentCoord, 'StoppedAntiLockout');
        await sleep(1600); // Ensure no retry loop happens after debounce expires!
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1, 'Must submit Layer 2 EXACTLY once');
        assert.equal(currentCoord.active, false);
        assert.equal(currentCoord.claimStep(1), false);
      } finally {
        await page.close();
      }
    });

    // 5. SPA dynamic modal (same-page Layer 2 injected at 350ms, testing debounce retry!)
    await runTest('5. SPA dynamic modal at 350ms completes via debounce retry + MutationObserver', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/spa`, passwordGroups: twoLayerGroups() });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/spa`);
        await page.waitFor(
          'document.getElementById("spa-home") && getComputedStyle(document.getElementById("spa-home")).display !== "none"',
          { timeoutMs: 8000 }
        );
        await waitForStatus(currentCoord, 'Completed', 5000);
        const stats = await getMockStats();
        assert.equal(stats.counts.spa_l1_post, 1);
        assert.equal(stats.counts.spa_l2_post, 1);
        const claims = currentCoord.trace.filter((e) => e.op === 'claimStep' && e.granted);
        assert.equal(claims.length, 2);
        assert.ok(claims[1].t - claims[0].t >= 1000, `Expected >=1000ms debounce gap, got ${claims[1].t - claims[0].t}`);
      } finally {
        await page.close();
      }
    });

    // 6. React-like _valueTracker + descriptor override
    await runTest('6. React-like _valueTracker + overridden descriptor controlled form', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/react-like`,
        passwordGroups: [{ name: 'React层', username: '2024001', password: 'pass1' }],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/react-like`);
        await page.waitFor('!!document.getElementById("react-ok")', { timeoutMs: 5000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.react_post, 1);
      } finally {
        await page.close();
      }
    });

    // 7. Vue-like reactive form
    await runTest('7. Vue-like reactive form requiring prototype setter + input/change/blur', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/vue-like`,
        passwordGroups: [{ name: 'Vue层', username: '2024001', password: 'pass1' }],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/vue-like`);
        await page.waitFor('!!document.getElementById("vue-ok")', { timeoutMs: 5000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.vue_post, 1);
      } finally {
        await page.close();
      }
    });

    // 8. Pure password-only layer (blank username, stray search box untouched)
    await runTest('8. Pure password-only layer leaves stray search box untouched', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/pure-password`,
        passwordGroups: [{ name: '口令层', username: '', password: 'pass1' }],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/pure-password`);
        await page.waitFor('!!document.getElementById("pure-ok")', { timeoutMs: 5000 });
        assert.equal(await page.evaluate('document.getElementById("stray-search").value'), '');
        const stats = await getMockStats();
        assert.equal(stats.counts.pure_pw_post, 1);
      } finally {
        await page.close();
      }
    });

    // 9. Custom CSS selectors bypassing decoy password field
    await runTest('9. Custom CSS selectors bypass decoy password field', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/custom-selector`,
        passwordGroups: [
          {
            name: '真实认证框',
            username: '2024001',
            password: 'pass1',
            usernameSelector: '#custom-user',
            passwordSelector: '#custom-pass',
            submitSelector: '#custom-go',
          },
        ],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/custom-selector`);
        await page.waitFor('!!document.getElementById("custom-ok")', { timeoutMs: 5000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.custom_selector_post, 1);
      } finally {
        await page.close();
      }
    });

    // 10. Change-password trap (3 visible password inputs) safely skipped
    await runTest('10. Change-password trap (3 password inputs) safely skipped without custom selector', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/change-password-trap`,
        passwordGroups: [{ name: '普通层', username: '2024001', password: 'pass1' }],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/change-password-trap`);
        await sleep(600);
        const stats = await getMockStats();
        assert.equal(stats.counts.change_pw_post, 0);
        assert.equal(await page.evaluate('document.getElementById("old-pw").value'), '');
        assert.equal(await page.evaluate('document.getElementById("new-pw").value'), '');
        assert.equal(await page.evaluate('document.getElementById("confirm-pw").value'), '');
        assert.equal(currentCoord.currentStep, 0);
      } finally {
        await page.close();
      }
    });

    // 11. Slow submit (800ms) with DOM mutations does not double-fill even with 2 groups configured
    await runTest('11. Slow submit (800ms) with DOM mutations does not double-fill or double-submit', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/slow-submit`,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/slow-submit`);
        await page.waitFor('!!document.getElementById("slow-ok")', { timeoutMs: 6000 });
        await sleep(1200);
        const txt = await page.evaluate('document.getElementById("slow-ok").textContent');
        assert.ok(txt.includes('1'), `Expected single submit, got: ${txt}`);
        const stats = await getMockStats();
        assert.equal(stats.counts.slow_submit_post, 1);
        assert.equal(currentCoord.currentStep, 1, 'Must NOT claim step 2 on the same slow-submitting DOM node');
      } finally {
        await page.close();
      }
    });

    // 12. Manual button text match (进入 / Sign in) + form.requestSubmit fallback + Enter key fallback
    await runTest('12. Button text match (进入) + form.requestSubmit fallback + Enter key fallback', async () => {
      // 12a: <a role="button">进入</a>
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/manual-match`,
        passwordGroups: [{ name: '匹配层', username: '2024001', password: 'pass1' }],
      });
      let page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/manual-match?label=${encodeURIComponent('进入')}`);
        await page.waitFor('!!document.getElementById("manual-ok")', { timeoutMs: 5000 });
      } finally {
        await page.close();
      }

      // 12b: <a role="button">Sign in</a>
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/manual-match`,
        passwordGroups: [{ name: '英文匹配', username: '2024001', password: 'pass1' }],
      });
      page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/manual-match?label=${encodeURIComponent('Sign in')}`);
        await page.waitFor('!!document.getElementById("manual-ok")', { timeoutMs: 5000 });
      } finally {
        await page.close();
      }

      // 12c: buttonless <form> -> requestSubmit()
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/form-fallback`,
        passwordGroups: [{ name: '表单回退', username: '2024001', password: 'pass1' }],
      });
      page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/form-fallback`);
        await page.waitFor('!!document.getElementById("form-fallback-ok")', { timeoutMs: 5000 });
      } finally {
        await page.close();
      }

      // 12d: div-only no form no button -> Enter key dispatch
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/enter-fallback`,
        passwordGroups: [{ name: 'Enter回退', username: '2024001', password: 'pass1' }],
      });
      page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/enter-fallback`);
        await page.waitFor('!!document.getElementById("enter-ok")', { timeoutMs: 5000 });
      } finally {
        await page.close();
      }

      const stats = await getMockStats();
      assert.equal(stats.counts.manual_match_post, 2);
      assert.equal(stats.counts.form_fallback_post, 1);
      assert.equal(stats.counts.enter_fallback_post, 1);
    });

    // 13. Idempotent double-injection
    await runTest('13. Idempotent double-injection does not duplicate observers or double-submit', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/`, passwordGroups: twoLayerGroups() });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/layer1`);
        // Immediately re-inject autologin.js twice more!
        await page.evaluate(wrappedAutoLoginJs);
        await page.evaluate(wrappedAutoLoginJs);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1);
      } finally {
        await page.close();
      }
    });

    // 14. Re-run (window.__jwxtAutoLoginResetAndRun()) on already-loaded login page
    await runTest('14. Re-run (__jwxtAutoLoginResetAndRun) works cleanly without reload', async () => {
      // Start disabled so initial load skips login.
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/`,
        autoLoginEnabled: false,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/layer1`);
        await sleep(350);
        let stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 0);
        assert.equal(currentCoord.status.type, 'Disabled');

        // User taps Re-run in app toolbar!
        currentCoord.onManualRerun();
        await page.evaluate('window.__jwxtAutoLoginResetAndRun()');
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1);
      } finally {
        await page.close();
      }
    });

    // 15. Self-signed HTTPS + UA check + missing bridge safe exit
    await runTest('15. HTTPS self-signed 2-layer login + sanitized UA check + missing bridge safe exit', async () => {
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTPS}/`, passwordGroups: twoLayerGroups() });
      const sanitizedUa = 'Mozilla/5.0 (Linux; Android 14; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36';
      const page = await browser.newPage({
        initScript: bridgeInitScript,
        onLoadScript: wrappedAutoLoginJs,
        userAgent: sanitizedUa,
      });
      try {
        await page.goto(`${BASE_HTTPS}/`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        await page.goto(`${BASE_HTTPS}/ua-check`);
        const serverUa = await page.evaluate('document.getElementById("server-ua").textContent');
        assert.equal(serverUa.toLowerCase().includes('; wv'), false);
        const stats = await getMockStats();
        assert.equal(stats.hasWvToken, false);
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1);
      } finally {
        await page.close();
      }

      // Missing bridge must exit silently without throwing.
      const barePage = await browser.newPage({ onLoadScript: wrappedAutoLoginJs });
      try {
        await barePage.goto(`${BASE_HTTP}/layer1`);
        assert.equal(await barePage.evaluate('typeof window.AndroidAutoLogin'), 'undefined');
        assert.equal(await barePage.evaluate('window.__jwxtAutoLoginInstalled'), true);
      } finally {
        await barePage.close();
      }
    });

    // 16. Edge-case hardening: invalid JSON, invalid CSS selector, hidden decoy password, SPA wrong-password anti-lockout
    await runTest('16. Invalid JSON, invalid selector, hidden decoy password, and SPA wrong-pw anti-lockout', async () => {
      // 16a: Invalid JSON from bridge must exit cleanly without mutating DOM
      const badJsonBridge = `
        window.AndroidAutoLogin = {
          getStateJson: function() { return '{not valid json'; },
          claimStep: function() { return false; },
          getRemainingDebounceMs: function() { return 0; },
          reportPageSettled: function() {}
        };
      `;
      let page = await browser.newPage({ initScript: badJsonBridge, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/layer1`);
        await sleep(200);
        assert.equal(await page.evaluate('document.getElementById("l1-pass").value'), '');
      } finally {
        await page.close();
      }

      // 16b: Invalid CSS selector must not throw and must not fill wrong inputs
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/layer1`,
        passwordGroups: [{ name: '坏选择器', username: '2024001', password: 'pass1', passwordSelector: '[[[invalid' }],
      });
      page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/layer1`);
        await sleep(250);
        assert.equal(currentCoord.currentStep, 0);
        assert.equal(await page.evaluate('document.getElementById("l1-pass").value'), '');
      } finally {
        await page.close();
      }

      // 16c: Hidden decoy password input inside /layer1 does NOT trip 2+ change-password guard
      currentCoord = new CoordinatorSim({ entryUrl: `${BASE_HTTP}/`, passwordGroups: twoLayerGroups() });
      page = await browser.newPage({
        initScript: bridgeInitScript,
        onLoadScript: `(function(){var f=document.getElementById('l1-form');if(f){var h=document.createElement('input');h.type='password';h.style.display='none';f.appendChild(h);}})();${wrappedAutoLoginJs}`,
      });
      try {
        await page.goto(`${BASE_HTTP}/layer1`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.layer1_post, 1);
        assert.equal(stats.counts.layer2_post, 1);
      } finally {
        await page.close();
      }

      // 16d: SPA wrong Layer 2 password reports StoppedAntiLockout with EXACTLY 1 L2 POST
      await resetMockStats();
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/spa`,
        passwordGroups: twoLayerGroups({ l2: { password: 'WRONG' } }),
      });
      page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/spa`);
        await page.waitFor('document.getElementById("spa-l2-msg") && document.getElementById("spa-l2-msg").textContent.includes("密码错误")', { timeoutMs: 6000 });
        await waitForStatus(currentCoord, 'StoppedAntiLockout', 5000);
        const stats = await getMockStats();
        assert.equal(stats.counts.spa_l1_post, 1);
        assert.equal(stats.counts.spa_l2_post, 1);
      } finally {
        await page.close();
      }
    });

    // 17. Full WebVPN L1 -> dashboard -> auto-click 新教务系统-师生端 -> JWXT L2 -> /home
    await runTest('17. Full WebVPN L1 -> dashboard -> auto-enter 新教务系统-师生端 -> JWXT L2 -> /home', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn/login`,
        autoEnterTarget: '新教务系统-师生端',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/webvpn/login`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 10000 });
        await waitForStatus(currentCoord, 'Completed', 5000);
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_l1_post, 1);
        assert.equal(stats.counts.webvpn_dash_get, 1);
        assert.equal(stats.counts.webvpn_jwxt_get, 1);
        assert.equal(stats.counts.layer2_post, 1);
        assert.equal(currentCoord.autoEnterClaimed, true);
      } finally {
        await page.close();
      }
    });

    // 18. WebVPN immediate + delayed + stubborn broken-JS 关注微信公众号 QR modal auto-dismissed + auto-enter succeeds
    await runTest('18. WebVPN immediate, delayed, and stubborn broken-JS WeChat QR modals auto-dismissed', async () => {
      for (const variant of ['immediate', 'delayed', 'stubborn']) {
        await resetMockStats();
        currentCoord = new CoordinatorSim({
          entryUrl: `${BASE_HTTP}/webvpn?popup=${variant}`,
          autoEnterTarget: '新教务系统-师生端',
          autoDismissPopups: true,
          passwordGroups: twoLayerGroups(),
        });
        const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
        try {
          await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
          await page.goto(`${BASE_HTTP}/webvpn?popup=${variant}`);
          await page.waitFor('location.pathname === "/home" || location.pathname === "/webvpn/jwxt"', { timeoutMs: 8000 });
          assert.ok(
            currentCoord.popupDismissCount >= 1,
            `Expected popupDismissCount >= 1 for variant=${variant}, got ${currentCoord.popupDismissCount}`
          );
          assert.equal(
            currentCoord.autoEnterClaimed,
            true,
            `Expected autoEnterClaimed === true for variant=${variant}`
          );
        } finally {
          await page.close();
        }
      }

      // Dedicated DOM assertion on stubborn broken-JS close modal with autoEnterTarget empty
      await resetMockStats();
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn?popup=stubborn`,
        autoEnterTarget: '',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const stubbornPage = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await stubbornPage.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await stubbornPage.goto(`${BASE_HTTP}/webvpn?popup=stubborn`);
        await stubbornPage.waitFor(
          'getComputedStyle(document.getElementById("qr-modal")).display === "none" && !document.querySelector(".modal-backdrop") && !document.body.classList.contains("modal-open")',
          { timeoutMs: 4000 }
        );
        assert.equal(currentCoord.popupDismissCount, 1);
      } finally {
        await stubbornPage.close();
      }
    });

    // 19. Back navigation anti-hijack: after claimAutoEnter ran once, returning to WebVPN does NOT re-click
    await runTest('19. Back navigation anti-hijack prevents re-clicking WebVPN card', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn`,
        autoEnterTarget: '新教务系统-师生端',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/webvpn`);
        await page.waitFor('location.pathname === "/home"', { timeoutMs: 8000 });
        assert.equal(currentCoord.autoEnterClaimed, true);

        // User navigates back to WebVPN dashboard to open another system (e.g. 中国知网).
        await page.goto(`${BASE_HTTP}/webvpn`);
        await sleep(500);
        assert.equal(await page.evaluate('location.pathname'), '/webvpn');
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_jwxt_get, 1, 'Must NOT hijack Back navigation to JWXT again');
      } finally {
        await page.close();
      }
    });

    // 20. Valid WebVPN + JWXT cookies -> QR popup dismissed -> auto-enters target -> lands straight on /home (0 POSTs)
    await runTest('20. Valid cookies dismiss QR popup and auto-enter target with 0 login POSTs', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn?popup=immediate`,
        autoEnterTarget: '新教务系统-师生端',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/webvpn?popup=immediate`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_l1_post, 0);
        assert.equal(stats.counts.layer1_post, 0);
        assert.equal(stats.counts.layer2_post, 0);
        assert.ok(currentCoord.popupDismissCount >= 1);
        assert.equal(currentCoord.autoEnterClaimed, true);
      } finally {
        await page.close();
      }
    });

    // 21. Safety guard: modal with <input type="password"> and generic non-QR modal are NEVER dismissed
    await runTest('21. Safety guard keeps password modal and non-QR notice modal untouched', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn?popup=guards`,
        autoEnterTarget: '',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/webvpn?popup=guards`);
        await sleep(500);
        assert.equal(await page.evaluate('getComputedStyle(document.getElementById("notice-modal")).display !== "none"'), true);
        assert.equal(await page.evaluate('getComputedStyle(document.getElementById("pw-guard-modal")).display !== "none"'), true);
        assert.equal(currentCoord.popupDismissCount, 0);
      } finally {
        await page.close();
      }
    });

    // 22. 1-group WebVPN (active == false after Step 0) still honors autoEnterPending + css: selector mode
    await runTest('22. 1-group WebVPN (active==false after Step 0) honors autoEnterPending and css: selector', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn/login`,
        autoEnterTarget: 'css:[data-portal="jwxt-main"]',
        autoDismissPopups: true,
        passwordGroups: [{ name: 'WebVPN', username: '2024001', password: 'pass1' }],
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.goto(`${BASE_HTTP}/webvpn/login`);
        await page.waitFor('location.pathname === "/webvpn/jwxt"', { timeoutMs: 8000 });
        assert.equal(currentCoord.active, false);
        assert.equal(currentCoord.autoEnterClaimed, true);
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_l1_post, 1);
        assert.equal(stats.counts.webvpn_jwxt_get, 1);
      } finally {
        await page.close();
      }
    });

    // 23. Nested Wengine div card where only inner panel listens to click & calls window.open('/webvpn/jwxt', '_blank')
    await runTest('23. Nested Wengine div card click bubbles to inner listener and intercepts window.open', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn?mode=wengine_div`,
        autoEnterTarget: '新教务系统-师生端',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/webvpn?mode=wengine_div`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        assert.equal(currentCoord.autoEnterClaimed, true);
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_jwxt_get, 1);
      } finally {
        await page.close();
      }
    });

    // 24. Delayed async card with full-width dash (－) falls back to same-origin data-url and ignores raw IP decoy
    await runTest('24. Delayed full-width dash card uses same-origin data-url fallback and skips raw IP', async () => {
      currentCoord = new CoordinatorSim({
        entryUrl: `${BASE_HTTP}/webvpn?mode=delayed_data_url`,
        autoEnterTarget: '新教务系统-师生端',
        autoDismissPopups: true,
        passwordGroups: twoLayerGroups(),
      });
      const page = await browser.newPage({ initScript: bridgeInitScript, onLoadScript: wrappedAutoLoginJs });
      try {
        await page.setCookie('jwxt_l1', 'ok', `${BASE_HTTP}/`);
        await page.setCookie('jwxt_l2', 'ok', `${BASE_HTTP}/`);
        await page.goto(`${BASE_HTTP}/webvpn?mode=delayed_data_url`);
        await page.waitFor('location.pathname === "/home" && !!document.getElementById("home-banner")', { timeoutMs: 8000 });
        assert.equal(currentCoord.autoEnterClaimed, true);
        const stats = await getMockStats();
        assert.equal(stats.counts.webvpn_jwxt_get, 1);
      } finally {
        await page.close();
      }
    });
  } finally {
    await browser.close();
    bridgeServer.close();
    serverProc.kill('SIGTERM');
    await new Promise((r) => serverProc.once('exit', r));
  }

  const passed = results.filter((r) => r.ok).length;
  const failed = results.filter((r) => !r.ok).length;
  console.log(`\nSummary: ${passed}/${results.length} passed, ${failed} failed`);
  if (failed > 0) {
    if (serverErr) console.error('Mock server stderr:', serverErr);
    process.exit(1);
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
