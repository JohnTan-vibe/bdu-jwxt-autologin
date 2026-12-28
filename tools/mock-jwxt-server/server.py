#!/usr/bin/env python3
"""Mock multi-layer campus JWXT HTTP (18080) & HTTPS (18443) server.

Uses Python 3 stdlib only. Auto-generates a self-signed certificate via openssl
when missing so Android WebView SSL handling can be tested alongside HTTP flows.
"""

from __future__ import annotations

import argparse
import html
import http.cookies
import json
import os
import socketserver
import ssl
import subprocess
import sys
import threading
import urllib.parse
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent
CERTS_DIR = BASE_DIR / "certs"
CERT_FILE = CERTS_DIR / "mock_cert.pem"
KEY_FILE = CERTS_DIR / "mock_key.pem"

VALID_L1_USER = "2024001"
VALID_L1_PASS = "pass1"
VALID_L2_USER = "2024001"
VALID_L2_PASS = "pass2"


class ServerStats:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self.reset()

    def reset(self) -> None:
        with self._lock:
            self.counts: dict[str, int] = {
                "layer1_post": 0,
                "layer1_success": 0,
                "layer2_post": 0,
                "layer2_success": 0,
                "spa_l1_post": 0,
                "spa_l2_post": 0,
                "react_post": 0,
                "vue_post": 0,
                "pure_pw_post": 0,
                "custom_selector_post": 0,
                "change_pw_post": 0,
                "slow_submit_post": 0,
                "manual_match_post": 0,
                "form_fallback_post": 0,
                "enter_fallback_post": 0,
                "home_get": 0,
                "webvpn_l1_post": 0,
                "webvpn_dash_get": 0,
                "webvpn_jwxt_get": 0,
            }
            self.last_user_agent: str = ""
            self.last_headers: dict[str, str] = {}
            self.history: list[dict[str, object]] = []

    def record_request(self, path: str, method: str, headers: dict[str, str]) -> None:
        with self._lock:
            ua = headers.get("User-Agent", "")
            if ua:
                self.last_user_agent = ua
            self.last_headers = dict(headers)
            self.history.append({"method": method, "path": path, "ua": ua})
            if len(self.history) > 100:
                self.history = self.history[-100:]

    def inc(self, key: str) -> None:
        with self._lock:
            self.counts[key] = self.counts.get(key, 0) + 1

    def snapshot(self) -> dict[str, object]:
        with self._lock:
            return {
                "counts": dict(self.counts),
                "lastUserAgent": self.last_user_agent,
                "hasWvToken": "; wv" in self.last_user_agent.lower()
                or ";wv" in self.last_user_agent.lower(),
                "lastHeaders": dict(self.last_headers),
                "history": list(self.history[-30:]),
            }


STATS = ServerStats()

BASE_CSS = """
:root {
  --bg: #f3f6fb;
  --surface: #ffffff;
  --border: #d8e1ee;
  --text: #16233b;
  --muted: #5a6b88;
  --primary: #1a56db;
  --primary-dark: #1341a8;
  --ok-bg: #e8f8ee;
  --ok-fg: #146c43;
  --err-bg: #fdecec;
  --err-fg: #b42318;
  --warn-bg: #fff6e5;
  --warn-fg: #9a5b00;
}
* { box-sizing: border-box; }
body {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Noto Sans SC", "Microsoft YaHei", sans-serif;
  background: linear-gradient(160deg, #eaf1fb 0%, var(--bg) 55%, #eef4f8 100%);
  color: var(--text);
  min-height: 100vh;
}
header {
  background: linear-gradient(90deg, #103a7d, #1a56db);
  color: #fff;
  padding: 16px 20px;
  box-shadow: 0 2px 10px rgba(16, 58, 125, 0.2);
}
header h1 { margin: 0; font-size: 18px; letter-spacing: 0.3px; }
header p { margin: 4px 0 0; font-size: 12px; opacity: 0.85; }
main { max-width: 760px; margin: 24px auto; padding: 0 16px 40px; }
.card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 14px;
  padding: 22px;
  box-shadow: 0 8px 24px rgba(22, 35, 59, 0.06);
  margin-bottom: 16px;
}
.badge {
  display: inline-block;
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 999px;
  background: #e6efff;
  color: #1341a8;
  font-weight: 600;
  margin-bottom: 10px;
}
.alert-err {
  background: var(--err-bg);
  color: var(--err-fg);
  border: 1px solid #f5c2c0;
  padding: 10px 12px;
  border-radius: 8px;
  margin-bottom: 14px;
  font-size: 14px;
}
.alert-ok {
  background: var(--ok-bg);
  color: var(--ok-fg);
  border: 1px solid #b6e6c8;
  padding: 10px 12px;
  border-radius: 8px;
  margin-bottom: 14px;
  font-size: 14px;
}
.alert-warn {
  background: var(--warn-bg);
  color: var(--warn-fg);
  border: 1px solid #f3d499;
  padding: 10px 12px;
  border-radius: 8px;
  margin-bottom: 14px;
  font-size: 14px;
}
label { display: block; font-size: 13px; color: var(--muted); margin: 12px 0 5px; font-weight: 600; }
input[type="text"], input[type="password"], input[type="search"], input[type="email"] {
  width: 100%;
  padding: 11px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  font-size: 15px;
  outline: none;
  background: #fcfdff;
}
input:focus { border-color: var(--primary); box-shadow: 0 0 0 3px rgba(26, 86, 219, 0.14); }
.btn {
  display: inline-block;
  margin-top: 16px;
  padding: 11px 18px;
  border: none;
  border-radius: 8px;
  background: var(--primary);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  text-decoration: none;
}
.btn:hover { background: var(--primary-dark); }
.btn-secondary {
  background: #eef3fa;
  color: var(--text);
  border: 1px solid var(--border);
}
.btn-row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
table { width: 100%; border-collapse: collapse; margin-top: 10px; font-size: 14px; }
th, td { text-align: left; padding: 9px 10px; border-bottom: 1px solid #e9eef6; }
th { color: var(--muted); font-weight: 600; background: #f8fafd; }
code, pre {
  background: #f1f5fa;
  border: 1px solid #dce4ef;
  border-radius: 6px;
  padding: 2px 6px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  word-break: break-all;
}
pre { padding: 12px; white-space: pre-wrap; }
.nav-links { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; font-size: 13px; }
.nav-links a { color: #1a56db; text-decoration: none; padding: 4px 8px; background: #edf3ff; border-radius: 6px; }
.captcha-row { display: flex; gap: 8px; align-items: center; }
.captcha-img {
  background: repeating-linear-gradient(45deg, #dce6f7, #dce6f7 6px, #f0f4fc 6px, #f0f4fc 12px);
  color: #1f3d7a;
  font-weight: 700;
  letter-spacing: 3px;
  padding: 10px 14px;
  border-radius: 8px;
  border: 1px solid var(--border);
  white-space: nowrap;
  user-select: none;
}
.modal-backdrop {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
}
.modal-backdrop .card { width: 100%; max-width: 420px; margin: 0; }
"""


def render_page(title: str, subtitle: str, body_html: str) -> bytes:
    doc = f"""<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>{html.escape(title)}</title>
  <style>{BASE_CSS}</style>
</head>
<body>
  <header>
    <h1>{html.escape(title)}</h1>
    <p>{html.escape(subtitle)}</p>
  </header>
  <main>
    {body_html}
  </main>
</body>
</html>"""
    return doc.encode("utf-8")


def ensure_self_signed_cert(cert_path: Path, key_path: Path) -> None:
    if cert_path.exists() and key_path.exists():
        return
    cert_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        "openssl",
        "req",
        "-x509",
        "-newkey",
        "rsa:2048",
        "-nodes",
        "-keyout",
        str(key_path),
        "-out",
        str(cert_path),
        "-days",
        "365",
        "-subj",
        "/CN=10.0.2.2/O=JwxtExpressMock",
        "-addext",
        "subjectAltName=DNS:localhost,IP:127.0.0.1,IP:10.0.2.2",
    ]
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


class ThreadingHTTPServer(socketserver.ThreadingMixIn, HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


class MockJwxtHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: object) -> None:
        if os.environ.get("JWXT_MOCK_QUIET") == "1":
            return
        sys.stderr.write(f"[mock-jwxt] {self.address_string()} - {format % args}\n")

    def _parse_cookies(self) -> dict[str, str]:
        raw = self.headers.get("Cookie", "")
        jar = http.cookies.SimpleCookie()
        try:
            jar.load(raw)
        except http.cookies.CookieError:
            return {}
        return {k: v.value for k, v in jar.items()}

    def _read_body_str(self) -> str:
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0:
            return ""
        return self.rfile.read(length).decode("utf-8", errors="replace")

    def _parse_form(self) -> dict[str, str]:
        body = self._read_body_str()
        ctype = (self.headers.get("Content-Type") or "").lower()
        if "application/json" in ctype:
            try:
                data = json.loads(body or "{}")
                return {str(k): str(v) for k, v in data.items()}
            except json.JSONDecodeError:
                return {}
        parsed = urllib.parse.parse_qs(body, keep_blank_values=True)
        return {k: v[0] if v else "" for k, v in parsed.items()}

    def _send_html(
        self,
        body: bytes,
        status: int = HTTPStatus.OK,
        set_cookies: list[str] | None = None,
    ) -> None:
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if set_cookies:
            for c in set_cookies:
                self.send_header("Set-Cookie", c)
        self.end_headers()
        self.wfile.write(body)

    def _send_json(self, obj: object, status: int = HTTPStatus.OK) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _redirect(self, location: str, set_cookies: list[str] | None = None) -> None:
        self.send_response(HTTPStatus.FOUND)
        self.send_header("Location", location)
        self.send_header("Content-Length", "0")
        self.send_header("Cache-Control", "no-store")
        if set_cookies:
            for c in set_cookies:
                self.send_header("Set-Cookie", c)
        self.end_headers()

    def do_OPTIONS(self) -> None:
        self.send_response(HTTPStatus.NO_CONTENT)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        qs = urllib.parse.parse_qs(parsed.query)
        STATS.record_request(path, "GET", dict(self.headers.items()))
        cookies = self._parse_cookies()

        if path == "/__stats":
            self._send_json(STATS.snapshot())
            return

        if path == "/cookie-expired":
            self._redirect(
                "/layer1?expired=1",
                set_cookies=[
                    "jwxt_l1=; Path=/; Max-Age=0",
                    "jwxt_l2=; Path=/; Max-Age=0",
                ],
            )
            return

        if path == "/":
            if cookies.get("jwxt_l1") == "ok" and cookies.get("jwxt_l2") == "ok":
                self._redirect("/home")
            elif cookies.get("jwxt_l1") == "ok":
                self._redirect("/layer2")
            else:
                self._redirect("/layer1")
            return

        if path == "/layer1":
            self._serve_layer1(qs)
            return

        if path == "/layer2":
            if cookies.get("jwxt_l1") != "ok":
                self._redirect("/layer1")
                return
            self._serve_layer2(qs)
            return

        if path == "/home":
            if cookies.get("jwxt_l1") != "ok" or cookies.get("jwxt_l2") != "ok":
                self._redirect("/")
                return
            STATS.inc("home_get")
            self._serve_home(cookies)
            return

        if path == "/logout":
            self._redirect(
                "/layer1?logout=1",
                set_cookies=[
                    "jwxt_l1=; Path=/; Max-Age=0",
                    "jwxt_l2=; Path=/; Max-Age=0",
                ],
            )
            return

        if path == "/spa":
            self._serve_spa()
            return

        if path == "/react-like":
            self._serve_react_like()
            return

        if path == "/vue-like":
            self._serve_vue_like()
            return

        if path == "/pure-password":
            self._serve_pure_password()
            return

        if path == "/custom-selector":
            self._serve_custom_selector()
            return

        if path == "/change-password-trap":
            self._serve_change_password_trap()
            return

        if path == "/slow-submit":
            self._serve_slow_submit()
            return

        if path == "/manual-match":
            self._serve_manual_match(qs)
            return

        if path == "/form-fallback":
            self._serve_form_fallback()
            return

        if path == "/enter-fallback":
            self._serve_enter_fallback()
            return

        if path == "/ua-check":
            self._serve_ua_check()
            return

        if path == "/dialogs":
            self._serve_dialogs()
            return

        if path == "/webvpn":
            if cookies.get("jwxt_l1") != "ok":
                self._redirect("/webvpn/login")
                return
            STATS.inc("webvpn_dash_get")
            self._serve_webvpn_dashboard(qs)
            return

        if path == "/webvpn/login":
            self._serve_webvpn_login(qs)
            return

        if path == "/webvpn/jwxt":
            if cookies.get("jwxt_l1") != "ok":
                self._redirect("/webvpn/login")
                return
            STATS.inc("webvpn_jwxt_get")
            if cookies.get("jwxt_l2") == "ok":
                self._redirect("/home")
                return
            self._serve_layer2(qs)
            return

        self._send_html(
            render_page("404 未找到", "教务直通车模拟教务服务", "<div class='card'><p>路径不存在</p><a class='btn' href='/'>返回首页</a></div>"),
            status=HTTPStatus.NOT_FOUND,
        )

    def do_POST(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        STATS.record_request(path, "POST", dict(self.headers.items()))
        form = self._parse_form()

        if path == "/__reset":
            STATS.reset()
            self._send_json({"ok": True})
            return

        if path == "/webvpn/login":
            STATS.inc("webvpn_l1_post")
            user = form.get("username", "")
            pw = form.get("password", "")
            if user == VALID_L1_USER and pw == VALID_L1_PASS:
                STATS.inc("layer1_success")
                self._redirect("/webvpn", set_cookies=["jwxt_l1=ok; Path=/; HttpOnly"])
            else:
                self._redirect("/webvpn/login?error=1")
            return

        if path == "/layer1":
            STATS.inc("layer1_post")
            user = form.get("username", "")
            pw = form.get("password", "")
            if user == VALID_L1_USER and pw == VALID_L1_PASS:
                STATS.inc("layer1_success")
                self._redirect("/layer2", set_cookies=["jwxt_l1=ok; Path=/; HttpOnly"])
            else:
                self._redirect("/layer1?error=1")
            return

        if path == "/layer2":
            STATS.inc("layer2_post")
            user = form.get("userid", "")
            pw = form.get("passwd", "")
            if user == VALID_L2_USER and pw == VALID_L2_PASS:
                STATS.inc("layer2_success")
                self._redirect("/home", set_cookies=["jwxt_l2=ok; Path=/; HttpOnly"])
            else:
                self._redirect("/layer2?error=1")
            return

        if path == "/api/spa/layer1":
            STATS.inc("spa_l1_post")
            ok = form.get("user") == VALID_L1_USER and form.get("pass") == VALID_L1_PASS
            self._send_json({"ok": ok}, status=200 if ok else 401)
            return

        if path == "/api/spa/layer2":
            STATS.inc("spa_l2_post")
            ok = form.get("user") == VALID_L2_USER and form.get("pass") == VALID_L2_PASS
            self._send_json({"ok": ok}, status=200 if ok else 401)
            return

        if path == "/api/react-like":
            STATS.inc("react_post")
            self._send_json(
                {
                    "ok": form.get("username") == VALID_L1_USER
                    and form.get("password") == VALID_L1_PASS
                    and form.get("trackerTriggered") == "true"
                }
            )
            return

        if path == "/api/vue-like":
            STATS.inc("vue_post")
            self._send_json(
                {
                    "ok": form.get("account") == VALID_L1_USER
                    and form.get("secret") == VALID_L1_PASS
                    and form.get("inputEvents") != "0"
                }
            )
            return

        if path == "/pure-password":
            STATS.inc("pure_pw_post")
            if form.get("pin") == VALID_L1_PASS:
                self._redirect("/pure-password?ok=1")
            else:
                self._redirect("/pure-password?error=1")
            return

        if path == "/custom-selector":
            STATS.inc("custom_selector_post")
            if form.get("real_user") == VALID_L1_USER and form.get("real_pass") == VALID_L1_PASS:
                self._send_html(
                    render_page("自定义选择器通过", "Custom Selector", "<div class='card'><div class='alert-ok' id='custom-ok'>已使用真实输入框登录成功！</div></div>")
                )
            else:
                self._send_html(
                    render_page("自定义选择器失败", "Custom Selector", "<div class='card'><div class='alert-err'>误填了诱饵框或凭据错误。</div></div>"),
                    status=401,
                )
            return

        if path == "/change-password-trap":
            STATS.inc("change_pw_post")
            self._send_html(
                render_page("修改密码陷阱被触发", "Should NOT happen", "<div class='card'><div class='alert-err'>自动登录不应提交修改密码表单！</div></div>")
            )
            return

        if path == "/slow-submit":
            STATS.inc("slow_submit_post")
            self._send_json({"ok": form.get("password") == VALID_L1_PASS})
            return

        if path == "/manual-match":
            STATS.inc("manual_match_post")
            if form.get("password") == VALID_L1_PASS:
                self._send_html(
                    render_page("按钮文本匹配成功", "Manual Match", "<div class='card'><div class='alert-ok' id='manual-ok'>已成功匹配非标准按钮并提交！</div></div>")
                )
            else:
                self._send_html(
                    render_page("失败", "Manual Match", "<div class='card'><div class='alert-err'>密码错误</div></div>"),
                    status=401,
                )
            return

        if path == "/form-fallback":
            STATS.inc("form_fallback_post")
            self._send_html(
                render_page("表单回退提交成功", "Form Fallback", "<div class='card'><div class='alert-ok' id='form-fallback-ok'>无按钮表单已通过 requestSubmit 提交！</div></div>")
            )
            return

        if path == "/enter-fallback":
            STATS.inc("enter_fallback_post")
            self._send_json({"ok": form.get("password") == VALID_L1_PASS})
            return

        self._send_json({"error": "unknown endpoint"}, status=HTTPStatus.NOT_FOUND)

    def _serve_layer1(self, qs: dict[str, list[str]]) -> None:
        alert = ""
        if "error" in qs:
            alert = "<div class='alert-err'>网关账号或密码错误，请重试。</div>"
        elif "expired" in qs:
            alert = "<div class='alert-warn'>会话已过期，请重新登录。</div>"
        elif "logout" in qs:
            alert = "<div class='alert-ok'>您已安全退出教务系统。</div>"

        body = f"""
        <div class="card">
          <span class="badge">第 1 层 · 校园网统一认证网关 (CAS)</span>
          <h2 style="margin:4px 0 8px;">校园身份认证</h2>
          <p style="margin:0 0 12px;color:#5a6b88;font-size:13px;">测试账号：<code>2024001</code> / <code>pass1</code></p>
          {alert}
          <form method="post" action="/layer1" id="l1-form">
            <label for="l1-user">学号 / 用户名</label>
            <input id="l1-user" name="username" type="text" placeholder="请输入学号或工号" autocomplete="username" />

            <label for="l1-captcha">验证码（诱饵项，自动登录应跳过）</label>
            <div class="captcha-row">
              <input id="l1-captcha" name="verifyCode" type="text" placeholder="请输入图形验证码" maxlength="4" />
              <div class="captcha-img" aria-hidden="true">7K9P</div>
            </div>

            <label for="l1-pass">统一认证密码</label>
            <input id="l1-pass" name="password" type="password" placeholder="请输入网关密码" autocomplete="current-password" />

            <div class="btn-row">
              <button class="btn" type="submit" id="l1-submit">登录网关</button>
              <button class="btn btn-secondary" type="reset">重置</button>
              <a href="#forgot" style="font-size:13px;color:#5a6b88;margin-top:16px;">忘记密码？</a>
            </div>
          </form>
        </div>
        <div class="card">
          <strong>测试场景导航</strong>
          <div class="nav-links">
            <a href="/spa">SPA 动态二层</a>
            <a href="/react-like">React 追踪框</a>
            <a href="/vue-like">Vue 响应式框</a>
            <a href="/pure-password">纯密码层</a>
            <a href="/custom-selector">自定义选择器</a>
            <a href="/change-password-trap">改密陷阱</a>
            <a href="/slow-submit">慢提交</a>
            <a href="/ua-check">UA 检测</a>
            <a href="/dialogs">JS 弹窗</a>
          </div>
        </div>
        """
        self._send_html(render_page("校园网统一认证", "Mock University CAS Gateway · Layer 1", body))

    def _serve_layer2(self, qs: dict[str, list[str]]) -> None:
        alert = ""
        if "error" in qs:
            alert = "<div class='alert-err' id='l2-error'>教务密码错误！连续错误将锁定账号。</div>"
        body = f"""
        <div class="card">
          <span class="badge">第 2 层 · 本科教务管理系统</span>
          <h2 style="margin:4px 0 8px;">教务二次认证</h2>
          <p style="margin:0 0 12px;color:#5a6b88;font-size:13px;">测试账号：<code>2024001</code> / <code>pass2</code></p>
          {alert}
          <form method="post" action="/layer2" id="l2-form">
            <label for="l2-user">教务账号</label>
            <input id="l2-user" name="userid" type="text" placeholder="请输入教务学号" />

            <label for="l2-pass">教务密码</label>
            <input id="l2-pass" name="passwd" type="password" placeholder="请输入教务系统密码" />

            <div class="btn-row">
              <input class="btn" type="button" value="登陆教务" id="l2-submit"
                onclick="document.getElementById('l2-form').submit();" />
              <button class="btn btn-secondary" type="button" onclick="alert('请联系教务处')">帮助</button>
            </div>
          </form>
        </div>
        """
        self._send_html(render_page("本科教务管理系统", "Mock University JWXT · Layer 2", body))

    def _serve_home(self, cookies: dict[str, str]) -> None:
        cookie_summary = ", ".join(f"{k}={v}" for k, v in sorted(cookies.items()))
        body = f"""
        <div class="card">
          <div class="alert-ok" id="home-banner">已通过双层认证，欢迎进入教务主页！</div>
          <h2 style="margin:6px 0 4px;">张明远 · 计算机科学与技术 (2024级)</h2>
          <p style="margin:0 0 12px;color:#5a6b88;font-size:13px;">当前 Cookie：<code>{html.escape(cookie_summary)}</code></p>
          <div class="btn-row">
            <a class="btn btn-secondary" href="/logout">退出登录</a>
            <a class="btn btn-secondary" href="/cookie-expired">模拟 Cookie 过期</a>
            <button class="btn" type="button" onclick="alert('成绩查询成功')">测试 Alert</button>
            <button class="btn btn-secondary" type="button" onclick="document.getElementById('confirm-res').textContent = confirm('确认退出选课系统吗？') ? '已确认' : '已取消'">测试 Confirm</button>
          </div>
          <p id="confirm-res" style="font-size:13px;color:#5a6b88;margin:10px 0 0;"></p>
        </div>
        <div class="card">
          <h3 style="margin:0 0 8px;">本学期成绩预览</h3>
          <table>
            <thead><tr><th>课程名称</th><th>学分</th><th>成绩</th><th>绩点</th></tr></thead>
            <tbody>
              <tr><td>数据结构与算法</td><td>4.0</td><td>94</td><td>4.0</td></tr>
              <tr><td>操作系统原理</td><td>3.5</td><td>91</td><td>3.8</td></tr>
              <tr><td>计算机网络</td><td>3.0</td><td>89</td><td>3.7</td></tr>
              <tr><td>线性代数</td><td>3.0</td><td>96</td><td>4.0</td></tr>
            </tbody>
          </table>
        </div>
        """
        self._send_html(render_page("教务主页 · 教务直通车", "Mock University Academic Portal", body))

    def _serve_spa(self) -> None:
        body = """
        <div class="card" id="spa-stage">
          <span class="badge">SPA 同页双层认证 (350ms 动态弹窗)</span>
          <h2 style="margin:4px 0 8px;">第 1 层 · 门户登录</h2>
          <div id="spa-msg"></div>
          <div id="spa-l1-box">
            <label for="spa-u1">学号</label>
            <input id="spa-u1" type="text" placeholder="学号" />
            <label for="spa-p1">网关密码</label>
            <input id="spa-p1" type="password" placeholder="密码" />
            <button class="btn" type="button" id="spa-b1">进入</button>
          </div>
          <div id="spa-home" style="display:none;" class="alert-ok">SPA 双层认证完成！已进入工作台。</div>
        </div>
        <div id="spa-modal-root"></div>
        <script>
          document.getElementById('spa-b1').addEventListener('click', async function () {
            var u = document.getElementById('spa-u1').value;
            var p = document.getElementById('spa-p1').value;
            var res = await fetch('/api/spa/layer1', {
              method: 'POST',
              headers: {'Content-Type': 'application/json'},
              body: JSON.stringify({user: u, pass: p})
            });
            var data = await res.json();
            if (!data.ok) {
              document.getElementById('spa-msg').innerHTML = '<div class="alert-err">第1层失败</div>';
              return;
            }
            document.getElementById('spa-l1-box').style.display = 'none';
            document.getElementById('spa-msg').innerHTML = '<div class="alert-ok">第1层成功，正在拉起教务弹窗...</div>';
            // Dynamically mount Layer 2 modal after 350ms (inside the 1000ms debounce window!).
            setTimeout(function () {
              var root = document.getElementById('spa-modal-root');
              root.innerHTML =
                '<div class="modal-backdrop" role="dialog" aria-modal="true" id="spa-l2-modal">' +
                  '<div class="card">' +
                    '<span class="badge">第 2 层 · 动态弹窗认证</span>' +
                    '<div id="spa-l2-msg"></div>' +
                    '<label for="spa-u2">教务账号</label>' +
                    '<input id="spa-u2" type="text" placeholder="教务账号" />' +
                    '<label for="spa-p2">教务密码</label>' +
                    '<input id="spa-p2" type="password" placeholder="教务密码" />' +
                    '<button class="btn" type="button" id="spa-b2">登录</button>' +
                  '</div>' +
                '</div>';
              document.getElementById('spa-b2').addEventListener('click', async function () {
                var u2 = document.getElementById('spa-u2').value;
                var p2 = document.getElementById('spa-p2').value;
                var r2 = await fetch('/api/spa/layer2', {
                  method: 'POST',
                  headers: {'Content-Type': 'application/json'},
                  body: JSON.stringify({user: u2, pass: p2})
                });
                var d2 = await r2.json();
                if (d2.ok) {
                  root.innerHTML = '';
                  document.getElementById('spa-msg').innerHTML = '';
                  document.getElementById('spa-home').style.display = 'block';
                } else {
                  document.getElementById('spa-l2-msg').innerHTML = '<div class="alert-err">第2层密码错误</div>';
                }
              });
            }, 350);
          });
        </script>
        """
        self._send_html(render_page("SPA 双层测试", "Dynamic modal after 350ms", body))

    def _serve_react_like(self) -> None:
        body = """
        <div class="card">
          <span class="badge">React 受控输入框陷阱 (_valueTracker + descriptor override)</span>
          <div id="react-status"></div>
          <form id="react-form">
            <label for="r-user">Username</label>
            <input id="r-user" type="text" placeholder="Username" />
            <label for="r-pass">Password</label>
            <input id="r-pass" type="password" placeholder="Password" />
            <button class="btn" type="submit" id="r-submit">Sign in</button>
          </form>
        </div>
        <script>
          (function () {
            var state = { user: '', pass: '', trackerOk: { user: false, pass: false } };
            function attachReactLike(el, key) {
              var nativeDesc = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
              var lastTracked = '';
              el._valueTracker = {
                getValue: function () { return lastTracked; },
                setValue: function (v) { lastTracked = String(v); },
                stopTracking: function () {}
              };
              // Override instance setter just like React does (direct el.value = x won't trigger onChange!).
              Object.defineProperty(el, 'value', {
                configurable: true,
                get: function () { return nativeDesc.get.call(this); },
                set: function (v) {
                  lastTracked = String(v);
                  nativeDesc.set.call(this, v);
                }
              });
              el.addEventListener('input', function () {
                var cur = nativeDesc.get.call(el);
                if (cur !== lastTracked) {
                  state.trackerOk[key] = true;
                  lastTracked = cur;
                  state[key] = cur;
                }
              });
            }
            attachReactLike(document.getElementById('r-user'), 'user');
            attachReactLike(document.getElementById('r-pass'), 'pass');
            document.getElementById('react-form').addEventListener('submit', async function (e) {
              e.preventDefault();
              var trackerTriggered = state.trackerOk.user && state.trackerOk.pass;
              var res = await fetch('/api/react-like', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({
                  username: state.user,
                  password: state.pass,
                  trackerTriggered: String(trackerTriggered)
                })
              });
              var data = await res.json();
              document.getElementById('react-status').innerHTML = data.ok
                ? '<div class="alert-ok" id="react-ok">React _valueTracker 校验通过！</div>'
                : '<div class="alert-err" id="react-err">失败: ' + JSON.stringify({state: state}) + '</div>';
            });
          })();
        </script>
        """
        self._send_html(render_page("React 受控表单测试", "Simulated React 18 _valueTracker", body))

    def _serve_vue_like(self) -> None:
        body = """
        <div class="card">
          <span class="badge">Vue 响应式 v-model 模拟</span>
          <div id="vue-status"></div>
          <form id="vue-form">
            <label for="v-user">账号</label>
            <input id="v-user" type="text" />
            <label for="v-pass">密码</label>
            <input id="v-pass" type="password" />
            <button class="btn" type="submit" id="v-submit">登录</button>
          </form>
        </div>
        <script>
          (function () {
            var model = { account: '', secret: '', inputEvents: 0, changeEvents: 0, blurEvents: 0 };
            var u = document.getElementById('v-user');
            var p = document.getElementById('v-pass');
            ['input', 'change', 'blur'].forEach(function (evt) {
              u.addEventListener(evt, function () {
                if (evt === 'input') { model.account = u.value; model.inputEvents++; }
                if (evt === 'change') { model.changeEvents++; }
                if (evt === 'blur') { model.blurEvents++; }
              });
              p.addEventListener(evt, function () {
                if (evt === 'input') { model.secret = p.value; model.inputEvents++; }
                if (evt === 'change') { model.changeEvents++; }
                if (evt === 'blur') { model.blurEvents++; }
              });
            });
            document.getElementById('vue-form').addEventListener('submit', async function (e) {
              e.preventDefault();
              var res = await fetch('/api/vue-like', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({
                  account: model.account,
                  secret: model.secret,
                  inputEvents: String(model.inputEvents)
                })
              });
              var data = await res.json();
              document.getElementById('vue-status').innerHTML = data.ok && model.changeEvents >= 2 && model.blurEvents >= 2
                ? '<div class="alert-ok" id="vue-ok">Vue 事件校验通过！</div>'
                : '<div class="alert-err" id="vue-err">失败: ' + JSON.stringify(model) + '</div>';
            });
          })();
        </script>
        """
        self._send_html(render_page("Vue 响应式测试", "Simulated v-model input/change/blur", body))

    def _serve_pure_password(self) -> None:
        qs = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
        msg = ""
        if "ok" in qs:
            msg = "<div class='alert-ok' id='pure-ok'>纯密码层校验通过！</div>"
        elif "error" in qs:
            msg = "<div class='alert-err'>密码错误</div>"
        body = f"""
        <div class="card">
          <label for="stray-search">站内搜索（不应被填写）</label>
          <input id="stray-search" name="q" type="search" placeholder="搜索课程..." />
        </div>
        <div class="card">
          <span class="badge">纯密码验证层</span>
          {msg}
          <form method="post" action="/pure-password">
            <label for="pure-pin">二次访问口令</label>
            <input id="pure-pin" name="pin" type="password" placeholder="请输入口令" />
            <button class="btn" type="submit">确定</button>
          </form>
        </div>
        """
        self._send_html(render_page("纯密码层测试", "No username required", body))

    def _serve_custom_selector(self) -> None:
        body = """
        <div class="card">
          <span class="badge">诱饵表单（应被自定义选择器跳过）</span>
          <form onsubmit="return false;">
            <label for="decoy-user">诱饵账号</label>
            <input id="decoy-user" type="text" />
            <label for="decoy-pass">诱饵密码</label>
            <input id="decoy-pass" type="password" />
            <button class="btn btn-secondary" type="submit" id="decoy-btn">登录</button>
          </form>
        </div>
        <div class="card" id="real-auth-box">
          <span class="badge">真实登录区 (#real-auth-box)</span>
          <form method="post" action="/custom-selector">
            <label for="custom-user">真实账号</label>
            <input id="custom-user" name="real_user" type="text" />
            <label for="custom-pass">真实密码</label>
            <input id="custom-pass" name="real_pass" type="password" />
            <button class="btn" type="button" id="custom-go"
              onclick="this.form.submit();">执行认证</button>
          </form>
        </div>
        """
        self._send_html(render_page("自定义选择器测试", "Bypass decoy password field", body))

    def _serve_change_password_trap(self) -> None:
        body = """
        <div class="card">
          <span class="badge">修改密码陷阱（3 个可见密码框，应安全跳过）</span>
          <form method="post" action="/change-password-trap">
            <label for="old-pw">原密码</label>
            <input id="old-pw" type="password" />
            <label for="new-pw">新密码</label>
            <input id="new-pw" type="password" />
            <label for="confirm-pw">确认新密码</label>
            <input id="confirm-pw" type="password" />
            <button class="btn" type="submit">提交修改</button>
          </form>
        </div>
        """
        self._send_html(render_page("修改密码陷阱", "Should be skipped automatically", body))

    def _serve_slow_submit(self) -> None:
        body = """
        <div class="card">
          <span class="badge">慢提交测试 (800ms 延迟 + 期间 DOM 变更)</span>
          <div id="slow-status"></div>
          <div id="slow-spinner"></div>
          <form id="slow-form">
            <label for="s-user">账号</label>
            <input id="s-user" type="text" />
            <label for="s-pass">密码</label>
            <input id="s-pass" type="password" />
            <button class="btn" type="submit" id="s-btn">登录</button>
          </form>
        </div>
        <script>
          var submitCount = 0;
          document.getElementById('slow-form').addEventListener('submit', function (e) {
            e.preventDefault();
            submitCount++;
            var pwVal = document.getElementById('s-pass').value;
            var spinner = document.getElementById('slow-spinner');
            spinner.textContent = '正在提交第 ' + submitCount + ' 次...';
            // Trigger repeated DOM mutations during the 800ms wait.
            var ticks = 0;
            var iv = setInterval(function () {
              ticks++;
              spinner.setAttribute('data-tick', String(ticks));
              spinner.textContent = '处理中 (' + ticks + ')...';
              if (ticks >= 4) clearInterval(iv);
            }, 150);
            setTimeout(async function () {
              var res = await fetch('/slow-submit', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'password=' + encodeURIComponent(pwVal)
              });
              var data = await res.json();
              document.getElementById('slow-form').style.display = 'none';
              spinner.textContent = '';
              document.getElementById('slow-status').innerHTML = data.ok
                ? '<div class="alert-ok" id="slow-ok">慢提交完成！总提交次数：' + submitCount + '</div>'
                : '<div class="alert-err">提交失败</div>';
            }, 800);
          });
        </script>
        """
        self._send_html(render_page("慢提交防重入测试", "800ms delay with DOM mutations", body))

    def _serve_manual_match(self, qs: dict[str, list[str]]) -> None:
        label = qs.get("label", ["进入"])[0]
        body = f"""
        <div class="card">
          <span class="badge">自定义可点击元素匹配</span>
          <form method="post" action="/manual-match" id="manual-form">
            <label for="m-user">学号</label>
            <input id="m-user" name="username" type="text" />
            <label for="m-pass">密码</label>
            <input id="m-pass" name="password" type="password" />
            <div class="btn-row">
              <a class="btn btn-secondary" href="#cancel" onclick="return false;">取消</a>
              <a class="btn" role="button" id="manual-go" href="javascript:void(0)"
                onclick="document.getElementById('manual-form').submit();">{html.escape(label)}</a>
            </div>
          </form>
        </div>
        """
        self._send_html(render_page("按钮文本匹配", "Non-button clickable login trigger", body))

    def _serve_form_fallback(self) -> None:
        body = """
        <div class="card">
          <span class="badge">无按钮表单回退 (requestSubmit)</span>
          <form method="post" action="/form-fallback" id="nobtn-form">
            <label for="f-user">账号</label>
            <input id="f-user" name="username" type="text" />
            <label for="f-pass">密码</label>
            <input id="f-pass" name="password" type="password" />
          </form>
        </div>
        """
        self._send_html(render_page("无按钮表单", "Fallback form.requestSubmit()", body))

    def _serve_enter_fallback(self) -> None:
        body = """
        <div class="card">
          <span class="badge">无 Form 无按钮 Enter 回退</span>
          <div id="enter-status"></div>
          <label for="e-user">账号</label>
          <input id="e-user" type="text" />
          <label for="e-pass">密码</label>
          <input id="e-pass" type="password" />
        </div>
        <script>
          document.getElementById('e-pass').addEventListener('keydown', async function (e) {
            if (e.key === 'Enter' || e.keyCode === 13) {
              var res = await fetch('/enter-fallback', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'password=' + encodeURIComponent(e.target.value)
              });
              var data = await res.json();
              document.getElementById('enter-status').innerHTML = data.ok
                ? '<div class="alert-ok" id="enter-ok">Enter 键回退提交成功！</div>'
                : '<div class="alert-err">密码错误</div>';
            }
          });
        </script>
        """
        self._send_html(render_page("Enter 回退测试", "Div-only input Enter dispatch", body))

    def _serve_ua_check(self) -> None:
        server_ua = self.headers.get("User-Agent", "")
        has_wv = "; wv" in server_ua.lower() or ";wv" in server_ua.lower()
        status_cls = "alert-err" if has_wv else "alert-ok"
        status_txt = "检测到 '; wv' 标识（未净化）" if has_wv else "未检测到 '; wv'（User-Agent 已净化）"
        body = f"""
        <div class="card">
          <span class="badge">User-Agent 检测</span>
          <div class="{status_cls}" id="ua-status">{status_txt}</div>
          <label>服务端收到 HTTP User-Agent</label>
          <pre id="server-ua">{html.escape(server_ua)}</pre>
          <label>客户端 navigator.userAgent</label>
          <pre id="client-ua">loading...</pre>
        </div>
        <script>
          document.getElementById('client-ua').textContent = navigator.userAgent;
        </script>
        """
        self._send_html(render_page("UA 检测页", "Verify WebView '; wv' removal", body))

    def _serve_dialogs(self) -> None:
        body = """
        <div class="card">
          <span class="badge">JS 对话框测试</span>
          <p>点击按钮验证原生 Material 3 弹窗适配：</p>
          <div class="btn-row">
            <button class="btn" type="button" id="btn-alert" onclick="alert('成绩查询成功')">触发 Alert</button>
            <button class="btn btn-secondary" type="button" id="btn-confirm"
              onclick="document.getElementById('dialog-result').textContent = confirm('确认退出选课系统吗？') ? '用户点击了确定' : '用户点击了取消'">触发 Confirm</button>
          </div>
          <p id="dialog-result" style="margin-top:14px;color:#146c43;font-weight:600;"></p>
        </div>
        """
        self._send_html(render_page("JS 弹窗测试", "window.alert / window.confirm", body))

    def _serve_webvpn_login(self, qs: dict[str, list[str]]) -> None:
        alert = "<div class='alert-err'>WebVPN 账号或密码错误</div>" if "error" in qs else ""
        body = f"""
        <div class="card">
          <span class="badge">WebVPN 认证入口</span>
          <h2 style="margin:4px 0 8px;">🔒 WEBVPN 登录</h2>
          {alert}
          <form method="post" action="/webvpn/login" id="vpn-login-form">
            <label for="vpn-user">学号 / 工号</label>
            <input id="vpn-user" name="username" type="text" placeholder="请输入学号" />
            <label for="vpn-pass">密码</label>
            <input id="vpn-pass" name="password" type="password" placeholder="请输入密码" />
            <button class="btn" type="submit">登录</button>
          </form>
        </div>
        """
        self._send_html(render_page("WebVPN 登录", "Mock Campus WebVPN Gateway", body))

    def _serve_webvpn_dashboard(self, qs: dict[str, list[str]]) -> None:
        popup = (qs.get("popup") or [""])[0]
        mode = (qs.get("mode") or [""])[0]
        body_cls = ""
        popup_html = ""
        cards_style = ""
        delayed_script = ""

        if popup == "immediate":
            body_cls = "modal-open"
            popup_html = """
            <div class="modal-backdrop"></div>
            <div class="modal show" role="dialog" aria-modal="true" id="qr-modal" style="position:fixed;inset:0;z-index:1050;display:flex;align-items:center;justify-content:center;">
              <div class="card" style="max-width:380px;">
                <div style="display:flex;justify-content:space-between;align-items:center;">
                  <h3 style="margin:0;">关注微信公众号</h3>
                  <button type="button" class="close" data-dismiss="modal" aria-label="Close" onclick="document.getElementById('qr-modal').style.display='none';document.querySelectorAll('.modal-backdrop').forEach(e=>e.remove());document.body.classList.remove('modal-open');">×</button>
                </div>
                <p style="font-size:13px;color:#5a6b88;">扫码关注微信公众号，下次用微信获取动态密码。</p>
                <p style="font-size:13px;color:#b42318;">注意：这是您的专属二维码，转发给其他人将导致您的密码泄露！</p>
                <div style="text-align:center;margin:12px 0;padding:18px;border:1px solid #d8e1ee;">[QR CODE]</div>
                <div style="text-align:right;">
                  <button type="button" class="btn" data-dismiss="modal" onclick="document.getElementById('qr-modal').style.display='none';document.querySelectorAll('.modal-backdrop').forEach(e=>e.remove());document.body.classList.remove('modal-open');">关闭</button>
                </div>
              </div>
            </div>
            """
        elif popup == "stubborn":
            body_cls = "modal-open"
            popup_html = """
            <div class="modal-backdrop"></div>
            <div class="modal show" role="dialog" aria-modal="true" id="qr-modal" style="position:fixed;inset:0;z-index:1050;display:flex;align-items:center;justify-content:center;">
              <div class="card" style="max-width:380px;">
                <div style="display:flex;justify-content:space-between;align-items:center;">
                  <h3 style="margin:0;">关注微信公众号</h3>
                  <button type="button" class="close" data-dismiss="modal" onclick="/* broken handler */">×</button>
                </div>
                <p style="font-size:13px;color:#5a6b88;">扫码关注微信公众号，下次用微信获取动态密码。</p>
                <p style="font-size:13px;color:#b42318;">注意：这是您的专属二维码，转发给其他人将导致您的密码泄露！</p>
                <div style="text-align:right;">
                  <button type="button" class="btn" onclick="/* broken handler */">关闭</button>
                </div>
              </div>
            </div>
            """
        elif popup == "delayed":
            cards_style = "display:none;"
            delayed_script = """
            <script>
              setTimeout(function () {
                var bd = document.createElement('div');
                bd.className = 'modal-backdrop';
                document.body.appendChild(bd);
                document.body.classList.add('modal-open');
                var m = document.createElement('div');
                m.className = 'modal show';
                m.id = 'qr-modal';
                m.setAttribute('role', 'dialog');
                m.setAttribute('aria-modal', 'true');
                m.style.cssText = 'position:fixed;inset:0;z-index:1050;display:flex;align-items:center;justify-content:center;';
                m.innerHTML = '<div class="card" style="max-width:380px;">' +
                  '<h3>关注微信公众号</h3>' +
                  '<p>扫码关注微信公众号，下次用微信获取动态密码。</p>' +
                  '<button type="button" class="btn" data-dismiss="modal" onclick="this.closest(\\'#qr-modal\\').remove();document.querySelectorAll(\\'.modal-backdrop\\').forEach(e=>e.remove());document.body.classList.remove(\\'modal-open\\');">关闭</button>' +
                  '</div>';
                document.body.appendChild(m);
              }, 400);
              setTimeout(function () {
                var c = document.getElementById('vpn-cards');
                if (c) c.style.display = 'block';
              }, 850);
            </script>
            """
        elif popup == "guards":
            popup_html = """
            <div class="modal show" role="dialog" aria-modal="true" id="notice-modal" style="position:fixed;top:10px;left:10px;z-index:1050;width:300px;">
              <div class="card">
                <h3>系统维护通知</h3>
                <p>本周日凌晨 2:00 进行例行维护，请提前保存选课数据。</p>
                <button type="button" class="btn">关闭</button>
              </div>
            </div>
            <div class="modal show" role="dialog" aria-modal="true" id="pw-guard-modal" style="position:fixed;bottom:10px;right:10px;z-index:1060;width:320px;">
              <div class="card">
                <h3>关注微信公众号并输入密码</h3>
                <p>绑定微信前请验证密码：</p>
                <input type="password" id="guard-pw" placeholder="输入密码" />
                <button type="button" class="btn">关闭</button>
              </div>
            </div>
            """

        if mode == "wengine_div":
            cards_html = """
            <div id="vpn-cards">
              <div class="block-group__item" id="jwxt-outer">
                <div class="vpn-content-block-panel" id="jwxt-inner" style="padding:12px;border:1px solid #d8e1ee;border-radius:8px;margin-bottom:10px;cursor:pointer;">
                  <div class="vpn-content-block-panel__content">
                    <p class="vpn-content-block-panel__title" style="margin:0;font-weight:600;">新教务系统-师生端</p>
                    <p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">192.168.106.142</p>
                  </div>
                </div>
              </div>
            </div>
            <script>
              document.getElementById('jwxt-inner').addEventListener('click', function () {
                window.open('/webvpn/jwxt', '_blank');
              });
            </script>
            """
        elif mode == "delayed_data_url":
            cards_html = """
            <div id="vpn-cards"></div>
            <script>
              setTimeout(function () {
                var root = document.getElementById('vpn-cards');
                root.innerHTML =
                  '<div class="vpn-content-block-panel" id="decoy-card" data-url="http://192.168.106.142/" style="padding:12px;border:1px solid #d8e1ee;border-radius:8px;margin-bottom:10px;">' +
                    '<p style="margin:0;font-weight:600;">实验室安全考试系统</p>' +
                    '<p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">192.168.106.87</p>' +
                  '</div>' +
                  '<div class="vpn-content-block-panel" id="jwxt-data-card" data-url="/webvpn/jwxt" style="padding:12px;border:1px solid #d8e1ee;border-radius:8px;margin-bottom:10px;">' +
                    '<div class="vpn-content-block-panel__content">' +
                      '<p class="vpn-content-block-panel__title" style="margin:0;font-weight:600;">新教务系统－师生端</p>' +
                      '<p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">192.168.106.142</p>' +
                    '</div>' +
                  '</div>';
              }, 450);
            </script>
            """
        else:
            cards_html = f"""
            <div id="vpn-cards" style="{cards_style}">
              <div class="vpn-content-block-panel" style="padding:12px;border:1px solid #d8e1ee;border-radius:8px;margin-bottom:10px;cursor:pointer;" onclick="window.location='/404-lab'">
                <p style="margin:0;font-weight:600;">实验室安全考试系统</p>
                <p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">192.168.106.87</p>
              </div>
              <a class="vpn-content-block-panel block-group__item" data-portal="jwxt-main" href="/webvpn/jwxt" target="_blank" style="display:block;padding:12px;border:1px solid #d8e1ee;border-radius:8px;text-decoration:none;color:inherit;margin-bottom:10px;">
                <p style="margin:0;font-weight:600;">新教务系统-师生端</p>
                <p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">192.168.106.142</p>
              </a>
              <div class="vpn-content-block-panel" style="padding:12px;border:1px solid #d8e1ee;border-radius:8px;">
                <p style="margin:0;font-weight:600;">中国知网</p>
                <p style="margin:2px 0 0;color:#5a6b88;font-size:12px;">www.cnki.net</p>
              </div>
            </div>
            """

        body = f"""
        <div class="card">
          <div class="alert-ok">登录成功</div>
          <h2 style="margin:6px 0 12px;">教师用系统</h2>
          {cards_html}
        </div>
        {popup_html}
        {delayed_script}
        """
        raw = render_page("WEBVPN 资源门户", "Mock Campus WebVPN Portal", body)
        if body_cls:
            raw = raw.replace(b"<body>", f'<body class="{body_cls}">'.encode("utf-8"), 1)
        self._send_html(raw)


def main() -> None:
    parser = argparse.ArgumentParser(description="Mock multi-layer JWXT campus portal server")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--http-port", type=int, default=18080)
    parser.add_argument("--https-port", type=int, default=18443)
    parser.add_argument("--cert", type=Path, default=CERT_FILE)
    parser.add_argument("--key", type=Path, default=KEY_FILE)
    parser.add_argument("--quiet", action="store_true")
    args = parser.parse_args()

    if args.quiet:
        os.environ["JWXT_MOCK_QUIET"] = "1"

    ensure_self_signed_cert(args.cert, args.key)

    http_server = ThreadingHTTPServer((args.host, args.http_port), MockJwxtHandler)
    https_server = ThreadingHTTPServer((args.host, args.https_port), MockJwxtHandler)

    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(certfile=str(args.cert), keyfile=str(args.key))
    https_server.socket = ctx.wrap_socket(https_server.socket, server_side=True)

    t_http = threading.Thread(target=http_server.serve_forever, daemon=True)
    t_https = threading.Thread(target=https_server.serve_forever, daemon=True)
    t_http.start()
    t_https.start()

    print(
        f"Mock JWXT server listening: HTTP http://{args.host}:{args.http_port} | HTTPS https://{args.host}:{args.https_port}",
        flush=True,
    )
    try:
        t_http.join()
    except KeyboardInterrupt:
        print("\nShutting down mock JWXT server...", flush=True)
    finally:
        http_server.shutdown()
        https_server.shutdown()


if __name__ == "__main__":
    main()
