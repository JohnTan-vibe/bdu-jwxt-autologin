#!/usr/bin/env python3
"""Fast, conflict-free emulator helper built on `/home/antigravity/.local/bin/android` CLI."""

from __future__ import annotations

import json
import subprocess
import time
import urllib.request
from pathlib import Path

ANDROID_BIN = "/home/antigravity/.local/bin/android"
DEVICE = "emulator-5554"
SCREENSHOT_DIR = Path(
    "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/"
    "09ec5419-bfa5-4306-bfae-09ca5fc49098/scratch/screenshots"
)
MOCK_HTTP = "http://127.0.0.1:18080"
MOCK_HTTPS = "https://127.0.0.1:18443"


def adb(*args: str, check: bool = True) -> str:
    proc = subprocess.run(["adb", "-s", DEVICE, *args], text=True, capture_output=True)
    if check and proc.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed ({proc.returncode}): {proc.stderr or proc.stdout}")
    return proc.stdout


def android(*args: str, check: bool = True) -> str:
    proc = subprocess.run([ANDROID_BIN, *args], text=True, capture_output=True)
    if check and proc.returncode != 0:
        raise RuntimeError(f"android {' '.join(args)} failed ({proc.returncode}): {proc.stdout}\n{proc.stderr}")
    return proc.stdout


def dismiss_anr() -> int:
    count = 0
    for _ in range(5):
        win = adb("shell", "dumpsys", "window", "displays", check=False)
        focus_lines = [l for l in win.splitlines() if "mCurrentFocus=" in l]
        if any("Application Not Responding" in l for l in focus_lines):
            print(f"WARN: Dismissing ANR dialog via Wait (540,1299); focus={focus_lines}")
            adb("shell", "input", "tap", "540", "1299", check=False)
            time.sleep(1.5)
            count += 1
        else:
            break
    return count


def layout_flat(no_idle: bool = True) -> list[dict]:
    args = ["layout", "--device", DEVICE, "--flat"]
    if no_idle:
        args.append("--no-idle")
    out = android(*args)
    windows = json.loads(out)
    items: list[dict] = []
    for win in windows:
        pkg = win.get("package", "")
        for item in win.get("content", []):
            item["_package"] = pkg
            items.append(item)
    return items


def find_items(
    *,
    res_id: str | None = None,
    text: str | None = None,
    text_contains: str | None = None,
    desc: str | None = None,
    pkg: str | None = None,
    no_idle: bool = True,
) -> list[dict]:
    res = []
    for item in layout_flat(no_idle=no_idle):
        if pkg is not None and item.get("_package") != pkg:
            continue
        if res_id is not None and item.get("resource-id") != res_id:
            continue
        if text is not None and item.get("text") != text:
            continue
        if text_contains is not None and text_contains not in (item.get("text") or ""):
            continue
        if desc is not None and item.get("content-desc") != desc:
            continue
        res.append(item)
    return res


def wait_item(timeout: float = 20.0, **kwargs) -> dict:
    deadline = time.time() + timeout
    last_err = ""
    while time.time() < deadline:
        try:
            items = find_items(**kwargs)
            if items:
                return items[0]
        except Exception as exc:  # noqa: BLE001
            last_err = str(exc)
        time.sleep(0.5)
    raise TimeoutError(f"Timed out waiting for {kwargs}; last_err={last_err}")


def tap_id(res_id: str, wait_ms: int = 15000, pause: float = 1.0) -> str:
    out = android(
        "input", "--device", DEVICE, "tap",
        "--wait", str(wait_ms), "--idle-interval", "0", "--idle-timeout", "0",
        f"id={res_id}",
    )
    if pause:
        time.sleep(pause)
    return out


def tap_text(txt: str, wait_ms: int = 15000, pause: float = 1.0) -> str:
    out = android(
        "input", "--device", DEVICE, "tap",
        "--wait", str(wait_ms), "--idle-interval", "0", "--idle-timeout", "0",
        f"txt={txt}",
    )
    if pause:
        time.sleep(pause)
    return out


def set_text_id(res_id: str, value: str, wait_ms: int = 20000, pause: float = 0.6) -> str:
    last_err: Exception | None = None
    for attempt in range(4):
        try:
            out = android(
                "input", "--device", DEVICE, "text",
                "--wait", str(wait_ms), "--idle-interval", "0", "--idle-timeout", "0",
                value, f"id={res_id}",
            )
            if pause:
                time.sleep(pause)
            return out
        except RuntimeError as exc:
            last_err = exc
            if "node_removed" in str(exc) and attempt < 3:
                time.sleep(0.8)
                continue
            raise
    assert last_err is not None
    raise last_err


def hide_ime() -> None:
    ime = adb("shell", "dumpsys", "input_method", check=False)
    if "mInputShown=true" in ime:
        adb("shell", "input", "keyevent", "4", check=False)
        time.sleep(0.8)


def scroll_id(res_id: str, direction: str = "down", pause: float = 0.8) -> None:
    android("input", "--device", DEVICE, "swipe", "--idle-timeout", "500", f"id={res_id}", direction, check=False)
    time.sleep(pause)


def screenshot(filename: str) -> Path:
    SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)
    out = SCREENSHOT_DIR / filename
    proc = subprocess.run(["adb", "-s", DEVICE, "exec-out", "screencap", "-p"], capture_output=True)
    if proc.returncode != 0 or not proc.stdout.startswith(b"\x89PNG") or len(proc.stdout) < 20000:
        raise RuntimeError(f"Bad screenshot {filename}: rc={proc.returncode}, bytes={len(proc.stdout)}")
    out.write_bytes(proc.stdout)
    print(f"SCREENSHOT {out.name} ({len(proc.stdout)} bytes)")
    return out


def mock_reset() -> None:
    req = urllib.request.Request(f"{MOCK_HTTP}/__reset", method="POST", data=b"")
    with urllib.request.urlopen(req, timeout=5) as resp:
        resp.read()


def mock_stats(https: bool = False) -> dict:
    if https:
        import ssl
        ctx = ssl._create_unverified_context()
        with urllib.request.urlopen(f"{MOCK_HTTPS}/__stats", timeout=5, context=ctx) as resp:
            return json.loads(resp.read().decode("utf-8"))
    with urllib.request.urlopen(f"{MOCK_HTTP}/__stats", timeout=5) as resp:
        return json.loads(resp.read().decode("utf-8"))


def dump_summary() -> None:
    for it in layout_flat():
        rid = it.get("resource-id", "")
        txt = it.get("text", "")
        cd = it.get("content-desc", "")
        st = it.get("state", [])
        if rid or txt or cd:
            print(f"  [{it.get('_package')}] id={rid!r} text={txt!r} desc={cd!r} state={st} center={it.get('center')}")
