
# MovieLink — Remote Movie Streaming Platform

**Tagline:** *Stream Your Movies Anywhere.*

MovieLink lets an Android phone stream a locally stored video over the internet to any remote browser (Chrome, Safari, Edge, smart TVs, laptops) via a stateless **Node.js + TypeScript WebSocket/HTTPS Relay Server**. Neither the host phone's private IP nor the full movie file is ever exposed or stored on the relay.

---

## Architecture Overview

1. **Android Host (`app/`)**
   - Uses **Storage Access Framework (`ActivityResultContracts.OpenDocument`)** with persistable read-only URI grants (no broad storage permissions).
   - Opens a persistent outbound **Ktor WebSocket** connection (`wss://<relay>/ws/host`) inside a **Foreground Service** (`MovieLinkForegroundService`, `foregroundServiceType="dataSync"`).
   - Streams only the requested byte slices (`FileChannel.position`) in bounded 128 KB chunks with credit-based flow control (`windowBytes = 2 MB`) and immediate cancellation on seek/disconnect.
2. **Relay Backend (`relay-server/`)**
   - Registers ephemeral unguessable session tokens (`crypto.randomBytes(18).toString('base64url')`).
   - Serves the responsive Stitch-themed HTML5 player at `GET /s/:token`.
   - Proxies `GET /stream/:token` and `HEAD /stream/:token` with RFC 7233 **HTTP 206 Partial Content** (`Accept-Ranges: bytes`, `Content-Range`, `Content-Disposition: inline`), credit-based backpressure, rate limiting, and instant token invalidation (`410 Link Expired`) when the host stops.

---

## 1. Relay Server Setup & Deployment (`relay-server/`)

### Local Run & Tests
```bash
cd relay-server
cp .env.example .env
npm install
npm test
npm start
```

### Public HTTPS Deployment (Fly.io / Railway / Render / Cloud Run / VPS + Nginx/Caddy)
1. Deploy `relay-server/` (using the included `Dockerfile` or `npm run build && npm start`) behind an HTTPS-terminating proxy supporting WebSocket upgrades (`Upgrade: websocket`).
2. Set environment variables:
   - `PORT=8080`
   - `PUBLIC_BASE_URL=https://relay.yourdomain.com`
   - `TRUST_PROXY=true`
   - `HOST_REGISTRATION_KEY=` (optional shared secret matching Android `MOVIELINK_HOST_REGISTRATION_KEY`)
3. Verify `GET https://relay.yourdomain.com/health` returns `{"ok":true,...}`.

---

## 2. Configure the Public Relay URL & Build Android APK

### Option A — Build-time via `.env` (AI Studio Secrets)
1. Copy `.env.example` to `.env` (or configure Secrets in AI Studio):
   ```properties
   MOVIELINK_RELAY_URL=https://relay.yourdomain.com
   MOVIELINK_HOST_REGISTRATION_KEY=none
   ```
2. Build and install the debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### Option B — Runtime in the App
Tap the **Relay Endpoint** bar on the MovieLink Home Screen to enter your deployed `https://...` relay URL (or `http://10.0.2.2:8080` when testing against a local relay from the Android Emulator).

---

## 3. Testing Checklist

- [ ] **SAF Selection & Metadata:** Pick MP4, MOV, and MKV files; verify filename, file size, duration, resolution, and frame thumbnail appear without requesting storage permissions.
- [ ] **Relay Registration:** Tap **Start Server** with a valid deployed relay URL; confirm **Starting Server…** transitions to **Your Server Is Live** with a real `https://<relay>/s/<token>` URL.
- [ ] **Cross-Network Playback:** Keep Phone A on 4G/5G mobile data and open the shared link in Chrome on Phone B or a laptop on Wi-Fi. Confirm immediate playback without downloading the full file.
- [ ] **Seeking & Backpressure:** Scrub across multiple points in a 2+ GB MP4; verify HTTP `206 Partial Content` range responses and stable Android RAM usage.
- [ ] **Background Hosting:** Lock Phone A's screen while streaming; confirm the foreground notification persists and playback continues.
- [ ] **Connection Recovery:** Toggle Airplane Mode briefly on Phone A; confirm browser shows **Connection Lost** and resumes automatically after reconnect.
- [ ] **Session Invalidation:** Tap **Stop Server** (in-app or from notification); confirm browser receives **410 Link Expired** on refresh/stream requests.
=======
# MovieLink

Share a video from your Android phone. Your friend watches it in a web browser from any network, without installing anything.

## Features
- Server and Cloudflare tunnel built into the app
- Watch link that works on Wi-Fi and mobile data
- "Make smaller" option (720p or 480p) for slow upload speeds
- Seeking supported in the browser player

## How to use
1. Install the app and select a video.
2. If asked, choose 720p, 480p or keep the original.
3. Tap **Start Server** and wait for the link.
4. Send the link to your friend and keep the app running.


## Requirements
- 64-bit (arm64) Android phone, Android 7 or newer
- Internet on the host phone: about 2.5 Mbps upload for 720p, 1.2 Mbps for 480p

## Project structure
| Folder | Contents |
|---|---|
| `app/` | Android app (Kotlin and Java) |
| `native/` | Built-in movie server (Go) and cloudflared build notes |
| `relay-server/` | Older standalone Node.js server (not needed by the app) |

## Build
Open the project in Android Studio and build the debug APK. A `debug.keystore` is needed in the project root. See `native/README.md` to rebuild the bundled programs.

## Limitations
- Uses Cloudflare Quick Tunnels, which are meant for testing, with no uptime guarantee. Cloudflare's free service is not intended for video streaming.

- The link changes each time the server starts.
- MP4 with H.264 video and AAC audio works best.
- "Make smaller" requires AAC audio.

## Third-party software
Includes [cloudflared](https://github.com/cloudflare/cloudflared), licensed under Apache 2.0. See `native/cloudflared/LICENSE`.

## Usage
Share only videos you own or have permission to share.

