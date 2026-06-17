#!/usr/bin/env python3
"""
RemoteDesktop Mac Server
Streams the screen via MJPEG and accepts mouse/keyboard input via WebSocket.
"""

import asyncio
import json
import os
import sys
import io
import socket
import time
from concurrent.futures import ThreadPoolExecutor

import aiohttp
from aiohttp import web
from PIL import Image
import mss
import pyautogui

# ── Configuration ──────────────────────────────────────────────────────────────
PIN          = os.environ.get("REMOTE_DESKTOP_PIN", "1234")
HOST         = "0.0.0.0"
PORT         = int(os.environ.get("PORT", "8080"))
FRAME_RATE   = int(os.environ.get("FRAME_RATE", "20"))
QUALITY      = int(os.environ.get("QUALITY", "60"))
MAX_WIDTH    = 1920
MAX_HEIGHT   = 1080
# ──────────────────────────────────────────────────────────────────────────────

pyautogui.FAILSAFE = False
pyautogui.PAUSE = 0

executor = ThreadPoolExecutor(max_workers=2)


def capture_frame_sync() -> bytes:
    with mss.mss() as sct:
        monitor = sct.monitors[1]          # primary display
        shot = sct.grab(monitor)
        img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")

        w, h = img.size
        scale = min(MAX_WIDTH / w, MAX_HEIGHT / h, 1.0)
        if scale < 1.0:
            img = img.resize((int(w * scale), int(h * scale)), Image.LANCZOS)

        buf = io.BytesIO()
        img.save(buf, format="JPEG", quality=QUALITY, optimize=True)
        return buf.getvalue()


# ── Stream handler ─────────────────────────────────────────────────────────────
async def stream_handler(request: web.Request) -> web.StreamResponse:
    if request.rel_url.query.get("pin", "") != PIN:
        return web.Response(status=401, text="Unauthorized")

    loop = asyncio.get_event_loop()
    interval = 1.0 / FRAME_RATE

    response = web.StreamResponse(headers={
        "Content-Type":  "multipart/x-mixed-replace; boundary=--mjpegframe",
        "Cache-Control": "no-cache",
        "Connection":    "keep-alive",
    })
    await response.prepare(request)

    while True:
        t0 = time.monotonic()
        try:
            frame = await loop.run_in_executor(executor, capture_frame_sync)
            chunk = (
                b"----mjpegframe\r\n"
                b"Content-Type: image/jpeg\r\n\r\n" +
                frame + b"\r\n"
            )
            await response.write(chunk)
        except (ConnectionResetError, asyncio.CancelledError, Exception):
            break

        elapsed = time.monotonic() - t0
        await asyncio.sleep(max(0.0, interval - elapsed))

    return response


# ── WebSocket input handler ───────────────────────────────────────────────────
async def ws_handler(request: web.Request) -> web.WebSocketResponse:
    ws = web.WebSocketResponse(heartbeat=30)
    await ws.prepare(request)

    authenticated = False
    screen_w, screen_h = pyautogui.size()

    async for msg in ws:
        if msg.type == aiohttp.WSMsgType.TEXT:
            try:
                data = json.loads(msg.data)
            except json.JSONDecodeError:
                continue

            kind = data.get("type", "")

            # ── Auth ──────────────────────────────────────────────────────────
            if not authenticated:
                if kind == "auth" and data.get("pin") == PIN:
                    authenticated = True
                    await ws.send_str(json.dumps({
                        "type":   "auth_ok",
                        "width":  screen_w,
                        "height": screen_h,
                    }))
                else:
                    await ws.send_str(json.dumps({"type": "auth_fail"}))
                continue

            # ── Input events ──────────────────────────────────────────────────
            nx = data.get("x", 0.0)   # normalised 0‥1
            ny = data.get("y", 0.0)
            px = int(nx * screen_w)
            py = int(ny * screen_h)

            if kind == "mousemove":
                pyautogui.moveTo(px, py)

            elif kind == "mousedown":
                btn = data.get("button", "left")
                pyautogui.mouseDown(x=px, y=py, button=btn)

            elif kind == "mouseup":
                btn = data.get("button", "left")
                pyautogui.mouseUp(x=px, y=py, button=btn)

            elif kind == "click":
                btn = data.get("button", "left")
                pyautogui.click(x=px, y=py, button=btn)

            elif kind == "doubleclick":
                pyautogui.doubleClick(x=px, y=py)

            elif kind == "rightclick":
                pyautogui.rightClick(x=px, y=py)

            elif kind == "scroll":
                pyautogui.scroll(int(data.get("clicks", 3)))

            elif kind == "keypress":
                key = data.get("key", "")
                if key:
                    pyautogui.press(key)

            elif kind == "hotkey":
                keys = data.get("keys", [])
                if keys:
                    pyautogui.hotkey(*keys)

            elif kind == "type":
                text = data.get("text", "")
                if text:
                    pyautogui.write(text, interval=0.02)

        elif msg.type in (aiohttp.WSMsgType.CLOSE, aiohttp.WSMsgType.ERROR):
            break

    return ws


# ── Info endpoint ─────────────────────────────────────────────────────────────
async def info_handler(request: web.Request) -> web.Response:
    return web.Response(
        content_type="application/json",
        text=json.dumps({"name": "RemoteDesktop", "version": "1.0"}),
    )


# ── App setup ─────────────────────────────────────────────────────────────────
def get_local_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


app = web.Application()
app.router.add_get("/stream", stream_handler)
app.router.add_get("/ws",     ws_handler)
app.router.add_get("/info",   info_handler)


if __name__ == "__main__":
    local_ip = get_local_ip()
    print("=" * 60)
    print("  RemoteDesktop Server")
    print("=" * 60)
    print(f"  Local IP : {local_ip}")
    print(f"  Port     : {PORT}")
    print(f"  PIN      : {PIN}")
    print()
    print(f"  Enter this in the Android app:")
    print(f"    Host: {local_ip}   Port: {PORT}   PIN: {PIN}")
    print("=" * 60)
    print()
    print("  Press Ctrl+C to stop.")
    print()

    web.run_app(app, host=HOST, port=PORT, print=lambda *_: None)
