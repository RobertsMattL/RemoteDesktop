# Remote Desktop

Control your Mac from an Android phone over your local network. The Mac runs a lightweight Python server that streams the screen as MJPEG and accepts mouse/keyboard input over WebSocket. The Android app renders the stream and translates touch gestures into remote input events.

---

## Architecture

```
┌─────────────────────────────────┐        ┌──────────────────────────────────┐
│          Mac (server)           │        │        Android (client)           │
│                                 │        │                                   │
│  mss  ──► JPEG frames           │  HTTP  │  MjpegStreamDecoder               │
│           multipart stream ─────┼───────►│  ──► RemoteDesktopView (Canvas)   │
│                                 │        │                                   │
│  pyautogui ◄── input events     │   WS   │  touch gestures                   │
│           WebSocket ◄───────────┼────────│  ──► WebSocketManager             │
│                                 │        │                                   │
└─────────────────────────────────┘        └──────────────────────────────────┘
```

| Layer | Tech | Notes |
|---|---|---|
| Screen capture | [mss](https://github.com/BoboTiG/python-mss) | Captures primary display, scales to max 1920×1080 |
| Video stream | MJPEG over HTTP (`/stream`) | JPEG quality and frame rate are tunable |
| Input control | WebSocket (`/ws`) | PIN-authenticated; accepts mouse, keyboard, scroll events |
| Android renderer | `Canvas` + `BitmapFactory` | Aspect-ratio-preserving scale-to-fit |
| Android networking | [OkHttp 4](https://square.github.io/okhttp/) | Handles both WebSocket and MJPEG stream |

---

## Quick Start

### 1 — Start the Mac server

```bash
cd server
./start.sh
```

The script creates a Python venv on first run, installs dependencies, and launches the server. The console prints your local IP, port, and PIN:

```
============================================================
  RemoteDesktop Server
============================================================
  Local IP : 192.168.1.42
  Port     : 8080
  PIN      : 1234

  Enter this in the Android app:
    Host: 192.168.1.42   Port: 8080   PIN: 1234
============================================================
```

#### macOS permissions

The first time you run the server, macOS will prompt for:

- **Screen Recording** — needed by `mss` to capture the display
- **Accessibility** — needed by `pyautogui` to move the mouse and press keys

Grant both in **System Settings → Privacy & Security**. If you forget, the server will either fail silently or capture a black frame.

#### Environment variables

| Variable | Default | Description |
|---|---|---|
| `PIN` | `1234` | PIN the Android app must send to authenticate |
| `PORT` | `8080` | TCP port to listen on |
| `FRAME_RATE` | `20` | Target frames per second sent to the client |
| `QUALITY` | `60` | JPEG quality (1–95). Higher = sharper but more bandwidth |

```bash
# Example: high quality, custom PIN
PIN=9876 QUALITY=80 FRAME_RATE=30 ./start.sh
```

---

### 2 — Install the Android app

#### Requirements

- Android Studio Hedgehog (2023.1) or newer
- Android SDK 34
- Device running Android 7.0+ (API 24) or an emulator

#### Build & run

1. Open Android Studio → **Open** → select the `android/` folder
2. Let Gradle sync complete
3. Plug in your phone (or start an emulator)
4. Click **Run ▶**

#### Command-line build

```bash
cd android
./gradlew installDebug
adb shell am start -n com.remotedesktop/.MainActivity
```

---

### 3 — Connect

1. Make sure your Mac and Android device are on the **same WiFi network**
2. Open the app, enter the **Host**, **Port**, and **PIN** shown by the server
3. Tap **Connect**

The app switches to landscape, goes full-screen, and begins rendering the remote desktop.

> **Debugging over USB (no WiFi needed)**
> ```bash
> adb reverse tcp:8080 tcp:8080
> ```
> Then use `127.0.0.1` as the host in the app. ADB tunnels the connection through the USB cable.

---

## Gesture Reference

| Gesture | Remote action |
|---|---|
| Single tap | Left click |
| Double tap | Double click |
| Long press | Right click |
| One-finger drag | Click-and-drag |
| Two-finger swipe | Scroll wheel |
| Pinch in / out | Ctrl+Scroll (zoom) |

### Toolbar (top-right overlay)

| Button | Action |
|---|---|
| ✏️ Keyboard | Opens the soft keyboard for typing text |
| ▲ Scroll Up | Sends 5 scroll-up clicks |
| ▼ Scroll Down | Sends 5 scroll-down clicks |
| ✕ Disconnect | Confirms and closes the session |

The toolbar can be hidden/shown with the **⋮ FAB** in the bottom-right corner.

---

## Server API

The server exposes three HTTP endpoints:

### `GET /stream?pin=<PIN>`

Returns a `multipart/x-mixed-replace` MJPEG stream. Each part is a JPEG frame of the Mac's primary display, scaled to fit within 1920×1080.

Returns `401 Unauthorized` if the PIN is wrong.

### `GET /ws` (WebSocket)

Accepts JSON messages. The first message must authenticate:

```json
{ "type": "auth", "pin": "1234" }
```

On success the server replies with the remote screen dimensions:

```json
{ "type": "auth_ok", "width": 2560, "height": 1600 }
```

On failure:

```json
{ "type": "auth_fail" }
```

Once authenticated, the client sends input events. Coordinates `x` and `y` are **normalised** (0.0–1.0) relative to the remote screen size.

| `type` | Extra fields | Effect |
|---|---|---|
| `mousemove` | `x`, `y` | Move cursor |
| `mousedown` | `x`, `y`, `button` | Press mouse button |
| `mouseup` | `x`, `y`, `button` | Release mouse button |
| `click` | `x`, `y`, `button` | Single click |
| `doubleclick` | `x`, `y` | Double click |
| `rightclick` | `x`, `y` | Right click |
| `scroll` | `clicks` | Scroll wheel (positive = up) |
| `keypress` | `key` | Press a key (pyautogui key name) |
| `hotkey` | `keys` | Press a key combo, e.g. `["ctrl","c"]` |
| `type` | `text` | Type a string |

### `GET /info`

Returns server metadata:

```json
{ "name": "RemoteDesktop", "version": "1.0" }
```

---

## Project Structure

```
RemoteDesktop/
├── server/
│   ├── server.py            # aiohttp server — capture, stream, WebSocket handler
│   ├── start.sh             # venv bootstrap + launcher
│   └── requirements.txt     # aiohttp, Pillow, mss, pyautogui
│
└── android/
    └── app/src/main/
        ├── java/com/remotedesktop/
        │   ├── MainActivity.kt          # Connection form, persists host/port/PIN
        │   ├── RemoteDesktopActivity.kt # Full-screen session, toolbar, keyboard
        │   ├── RemoteDesktopView.kt     # Canvas renderer + gesture recogniser
        │   ├── WebSocketManager.kt      # OkHttp WebSocket, auth, input senders
        │   └── MjpegStreamDecoder.kt    # Streaming HTTP + JPEG SOI/EOI parser
        ├── res/xml/
        │   └── network_security_config.xml  # Allows cleartext HTTP on LAN
        └── AndroidManifest.xml
```

---

## Requirements

### Server
- macOS (uses `mss` for screen capture and `pyautogui` for input)
- Python 3.9+

### Android app
- Android 7.0+ (API 24)
- Same LAN as the Mac, or USB debugging with `adb reverse`

---

## License

MIT
