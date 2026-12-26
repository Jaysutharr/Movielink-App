# MovieLink Relay Server — Production Deployment & Testing Guide

## 1. Architecture & Persistence Behavior

The MovieLink relay server (`relay-server/`) bridges outbound WebSocket connections from Android hosts (`wss://<domain>/ws/host`) to viewer browsers (`https://<domain>/s/:token` and `/stream/:token`) without storing movie files on disk.

### In-Memory Session Behavior & Restart Consequences
- **Ephemeral In-Memory State:** Active streaming sessions, tokens, host secrets, and rate-limit windows live strictly in Node.js process memory (`SessionManager`).
- **On Server Restart or Redeploy:**
  - All active WebSocket connections close gracefully (`1001 Server shutting down`).
  - Previously issued `/s/:token` links immediately become invalid (`410 Link Expired`).
  - Android hosts attempting automatic reconnect receive `SESSION_EXPIRED` because the in-memory session record no longer exists.
  - **Action required after relay restart:** The Android host taps **Start Server** again to register a fresh session URL.
- **Single-Instance Routing:** Because HTTP `/stream/:token` byte-range requests are forwarded directly to the WebSocket held in that specific process, deploy as **1 instance** (or enable session-affinity / sticky WebSocket+HTTP routing if running multiple instances behind a load balancer).

---

## 2. Environment Variables & Security Configuration

Copy `.env.example` to `.env` inside `relay-server/` (`chmod 600 .env`) and set:

1. **`PUBLIC_BASE_URL` (Required in production):**
   - Set to your exact public HTTPS origin with **no trailing slash**:
     `PUBLIC_BASE_URL=https://relay.yourdomain.com`
   - Never leave `.example.com` or `http://` in production; release Android builds enforce `https://` / `wss://` via `network_security_config.xml` and `RelayUrlValidator`.
2. **`TRUST_PROXY` (Secure Proxy Verification):**
   - Configures which direct TCP peers are permitted to supply `X-Forwarded-For`, `X-Forwarded-Proto`, and `X-Forwarded-Host`, and strips trusted proxy hops from **right to left** so spoofed client headers are ignored:
     - `private` *(recommended default)*: trusts loopback (`127.0.0.0/8`, `::1`) and private/Docker/cloud VPC proxy networks (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `100.64.0.0/10`, `169.254.0.0/16`).
     - `loopback`: trusts only host-local Nginx/Caddy on `127.0.0.1` / `::1`.
     - `false`: ignores all `X-Forwarded-*` headers (use only if directly exposed without a proxy).
     - `<comma-separated CIDRs/IPs>`: explicit allowlist (e.g., `127.0.0.1,172.18.0.0/16`).
3. **`HOST_REGISTRATION_KEY` (Optional Access Control):**
   - Leave blank for an open relay, or generate a strong shared secret:
     ```bash
     openssl rand -base64 32
     ```
   - When set, Android hosts must enter the identical key in **Relay Endpoint** settings (`Host Registration Key`) to register or stop sessions. Never log or commit `.env` values.

---

## 3. Reverse Proxy Requirements (HTTPS & WSS)

Android release builds block cleartext `http://` and `ws://`. Terminate TLS in front of the relay container using **Caddy**, **Nginx**, **Cloudflare**, **Cloud Run**, **Fly.io**, or **Railway**:

1. Forward both **HTTPS (`GET`/`HEAD`)** and **WebSocket (`Upgrade: websocket`, `Connection: upgrade`)** on `/ws/host`.
2. Disable response buffering (`proxy_buffering off` in Nginx, `flush_interval -1` in Caddy) so HTTP `206 Partial Content` streaming and TCP backpressure propagate immediately to the Android host.
3. Configure generous read/send timeouts (`>= 1h` for HTTP streaming, `>= 6h` for `/ws/host`) so paused videos and long movies do not time out at the proxy layer.
4. Preserve `X-Forwarded-For`, `X-Forwarded-Proto`, and `X-Forwarded-Host` from your trusted proxy.

Templates are provided in `relay-server/deploy/Caddyfile` and `relay-server/deploy/nginx.conf`.

---

## 4. Exact Deployment Commands

### Option A — Docker Compose (VPS with Host Nginx or Built-in Caddy)

```bash
cd relay-server
cp .env.example .env
chmod 600 .env
# Edit .env and set PUBLIC_BASE_URL=https://relay.yourdomain.com (and optional HOST_REGISTRATION_KEY)

# Build and start relay bound to 127.0.0.1:8080 (for host Nginx/Caddy)
docker compose up -d --build

# Or start with the built-in Caddy TLS container (requires DNS A/AAAA pointing to this server, ports 80/443 open)
PUBLIC_DOMAIN=relay.yourdomain.com docker compose --profile caddy up -d --build
```

### Option B — Standalone Docker Container

```bash
cd relay-server
docker build -t movielink-relay:latest .
docker run -d \
  --name movielink-relay \
  --restart unless-stopped \
  --init \
  --read-only \
  --cap-drop=ALL \
  -p 127.0.0.1:8080:8080 \
  --env-file .env \
  movielink-relay:latest
```

### Option C — Managed PaaS (Cloud Run / Fly.io / Railway)

Deploy `relay-server/Dockerfile` directly (`PORT=8080`). Set:
- `NODE_ENV=production`
- `PUBLIC_BASE_URL=https://<assigned-or-custom-domain>`
- `TRUST_PROXY=private`
- `HOST_REGISTRATION_KEY=<optional-secret>`
- Request timeout `>= 3600s` (or platform maximum) and WebSocket support enabled; configure the platform's HTTP health check against `/health` (returns HTTP `200` when ready, HTTP `503` while draining on `SIGTERM`).

### Verify Live Deployment

```bash
# Confirm local container health
docker compose ps

# Confirm public HTTPS endpoint and TLS certificate
curl -fsS https://relay.yourdomain.com/health
# Expected: {"ok":true,"status":"healthy","activeSessions":0,"uptimeSec":...}
```

*(Deployment is complete only after `curl -fsS https://<your-domain>/health` returns HTTP `200`.)*

---

## 5. Configuring the Android App

1. Open **MovieLink** on the host Android phone.
2. Tap the **Relay Endpoint** card on the Home screen.
3. Enter your deployed HTTPS URL (e.g., `https://relay.yourdomain.com` — no trailing slash).
4. If you configured `HOST_REGISTRATION_KEY` on the server, enter the exact same secret in **Host Registration Key**; otherwise leave it empty / `none`.
5. Tap **Save**. (For build-time defaults, set `MOVIELINK_RELAY_URL` and `MOVIELINK_HOST_REGISTRATION_KEY` in AI Studio Secrets or root `.env` before assembling.)

---

## 6. Two-Device Cross-Network Verification Guide

Perform this test using **two physically separate devices on different networks**:

1. **Network Setup:**
   - **Phone A (Android Host):** Connect **only** to cellular mobile data (4G/5G), with Wi-Fi turned off.
   - **Device B (Viewer — second phone, laptop, or TV browser):** Connect **only** to Wi-Fi on a separate ISP/hotspot.
2. **Start Hosting (Phone A):**
   - Select a local MP4 (`H.264/AAC`) >= 1 GB via **Select Movie**.
   - Ensure Battery Optimization is set to **Unrestricted** if prompted.
   - Tap **Start Server** and verify status transitions from **Starting Server…** to **Your Server Is Live** with `https://relay.yourdomain.com/s/<token>`.
   - Confirm persistent foreground notification appears on Phone A.
3. **Stream & Seek (Device B):**
   - Open the shared `https://relay.yourdomain.com/s/<token>` URL in Chrome/Safari on Device B.
   - Verify metadata appears and playback begins within seconds without waiting to download the full movie.
   - Seek forward to ~50% and ~85% of the timeline; verify playback jumps cleanly (HTTP `206` ranges).
4. **Pause Backpressure Survival:**
   - Pause video on Device B for **60+ seconds**, then press Play. Verify playback resumes cleanly without dropping the stream.
5. **Background Lock & Reconnect Recovery:**
   - Lock Phone A's screen for 2+ minutes while Device B continues watching.
   - Briefly toggle Airplane Mode on Phone A for ~5 seconds, then restore cellular data; verify Device B shows **Connection Lost** / reconnect indicator and automatically resumes once Phone A reconnects.
6. **Clean Invalidation:**
   - Tap **Stop Server** on Phone A (or from the notification).
   - Refresh Device B's browser; confirm **Link Expired** (`HTTP 410`) is displayed and `/stream/<token>` no longer serves video bytes.
