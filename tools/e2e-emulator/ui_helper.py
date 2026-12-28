#!/usr/bin/env python3
"""Deterministic helper for live button-by-button Android emulator click-through.

Wraps `adb` and `/home/antigravity/.local/bin/android` to inspect UI trees,
tap elements by resource-id / text / content-desc, capture screenshots, and
query the mock JWXT server `/__stats` endpoint.
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID_BIN = "/home/antigravity/.local/bin/android"
SCREENSHOT_DIR = Path(
    "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/"
    "09ec5419-bfa5-4306-bfae-09ca5fc49098/scratch/screenshots"
)
MOCK_HTTP = "http://127.0.0.1:18080"
MOCK_HTTPS = "https://127.0.0.1:18443"
PKG = "com.jwxt.express"


def run(cmd: list[str], check: bool = True) -> str:
    proc = subprocess.run(cmd, text=True, capture_output=True)
    if check and proc.returncode != 0:
        raise RuntimeError(
            f"Command failed ({proc.returncode}): {' '.join(cmd)}\n"
            f"STDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )
    return proc.stdout


def adb(*args: str, check: bool = True) -> str:
    return run(["adb", *args], check=check)


def dump_xml() -> ET.Element:
    adb("shell", "uiautomator", "dump", "/sdcard/window_dump.xml")
    xml_text = adb("shell", "cat", "/sdcard/window_dump.xml")
    return ET.fromstring(xml_text)


def parse_bounds(bounds: str) -> tuple[int, int, int, int]:
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
    if not m:
        raise ValueError(f"Invalid bounds: {bounds}")
    return int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4))


def find_nodes(
    root: ET.Element,
    *,
    res_id: str | None = None,
    text: str | None = None,
    text_contains: str | None = None,
    desc: str | None = None,
    desc_contains: str | None = None,
) -> list[dict[str, object]]:
    matches: list[dict[str, object]] = []
    for node in root.iter("node"):
        rid = node.attrib.get("resource-id", "")
        txt = node.attrib.get("text", "")
        cd = node.attrib.get("content-desc", "")
        if res_id is not None and rid != res_id:
            continue
        if text is not None and txt != text:
            continue
        if text_contains is not None and text_contains not in txt:
            continue
        if desc is not None and cd != desc:
            continue
        if desc_contains is not None and desc_contains not in cd:
            continue
        bounds = node.attrib.get("bounds", "")
        if bounds:
            x1, y1, x2, y2 = parse_bounds(bounds)
            cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
        else:
            x1 = y1 = x2 = y2 = cx = cy = 0
        matches.append(
            {
                "res_id": rid,
                "text": txt,
                "desc": cd,
                "class": node.attrib.get("class", ""),
                "checked": node.attrib.get("checked", ""),
                "enabled": node.attrib.get("enabled", ""),
                "bounds": bounds,
                "center": (cx, cy),
            }
        )
    return matches


def wait_node(timeout: float = 10.0, **kwargs: str | None) -> dict[str, object]:
    deadline = time.time() + timeout
    last_err = ""
    while time.time() < deadline:
        try:
            root = dump_xml()
            found = find_nodes(root, **kwargs)
            if found:
                return found[0]
        except Exception as exc:  # noqa: BLE001
            last_err = str(exc)
        time.sleep(0.4)
    raise TimeoutError(f"Timed out waiting for node {kwargs}; last_err={last_err}")


def tap(x: int, y: int) -> None:
    adb("shell", "input", "tap", str(x), str(y))


def tap_node(timeout: float = 10.0, **kwargs: str | None) -> dict[str, object]:
    node = wait_node(timeout=timeout, **kwargs)
    cx, cy = node["center"]  # type: ignore[misc]
    tap(cx, cy)
    print(f"TAP {kwargs} @ ({cx},{cy}) -> {node['res_id'] or node['text'] or node['desc']}")
    return node


def input_text(text: str) -> None:
    # Escape characters unsafe for `adb shell input text`.
    escaped = (
        text.replace("\\", "\\\\")
        .replace(" ", "%s")
        .replace("&", "\\&")
        .replace("?", "\\?")
        .replace("=", "\\=")
        .replace("(", "\\(")
        .replace(")", "\\)")
        .replace(";", "\\;")
    )
    adb("shell", "input", "text", escaped)


def keyevent(code: int) -> None:
    adb("shell", "input", "keyevent", str(code))


def screenshot(filename: str) -> Path:
    SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)
    out = SCREENSHOT_DIR / filename
    proc = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True)
    if proc.returncode != 0 or not proc.stdout.startswith(b"\x89PNG"):
        raise RuntimeError(f"Failed to capture screenshot {filename}: rc={proc.returncode}")
    out.write_bytes(proc.stdout)
    print(f"SCREENSHOT {out} ({len(proc.stdout)} bytes)")
    return out


def mock_reset() -> None:
    req = urllib.request.Request(f"{MOCK_HTTP}/__reset", method="POST", data=b"")
    with urllib.request.urlopen(req, timeout=5) as resp:
        resp.read()


def mock_stats() -> dict[str, object]:
    with urllib.request.urlopen(f"{MOCK_HTTP}/__stats", timeout=5) as resp:
        return json.loads(resp.read().decode("utf-8"))


def summarize_nodes() -> None:
    root = dump_xml()
    for n in find_nodes(root):
        if n["res_id"] or n["text"] or n["desc"]:
            print(
                f"  id={n['res_id']!r} text={n['text']!r} desc={n['desc']!r} "
                f"checked={n['checked']} enabled={n['enabled']} bounds={n['bounds']}"
            )


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "dump"
    if cmd == "dump":
        summarize_nodes()
    elif cmd == "stats":
        print(json.dumps(mock_stats(), ensure_ascii=False, indent=2))
    elif cmd == "reset":
        mock_reset()
        print("RESET OK")
    elif cmd == "shot":
        screenshot(sys.argv[2])
    else:
        print(f"Unknown command: {cmd}", file=sys.stderr)
        sys.exit(1)
