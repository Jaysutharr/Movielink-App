import type { SessionStatus } from '../sessions/SessionManager.js';
import type { MovieMetadata } from '../ws/protocol.js';

export function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function safeJsonForScript(obj: unknown): string {
  return JSON.stringify(obj).replace(/</g, '\\u003c').replace(/>/g, '\\u003e').replace(/&/g, '\\u0026');
}

export function renderBrowserPlayerHtml(params: {
  token: string;
  status: SessionStatus;
  movie?: MovieMetadata;
}): string {
  const { token, status, movie } = params;
  const filename = movie?.filename ?? 'MovieLink Stream';
  const resolution = movie?.resolution ?? 'HD';
  const durationSeconds = movie?.durationSeconds ?? 0;

  const initialPayload = safeJsonForScript({
    token,
    status,
    filename,
    resolution,
    durationSeconds,
  });

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <meta name="referrer" content="no-referrer">
  <title>MovieLink — ${escapeHtml(filename)}</title>
  <style>
    :root {
      --primary: #D2BBFF;
      --primary-container: #7C3AED;
      --secondary-container: #523787;
      --on-primary-container: #EDE0FF;
      --tertiary: #FFB784;
      --error: #FFB4AB;
      --error-container: #93000A;
      --success: #4ADE80;
      --success-container: #14532D;
      --on-success-container: #BBF7D0;
      --bg: #100D16;
      --surface: #15121B;
      --surface-card: rgba(34, 30, 40, 0.78);
      --surface-high: rgba(44, 40, 51, 0.88);
      --surface-highest: #37333E;
      --surface-lowest: #100D16;
      --on-surface: #E8DFEE;
      --on-surface-variant: #CCC3D8;
      --outline: #958DA1;
      --outline-variant: rgba(74, 68, 85, 0.45);
    }
    * { box-sizing: border-box; }
    html, body {
      margin: 0;
      min-height: 100%;
      background: linear-gradient(180deg, var(--surface) 0%, var(--bg) 55%, var(--surface-lowest) 100%);
      color: var(--on-surface);
      font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
      -webkit-font-smoothing: antialiased;
    }
    .shell {
      min-height: 100vh;
      max-width: 1024px;
      margin: 0 auto;
      padding: 20px;
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      gap: 16px;
    }
    .header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
    }
    .brand {
      display: flex;
      align-items: center;
      gap: 10px;
    }
    .logo-box {
      width: 36px;
      height: 36px;
      border-radius: 12px;
      background: linear-gradient(135deg, var(--primary-container), var(--secondary-container));
      border: 1px solid rgba(210, 187, 255, 0.25);
      display: flex;
      align-items: center;
      justify-content: center;
      box-shadow: 0 6px 18px rgba(0, 0, 0, 0.4);
      flex-shrink: 0;
    }
    .brand-name {
      font-size: 18px;
      font-weight: 600;
      letter-spacing: -0.01em;
    }
    .badge {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      padding: 6px 12px;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 600;
      letter-spacing: 0.3px;
      border: 1px solid var(--outline-variant);
      background: var(--surface-high);
      color: var(--on-surface-variant);
    }
    .badge.live {
      background: rgba(20, 83, 45, 0.45);
      border-color: rgba(74, 222, 128, 0.35);
      color: var(--on-success-container);
    }
    .badge.reconnecting {
      background: var(--surface-high);
      border-color: rgba(255, 183, 132, 0.38);
      color: var(--tertiary);
    }
    .badge.expired {
      background: rgba(147, 0, 10, 0.4);
      border-color: rgba(255, 180, 171, 0.35);
      color: var(--error);
    }
    .dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: currentColor;
    }
    .dot.pulse { animation: pulse 1.6s ease-in-out infinite; }
    @keyframes pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.35; } }
    @keyframes spin { to { transform: rotate(360deg); } }
    main {
      flex: 1;
      display: flex;
      flex-direction: column;
      justify-content: center;
      gap: 16px;
    }
    .player-card {
      position: relative;
      width: 100%;
      border-radius: 24px;
      overflow: hidden;
      background: #000;
      border: 1px solid var(--outline-variant);
      box-shadow: 0 24px 60px rgba(0, 0, 0, 0.65);
      display: flex;
      flex-direction: column;
      user-select: none;
    }
    .player-card.hide-cursor { cursor: none; }
    .player-card:fullscreen,
    .player-card:-webkit-full-screen {
      width: 100vw;
      height: 100vh;
      max-width: none;
      max-height: none;
      border-radius: 0;
      border: none;
      box-shadow: none;
    }
    .stage {
      position: relative;
      width: 100%;
      aspect-ratio: 16 / 9;
      background: #07050a;
      display: flex;
      align-items: center;
      justify-content: center;
      overflow: hidden;
    }
    .player-card:fullscreen .stage,
    .player-card:-webkit-full-screen .stage {
      flex: 1;
      width: 100%;
      height: 100%;
      aspect-ratio: auto;
    }
    video {
      width: 100%;
      height: 100%;
      object-fit: contain;
      display: block;
      background: #000;
      cursor: pointer;
    }
    .player-card.hide-cursor video { cursor: none; }
    .center-play {
      position: absolute;
      z-index: 12;
      width: 72px;
      height: 72px;
      border-radius: 999px;
      border: 1px solid rgba(210, 187, 255, 0.45);
      background: rgba(24, 20, 32, 0.78);
      backdrop-filter: blur(10px);
      color: var(--primary);
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      box-shadow: 0 12px 32px rgba(0, 0, 0, 0.55);
      transition: transform 120ms ease, opacity 180ms ease;
    }
    .center-play:hover { transform: scale(1.06); }
    .center-play:active { transform: scale(0.95); }
    .center-play.hidden {
      opacity: 0;
      pointer-events: none;
      transform: scale(0.92);
    }
    .buffering-pill {
      position: absolute;
      top: 16px;
      left: 50%;
      transform: translateX(-50%);
      z-index: 14;
      display: none;
      align-items: center;
      gap: 8px;
      padding: 7px 14px;
      border-radius: 999px;
      background: rgba(16, 13, 22, 0.86);
      border: 1px solid rgba(210, 187, 255, 0.32);
      backdrop-filter: blur(8px);
      font-size: 12px;
      color: var(--on-surface);
      pointer-events: none;
      white-space: nowrap;
    }
    .buffering-pill.visible { display: inline-flex; }
    .spinner {
      width: 14px;
      height: 14px;
      border-radius: 50%;
      border: 2px solid rgba(210, 187, 255, 0.28);
      border-top-color: var(--primary);
      animation: spin 0.8s linear infinite;
    }
    .audio-notice {
      position: absolute;
      top: 16px;
      right: 16px;
      z-index: 15;
      display: none;
      align-items: center;
      gap: 10px;
      padding: 8px 14px;
      border-radius: 12px;
      background: rgba(24, 20, 32, 0.94);
      border: 1px solid rgba(255, 183, 132, 0.45);
      color: var(--on-surface);
      font-size: 12px;
      max-width: 360px;
      box-shadow: 0 8px 24px rgba(0, 0, 0, 0.5);
    }
    .audio-notice.visible { display: flex; }
    .audio-notice-btn {
      padding: 5px 10px;
      border-radius: 8px;
      border: 1px solid rgba(210, 187, 255, 0.35);
      background: var(--primary-container);
      color: var(--on-primary-container);
      font-size: 11px;
      font-weight: 600;
      cursor: pointer;
      white-space: nowrap;
    }
    .overlay-state {
      position: absolute;
      inset: 0;
      z-index: 18;
      background: rgba(16, 13, 22, 0.86);
      backdrop-filter: blur(8px);
      display: none;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      text-align: center;
      padding: 24px;
      gap: 10px;
    }
    .overlay-state.visible { display: flex; }
    .controls {
      position: relative;
      z-index: 20;
      background: rgba(34, 30, 40, 0.94);
      border-top: 1px solid var(--outline-variant);
      padding: 12px 18px 14px;
      display: flex;
      flex-direction: column;
      gap: 8px;
      transition: opacity 200ms ease, transform 200ms ease;
    }
    .player-card:fullscreen .controls,
    .player-card:-webkit-full-screen .controls {
      position: absolute;
      left: 0;
      right: 0;
      bottom: 0;
      border-top: none;
      background: linear-gradient(180deg, rgba(16, 13, 22, 0) 0%, rgba(16, 13, 22, 0.82) 32%, rgba(16, 13, 22, 0.96) 100%);
      padding: 28px 24px 20px;
    }
    .player-card.playing:not(.controls-visible) .controls {
      opacity: 0;
      pointer-events: none;
      transform: translateY(8px);
    }
    .seek-row {
      display: flex;
      flex-direction: column;
      gap: 6px;
    }
    .seek-track-wrap {
      position: relative;
      height: 22px;
      display: flex;
      align-items: center;
    }
    .seek-bg,
    .seek-buffered,
    .seek-played {
      position: absolute;
      left: 0;
      height: 6px;
      border-radius: 999px;
      pointer-events: none;
    }
    .seek-bg {
      width: 100%;
      background: rgba(255, 255, 255, 0.16);
    }
    .seek-buffered {
      width: 0%;
      background: rgba(210, 187, 255, 0.32);
      transition: width 120ms linear;
    }
    .seek-played {
      width: 0%;
      background: linear-gradient(90deg, var(--primary-container), var(--primary));
    }
    .seek-tooltip {
      position: absolute;
      bottom: 24px;
      transform: translateX(-50%);
      padding: 3px 8px;
      border-radius: 6px;
      background: rgba(16, 13, 22, 0.94);
      border: 1px solid var(--outline-variant);
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 11px;
      color: var(--on-surface);
      pointer-events: none;
      opacity: 0;
      transition: opacity 100ms ease;
      white-space: nowrap;
    }
    .seek-track-wrap:hover .seek-tooltip.ready { opacity: 1; }
    input[type="range"].seek-input {
      position: relative;
      z-index: 2;
      -webkit-appearance: none;
      appearance: none;
      width: 100%;
      height: 22px;
      margin: 0;
      background: transparent;
      outline: none;
      cursor: pointer;
    }
    input[type="range"].seek-input::-webkit-slider-runnable-track {
      height: 6px;
      background: transparent;
    }
    input[type="range"].seek-input::-webkit-slider-thumb {
      -webkit-appearance: none;
      appearance: none;
      width: 16px;
      height: 16px;
      margin-top: -5px;
      border-radius: 50%;
      background: var(--on-surface);
      border: 2px solid var(--primary-container);
      box-shadow: 0 2px 8px rgba(0, 0, 0, 0.6);
      transition: transform 100ms ease;
    }
    input[type="range"].seek-input:hover::-webkit-slider-thumb {
      transform: scale(1.18);
    }
    input[type="range"].seek-input::-moz-range-track {
      height: 6px;
      background: transparent;
    }
    input[type="range"].seek-input::-moz-range-thumb {
      width: 16px;
      height: 16px;
      border-radius: 50%;
      background: var(--on-surface);
      border: 2px solid var(--primary-container);
      box-shadow: 0 2px 8px rgba(0, 0, 0, 0.6);
    }
    input[type="range"].volume-slider {
      -webkit-appearance: none;
      appearance: none;
      width: 88px;
      height: 6px;
      border-radius: 999px;
      background: var(--surface-highest);
      outline: none;
      cursor: pointer;
    }
    input[type="range"].volume-slider::-webkit-slider-thumb {
      -webkit-appearance: none;
      appearance: none;
      width: 14px;
      height: 14px;
      border-radius: 50%;
      background: var(--on-surface);
      border: 2px solid var(--primary-container);
    }
    input[type="range"].volume-slider::-moz-range-thumb {
      width: 14px;
      height: 14px;
      border-radius: 50%;
      background: var(--on-surface);
      border: 2px solid var(--primary-container);
    }
    .time-row {
      display: flex;
      justify-content: space-between;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 12px;
      color: var(--on-surface-variant);
      font-variant-numeric: tabular-nums;
    }
    .btn-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
      padding-top: 2px;
    }
    .left-controls, .right-controls {
      display: flex;
      align-items: center;
      gap: 10px;
      position: relative;
    }
    .icon-btn {
      width: 44px;
      height: 44px;
      border-radius: 999px;
      border: 1px solid var(--outline-variant);
      background: var(--surface-high);
      color: var(--on-surface);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: transform 100ms ease, background 120ms ease;
    }
    .icon-btn:hover { background: #37333E; }
    .icon-btn:active { transform: scale(0.95); }
    .icon-btn.primary {
      background: linear-gradient(180deg, var(--primary-container), var(--secondary-container));
      border-color: rgba(210, 187, 255, 0.25);
      color: var(--on-primary-container);
    }
    .audio-track-wrap {
      position: relative;
      display: none;
    }
    .audio-track-wrap.visible {
      display: inline-flex;
    }
    .track-pill-btn {
      height: 36px;
      padding: 0 12px;
      border-radius: 999px;
      border: 1px solid var(--outline-variant);
      background: var(--surface-high);
      color: var(--on-surface);
      font-family: inherit;
      font-size: 12px;
      font-weight: 500;
      display: inline-flex;
      align-items: center;
      gap: 6px;
      cursor: pointer;
    }
    .track-pill-btn:hover { background: #37333E; }
    .audio-menu {
      position: absolute;
      right: 0;
      bottom: 44px;
      min-width: 230px;
      max-width: 300px;
      background: rgba(22, 18, 30, 0.97);
      border: 1px solid var(--outline-variant);
      border-radius: 14px;
      padding: 6px;
      display: none;
      flex-direction: column;
      gap: 4px;
      box-shadow: 0 16px 36px rgba(0, 0, 0, 0.65);
      z-index: 30;
    }
    .audio-menu.open { display: flex; }
    .audio-menu-item {
      width: 100%;
      text-align: left;
      padding: 8px 10px;
      border-radius: 10px;
      border: none;
      background: transparent;
      color: var(--on-surface);
      font-family: inherit;
      font-size: 12px;
      cursor: pointer;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
    }
    .audio-menu-item:hover { background: rgba(210, 187, 255, 0.12); }
    .audio-menu-item.active {
      background: rgba(124, 58, 237, 0.35);
      color: var(--on-primary-container);
      font-weight: 600;
    }
    .meta-card {
      width: 100%;
      border-radius: 22px;
      background: var(--surface-card);
      border: 1px solid var(--outline-variant);
      padding: 16px 20px;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
    }
    .meta-title {
      font-size: 16px;
      font-weight: 600;
      word-break: break-all;
      margin: 0 0 4px;
    }
    .meta-sub { font-size: 12px; color: var(--on-surface-variant); }
    .state-card {
      width: 100%;
      max-width: 420px;
      margin: 0 auto;
      border-radius: 24px;
      background: var(--surface-card);
      border: 1px solid var(--outline-variant);
      padding: 28px 24px;
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 14px;
      box-shadow: 0 24px 60px rgba(0, 0, 0, 0.55);
    }
    .state-card.expired { border-color: rgba(255, 180, 171, 0.3); }
    .primary-cta {
      width: 100%;
      padding: 13px 20px;
      border-radius: 16px;
      border: 1px solid rgba(210, 187, 255, 0.22);
      background: linear-gradient(180deg, var(--primary-container), var(--secondary-container));
      color: var(--on-primary-container);
      font-family: inherit;
      font-size: 15px;
      font-weight: 600;
      cursor: pointer;
    }
    .hint-box {
      width: 100%;
      padding: 10px 14px;
      border-radius: 14px;
      background: rgba(16, 13, 22, 0.8);
      border: 1px solid var(--outline-variant);
      font-size: 12px;
      color: var(--on-surface-variant);
    }
    footer {
      text-align: center;
      font-size: 12px;
      color: var(--outline);
      padding: 4px 0;
    }
    @media (max-width: 540px) {
      .volume-slider, .stream-label { display: none; }
    }
  </style>
</head>
<body>
  <div class="shell">
    <header class="header">
      <div class="brand">
        <div class="logo-box">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" aria-hidden="true">
            <path d="M5 5.5C5 4.67157 5.67157 4 6.5 4H17.5C18.3284 4 19 4.67157 19 5.5V18.5C19 19.3284 18.3284 20 17.5 20H6.5C5.67157 20 5 19.3284 5 18.5V5.5Z" stroke="#EDE0FF" stroke-width="1.75"></path>
            <path d="M10 9.25L15.25 12L10 14.75V9.25Z" fill="#EDE0FF"></path>
          </svg>
        </div>
        <span class="brand-name">MovieLink</span>
      </div>
      <span id="status-badge" class="badge"><span class="dot"></span><span id="status-text">Checking…</span></span>
    </header>

    <main id="app-main"></main>

    <footer>Powered by MovieLink</footer>
  </div>

  <script>
    const INITIAL = ${initialPayload};

    function formatTime(sec) {
      if (!Number.isFinite(sec) || sec < 0) return '00:00:00';
      const total = Math.floor(sec);
      const h = Math.floor(total / 3600);
      const m = Math.floor((total % 3600) / 60);
      const s = total % 60;
      return [h, m, s].map((v) => String(v).padStart(2, '0')).join(':');
    }

    function makeSvgIcon(pathD, size) {
      const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      svg.setAttribute('width', String(size));
      svg.setAttribute('height', String(size));
      svg.setAttribute('viewBox', '0 0 24 24');
      svg.setAttribute('fill', 'currentColor');
      svg.setAttribute('aria-hidden', 'true');
      const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
      path.setAttribute('d', pathD);
      svg.appendChild(path);
      return svg;
    }

    const ICONS = {
      play: 'M8 5.14v14l11-7-11-7z',
      pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
      volumeOn: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
      volumeOff: 'M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z',
      fsEnter: 'M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z',
      fsExit: 'M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z',
      audioTrack: 'M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z',
    };

    const mainEl = document.getElementById('app-main');
    const badgeEl = document.getElementById('status-badge');
    const statusTextEl = document.getElementById('status-text');

    function setBadge(kind, label, pulse) {
      badgeEl.className = 'badge ' + kind;
      badgeEl.querySelector('.dot').className = pulse ? 'dot pulse' : 'dot';
      statusTextEl.textContent = label;
    }

    function setBtnIcon(btn, iconKey, size) {
      btn.textContent = '';
      btn.appendChild(makeSvgIcon(ICONS[iconKey], size));
    }

    function renderStateCard(kind, customTitle, customBody) {
      if (document.fullscreenElement && document.exitFullscreen) {
        document.exitFullscreen().catch(() => {});
      }
      mainEl.textContent = '';
      const card = document.createElement('section');
      card.className = 'state-card' + (kind === 'expired' ? ' expired' : '');

      const title = document.createElement('h1');
      title.style.margin = '0';
      title.style.fontSize = '22px';

      const body = document.createElement('p');
      body.style.margin = '0';
      body.style.fontSize = '14px';
      body.style.lineHeight = '1.5';
      body.style.color = 'var(--on-surface-variant)';

      if (kind === 'expired') {
        setBadge('expired', 'Expired', false);
        title.textContent = customTitle || 'Link Expired';
        body.textContent = customBody || 'This streaming link is no longer valid. MovieLink URLs expire automatically when a session ends.';
        const hint = document.createElement('div');
        hint.className = 'hint-box';
        hint.textContent = 'Ask the host to start a new streaming session and share a fresh link.';
        card.append(title, body, hint);
      } else if (kind === 'reconnecting') {
        setBadge('reconnecting', 'Reconnecting', true);
        title.textContent = customTitle || 'Connection Lost';
        body.textContent = customBody || 'The host network was interrupted. Waiting automatically for the host to reconnect…';
        const retryBtn = document.createElement('button');
        retryBtn.className = 'primary-cta';
        retryBtn.type = 'button';
        retryBtn.textContent = 'Retry Now';
        retryBtn.addEventListener('click', () => checkStatusAndRender());
        card.append(title, body, retryBtn);
        setTimeout(() => checkStatusAndRender(), 2000);
      } else {
        setBadge('', 'Server Offline', false);
        title.textContent = customTitle || 'Server Offline';
        body.textContent = customBody || 'The host has stopped streaming or their phone is offline. Ask them to tap Start Server to resume.';
        const retryBtn = document.createElement('button');
        retryBtn.className = 'primary-cta';
        retryBtn.type = 'button';
        retryBtn.textContent = 'Retry Connection';
        retryBtn.addEventListener('click', () => checkStatusAndRender());
        card.append(title, body, retryBtn);
      }
      mainEl.appendChild(card);
    }

    function renderPlayer() {
      setBadge('live', 'Live Stream', true);
      mainEl.textContent = '';

      const playerCard = document.createElement('section');
      playerCard.className = 'player-card controls-visible';
      playerCard.tabIndex = 0;

      const stage = document.createElement('div');
      stage.className = 'stage';

      const baseStreamUrl = '/stream/' + encodeURIComponent(INITIAL.token);
      const clientId = 'tab_' + Math.random().toString(36).slice(2, 10);

      const video = document.createElement('video');
      video.playsInline = true;
      video.preload = 'auto';
      video.muted = false;
      video.volume = 1;
      video.setAttribute('controlsList', 'nodownload');
      video.addEventListener('contextmenu', (e) => e.preventDefault());

      const centerPlay = document.createElement('button');
      centerPlay.type = 'button';
      centerPlay.className = 'center-play';
      centerPlay.setAttribute('aria-label', 'Play or pause');
      setBtnIcon(centerPlay, 'play', 32);

      const bufferingPill = document.createElement('div');
      bufferingPill.className = 'buffering-pill';
      const spinner = document.createElement('span');
      spinner.className = 'spinner';
      const bufferingText = document.createElement('span');
      bufferingText.textContent = 'Buffering stream…';
      bufferingPill.append(spinner, bufferingText);

      const audioNotice = document.createElement('div');
      audioNotice.className = 'audio-notice';
      const audioNoticeText = document.createElement('span');
      const audioNoticeBtn = document.createElement('button');
      audioNoticeBtn.type = 'button';
      audioNoticeBtn.className = 'audio-notice-btn';
      audioNotice.append(audioNoticeText, audioNoticeBtn);

      const overlay = document.createElement('div');
      overlay.className = 'overlay-state';
      const ovTitle = document.createElement('h2');
      ovTitle.style.margin = '0';
      ovTitle.textContent = 'Connection Lost';
      const ovBody = document.createElement('p');
      ovBody.style.margin = '0';
      ovBody.style.fontSize = '13px';
      ovBody.style.color = 'var(--on-surface-variant)';
      ovBody.style.maxWidth = '420px';
      ovBody.textContent = 'The host network was interrupted. Attempting to resume stream…';
      const ovBtn = document.createElement('button');
      ovBtn.type = 'button';
      ovBtn.className = 'primary-cta';
      ovBtn.style.maxWidth = '180px';
      ovBtn.textContent = 'Retry Now';
      overlay.append(ovTitle, ovBody, ovBtn);

      stage.append(video, centerPlay, bufferingPill, audioNotice, overlay);

      const controls = document.createElement('div');
      controls.className = 'controls';

      const seekRow = document.createElement('div');
      seekRow.className = 'seek-row';
      const seekTrackWrap = document.createElement('div');
      seekTrackWrap.className = 'seek-track-wrap';
      const seekBg = document.createElement('div');
      seekBg.className = 'seek-bg';
      const seekBuffered = document.createElement('div');
      seekBuffered.className = 'seek-buffered';
      const seekPlayed = document.createElement('div');
      seekPlayed.className = 'seek-played';
      const seekTooltip = document.createElement('div');
      seekTooltip.className = 'seek-tooltip';
      const seekInput = document.createElement('input');
      seekInput.type = 'range';
      seekInput.className = 'seek-input';
      seekInput.min = '0';
      seekInput.max = '1000';
      seekInput.value = '0';
      seekInput.setAttribute('aria-label', 'Seek video');
      seekTrackWrap.append(seekBg, seekBuffered, seekPlayed, seekTooltip, seekInput);

      const timeRow = document.createElement('div');
      timeRow.className = 'time-row';
      const curSpan = document.createElement('span');
      curSpan.textContent = '00:00:00';
      const durSpan = document.createElement('span');
      durSpan.textContent = formatTime(INITIAL.durationSeconds);
      timeRow.append(curSpan, durSpan);
      seekRow.append(seekTrackWrap, timeRow);

      const btnRow = document.createElement('div');
      btnRow.className = 'btn-row';
      const left = document.createElement('div');
      left.className = 'left-controls';
      const playBtn = document.createElement('button');
      playBtn.type = 'button';
      playBtn.className = 'icon-btn primary';
      playBtn.setAttribute('aria-label', 'Play or pause');
      setBtnIcon(playBtn, 'play', 20);
      const streamLabel = document.createElement('span');
      streamLabel.className = 'stream-label';
      streamLabel.style.fontSize = '12px';
      streamLabel.style.color = 'var(--on-surface-variant)';
      streamLabel.textContent = 'Streaming at ' + INITIAL.resolution;
      left.append(playBtn, streamLabel);

      const right = document.createElement('div');
      right.className = 'right-controls';

      const audioTrackWrap = document.createElement('div');
      audioTrackWrap.className = 'audio-track-wrap';
      const audioTrackBtn = document.createElement('button');
      audioTrackBtn.type = 'button';
      audioTrackBtn.className = 'track-pill-btn';
      audioTrackBtn.setAttribute('aria-label', 'Select audio track');
      const audioTrackLabel = document.createElement('span');
      audioTrackLabel.textContent = 'Audio';
      audioTrackBtn.append(makeSvgIcon(ICONS.audioTrack, 16), audioTrackLabel);
      const audioMenu = document.createElement('div');
      audioMenu.className = 'audio-menu';
      audioTrackWrap.append(audioTrackBtn, audioMenu);

      const muteBtn = document.createElement('button');
      muteBtn.type = 'button';
      muteBtn.className = 'icon-btn';
      muteBtn.setAttribute('aria-label', 'Toggle mute');
      setBtnIcon(muteBtn, 'volumeOn', 20);
      const volInput = document.createElement('input');
      volInput.type = 'range';
      volInput.min = '0';
      volInput.max = '1';
      volInput.step = '0.02';
      volInput.value = '1';
      volInput.className = 'volume-slider';
      volInput.setAttribute('aria-label', 'Volume');
      const fsBtn = document.createElement('button');
      fsBtn.type = 'button';
      fsBtn.className = 'icon-btn';
      fsBtn.setAttribute('aria-label', 'Enter fullscreen');
      setBtnIcon(fsBtn, 'fsEnter', 20);
      const qualitySelect = document.createElement('select');
      qualitySelect.className = 'track-pill-btn';
      qualitySelect.setAttribute('aria-label', 'Video quality');
      qualitySelect.title = 'Pick 720p or 480p if the video keeps buffering';
      qualitySelect.style.display = 'none';
      [['', 'Original'], ['720', '720p'], ['480', '480p']].forEach(([value, label]) => {
        const option = document.createElement('option');
        option.value = value;
        option.textContent = label;
        qualitySelect.appendChild(option);
      });
      right.append(qualitySelect, audioTrackWrap, muteBtn, volInput, fsBtn);

      btnRow.append(left, right);
      controls.append(seekRow, btnRow);
      playerCard.append(stage, controls);

      const metaCard = document.createElement('article');
      metaCard.className = 'meta-card';
      const metaLeft = document.createElement('div');
      const metaTitle = document.createElement('h1');
      metaTitle.className = 'meta-title';
      metaTitle.textContent = INITIAL.filename;
      const metaSub = document.createElement('div');
      metaSub.className = 'meta-sub';
      metaSub.textContent = 'Direct Browser Stream • ' + INITIAL.resolution;
      metaLeft.append(metaTitle, metaSub);
      const secBadge = document.createElement('span');
      secBadge.className = 'badge live';
      secBadge.textContent = 'HTTPS Relay';
      metaCard.append(metaLeft, secBadge);

      mainEl.append(playerCard, metaCard);

      // Playback, adaptive buffer & audio transcode state
      let streamMode = 'direct'; // 'direct' | 'compatible'
      let mediaInfo = null;
      let selectedAudioIndex = 0;
      let forceH264VideoFallback = false;
      let selectedQuality = ''; // '' = original file, '720' / '480' = re-encoded on the server
      let streamOffsetSec = 0;
      let desiredPlay = false;
      let isAdaptiveRebuffering = false;
      let adaptiveTargetSec = 2.5;
      let lastStallAtMs = 0;
      let smoothPlayCheckMs = Date.now();
      let lastMaxBufferedEnd = 0;
      let lastBufferedAdvanceMs = Date.now();
      let rebufferTimer = null;

      let isSeeking = false;
      let pointerInsideControls = false;
      let hideControlsTimer = null;
      let stallTimer = null;
      let reconnectTimer = null;
      let pollGeneration = 0;
      let reloadAttempt = 0;
      let hasLoadedMetadata = false;
      let streamInitialized = false;
      let silentAudioDetected = false;
      let probeInFlight = false;
      let probeRetryCount = 0;
      let savedResumeTime = 0;
      let lastNonZeroVolume = 1;
      let audioWarningShown = false;
      let lastAudioProgressCheckTime = 0;
      let audioHealthReported = false;
      let lastStallTelemetryAt = 0;

      const emitDiag = (ev, fields) => {
        try {
          if (typeof console !== 'undefined' && console.info) {
            console.info('[MovieLink]', ev, fields || {});
          }
          const qs = new URLSearchParams();
          qs.set('ev', String(ev));
          if (fields) {
            Object.keys(fields).forEach((k) => {
              const v = fields[k];
              if (v !== undefined && v !== null) qs.set(k, String(v));
            });
          }
          fetch('/api/session/' + encodeURIComponent(INITIAL.token) + '/telemetry?' + qs.toString(), {
            cache: 'no-store',
            keepalive: true,
          }).catch(() => {});
        } catch (_) {
          // ignore diagnostic errors
        }
      };

      const getDuration = () => {
        if (mediaInfo && Number.isFinite(mediaInfo.durationSeconds) && mediaInfo.durationSeconds > 0) {
          return mediaInfo.durationSeconds;
        }
        if (streamMode === 'direct' && Number.isFinite(video.duration) && video.duration > 0) {
          return video.duration;
        }
        return Number.isFinite(INITIAL.durationSeconds) && INITIAL.durationSeconds > 0 ? INITIAL.durationSeconds : 0;
      };

      const getEffectiveTime = () => {
        const raw = Number.isFinite(video.currentTime) ? video.currentTime : 0;
        return streamMode === 'compatible' ? streamOffsetSec + raw : raw;
      };

      const getBufferedAheadSec = () => {
        if (!video.buffered || video.buffered.length === 0) return 0;
        const rawCur = video.currentTime || 0;
        for (let i = 0; i < video.buffered.length; i += 1) {
          const s = video.buffered.start(i);
          const e = video.buffered.end(i);
          if (rawCur >= s - 0.5 && rawCur <= e + 0.5) {
            return Math.max(0, e - rawCur);
          }
        }
        return 0;
      };

      const isFullscreenActive = () =>
        Boolean(document.fullscreenElement || document.webkitFullscreenElement);

      const syncFullscreenUi = () => {
        const fs = isFullscreenActive();
        setBtnIcon(fsBtn, fs ? 'fsExit' : 'fsEnter', 20);
        fsBtn.setAttribute('aria-label', fs ? 'Exit fullscreen' : 'Enter fullscreen');
        revealControls();
      };

      const syncCenterPlayVisibility = () => {
        const pausedForUi = !desiredPlay && video.paused;
        const shouldShowCenter =
          !isAdaptiveRebuffering &&
          (pausedForUi || (!video.paused && playerCard.classList.contains('controls-visible')));
        centerPlay.classList.toggle('hidden', !shouldShowCenter);
      };

      const scheduleHideControls = () => {
        if (hideControlsTimer) {
          clearTimeout(hideControlsTimer);
          hideControlsTimer = null;
        }
        if ((video.paused && !isAdaptiveRebuffering) || isSeeking || pointerInsideControls || overlay.classList.contains('visible') || audioMenu.classList.contains('open')) {
          return;
        }
        hideControlsTimer = setTimeout(() => {
          if ((!video.paused || isAdaptiveRebuffering) && !isSeeking && !pointerInsideControls && !audioMenu.classList.contains('open')) {
            playerCard.classList.remove('controls-visible');
            if (isFullscreenActive()) {
              playerCard.classList.add('hide-cursor');
            }
            syncCenterPlayVisibility();
          }
        }, 2800);
      };

      const revealControls = () => {
        playerCard.classList.add('controls-visible');
        playerCard.classList.remove('hide-cursor');
        syncCenterPlayVisibility();
        scheduleHideControls();
      };

      const showOverlay = (titleText, bodyText, showButton = true) => {
        ovTitle.textContent = titleText;
        ovBody.textContent = bodyText;
        ovBtn.style.display = showButton ? 'inline-block' : 'none';
        overlay.classList.add('visible');
        bufferingPill.classList.remove('visible');
        revealControls();
      };

      const hideOverlay = () => {
        overlay.classList.remove('visible');
        scheduleHideControls();
      };

      const clearTimers = () => {
        if (stallTimer) { clearTimeout(stallTimer); stallTimer = null; }
        if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null; }
        if (rebufferTimer) { clearInterval(rebufferTimer); rebufferTimer = null; }
      };

      const syncAudioUi = () => {
        const effectiveMuted = video.muted || video.volume === 0;
        if (!effectiveMuted && video.volume > 0) {
          lastNonZeroVolume = video.volume;
        }
        setBtnIcon(muteBtn, effectiveMuted ? 'volumeOff' : 'volumeOn', 20);
        volInput.value = String(effectiveMuted ? 0 : video.volume);
      };

      const enableFirstAudioTrack = () => {
        if (video.audioTracks && video.audioTracks.length > 0) {
          let anyEnabled = false;
          for (let i = 0; i < video.audioTracks.length; i += 1) {
            if (video.audioTracks[i].enabled) {
              anyEnabled = true;
              break;
            }
          }
          if (!anyEnabled) {
            video.audioTracks[0].enabled = true;
          }
        }
      };

      const showAudioHint = (text, btnLabel, onClick) => {
        audioNoticeText.textContent = text;
        audioNoticeBtn.textContent = btnLabel;
        audioNoticeBtn.onclick = onClick;
        audioNotice.classList.add('visible');
      };

      const hideAudioHint = () => {
        audioNotice.classList.remove('visible');
      };

      const syncPlayState = () => {
        const pausedUi = !desiredPlay && video.paused;
        playerCard.classList.toggle('playing', !pausedUi);
        setBtnIcon(centerPlay, pausedUi ? 'play' : 'pause', 32);
        setBtnIcon(playBtn, pausedUi ? 'play' : 'pause', 20);
        if (pausedUi) {
          playerCard.classList.add('controls-visible');
          playerCard.classList.remove('hide-cursor');
          if (hideControlsTimer) {
            clearTimeout(hideControlsTimer);
            hideControlsTimer = null;
          }
        } else {
          scheduleHideControls();
        }
        syncCenterPlayVisibility();
      };

      const updateMediaBadges = () => {
        const resTag = video.videoHeight > 0 ? video.videoHeight + 'p' : INITIAL.resolution;
        const activeTrack =
          mediaInfo && mediaInfo.audioTracks && mediaInfo.audioTracks[selectedAudioIndex]
            ? mediaInfo.audioTracks[selectedAudioIndex]
            : null;
        if (streamMode === 'compatible' && selectedQuality) {
          streamLabel.textContent = 'Streaming ' + selectedQuality + 'p data saver';
          metaSub.textContent = 'Video and audio compressed on the server for slower connections';
        } else if (streamMode === 'compatible') {
          const srcCodec = activeTrack ? activeTrack.codec.toUpperCase() : 'Audio';
          streamLabel.textContent = 'Streaming ' + resTag + ' • AAC Audio';
          metaSub.textContent =
            'Original ' + resTag + ' Video (No Video Re-encode) • Audio Transcoded (' + srcCodec + ' → Stereo AAC)';
        } else {
          const codecNote = activeTrack ? ' • ' + activeTrack.codec.toUpperCase() : '';
          streamLabel.textContent = 'Streaming at ' + resTag;
          metaSub.textContent =
            (video.videoWidth > 0 ? 'Direct Browser Stream • ' + video.videoWidth + '×' + video.videoHeight : 'Direct Browser Stream • ' + INITIAL.resolution) + codecNote;
        }
      };

      const buildCompatibleUrl = (startSec) => {
        reloadAttempt += 1;
        let url =
          baseStreamUrl +
          '/compatible?start=' +
          Math.max(0, startSec).toFixed(2) +
          '&audio=' +
          encodeURIComponent(String(selectedAudioIndex)) +
          '&cid=' +
          encodeURIComponent(clientId) +
          '&v=' +
          reloadAttempt;
        if (forceH264VideoFallback) {
          url += '&vcodec=h264';
        }
        if (selectedQuality) {
          url += '&q=' + selectedQuality;
        }
        return url;
      };

      const startPlaybackSafely = (allowMutedFallback = false) => {
        enableFirstAudioTrack();
        const attempt = video.play();
        if (!attempt || typeof attempt.catch !== 'function') return;
        attempt.catch((err) => {
          if (err && err.name === 'NotAllowedError' && allowMutedFallback && !video.muted) {
            video.muted = true;
            syncAudioUi();
            showAudioHint('Browser muted automatic resume', 'Unmute', () => {
              video.muted = false;
              if (video.volume === 0) video.volume = lastNonZeroVolume || 1;
              syncAudioUi();
              hideAudioHint();
            });
            video.play().catch(() => {});
          } else if (err && err.name === 'NotSupportedError') {
            if (streamMode === 'compatible' && !forceH264VideoFallback && mediaInfo && mediaInfo.ffmpegAvailable) {
              forceH264VideoFallback = true;
              loadStreamSourceAt(savedResumeTime, true);
              return;
            }
            setBadge('', 'Unsupported Codec', false);
            showOverlay('Playback Not Supported', 'This browser cannot decode the video codec or container. Try Chrome/Edge or use an MP4 (H.264/AAC) file.', false);
          } else if (err && err.name !== 'AbortError') {
            showOverlay('Playback Paused', err.message || 'Click Retry Now to resume playback.', true);
          }
        });
      };

      const loadStreamSourceAt = (targetSec, autoPlayAfterLoad) => {
        clearTimers();
        streamInitialized = true;
        isAdaptiveRebuffering = false;
        audioHealthReported = false;
        lastMaxBufferedEnd = 0;
        lastBufferedAdvanceMs = Date.now();
        const safeTarget = Math.max(0, targetSec || 0);
        savedResumeTime = safeTarget;

        emitDiag('stream_mode', {
          mode: streamMode,
          timeSec: safeTarget.toFixed(2),
          vcodec: forceH264VideoFallback ? 'h264' : 'copy',
          audioCodec:
            mediaInfo && mediaInfo.audioTracks && mediaInfo.audioTracks[selectedAudioIndex]
              ? mediaInfo.audioTracks[selectedAudioIndex].codec
              : 'unknown',
        });

        if (streamMode === 'compatible') {
          streamOffsetSec = safeTarget;
          video.src = buildCompatibleUrl(safeTarget);
          video.load();
          updateTimelineProgress(safeTarget);
          if (autoPlayAfterLoad) {
            desiredPlay = true;
            bufferingPill.classList.add('visible');
            bufferingText.textContent = 'Preparing audio-compatible stream…';
            startPlaybackSafely(true);
          }
        } else {
          streamOffsetSec = 0;
          reloadAttempt += 1;
          video.src = reloadAttempt === 1 ? baseStreamUrl : baseStreamUrl + '?r=' + reloadAttempt;
          video.load();
          video.addEventListener('loadedmetadata', () => {
            if (safeTarget > 0 && Number.isFinite(video.duration)) {
              video.currentTime = Math.min(safeTarget, video.duration);
            }
            if (autoPlayAfterLoad) {
              desiredPlay = true;
              startPlaybackSafely(true);
            }
          }, { once: true });
        }
        syncPlayState();
      };

      const renderAudioTrackMenu = () => {
        audioMenu.textContent = '';
        if (!mediaInfo || !mediaInfo.audioTracks || mediaInfo.audioTracks.length === 0) {
          audioTrackWrap.classList.remove('visible');
          return;
        }
        const tracks = mediaInfo.audioTracks;
        if (tracks.length <= 1 && !mediaInfo.needsAudioTranscode) {
          audioTrackWrap.classList.remove('visible');
          return;
        }
        audioTrackWrap.classList.add('visible');
        const activeTrack = tracks[selectedAudioIndex] || tracks[0];
        const shortLang = activeTrack && activeTrack.language ? activeTrack.language.toUpperCase() : 'Track ' + ((activeTrack ? activeTrack.index : 0) + 1);
        audioTrackLabel.textContent = shortLang + (streamMode === 'compatible' ? ' (AAC)' : '');

        tracks.forEach((tr) => {
          const item = document.createElement('button');
          item.type = 'button';
          item.className = 'audio-menu-item' + (tr.index === selectedAudioIndex ? ' active' : '');
          const labelSpan = document.createElement('span');
          const parts = [];
          if (tr.language) parts.push(tr.language.toUpperCase());
          else parts.push('Audio ' + (tr.index + 1));
          if (tr.title) parts.push(tr.title);
          parts.push(tr.codec.toUpperCase() + ' ' + tr.channels + 'ch');
          labelSpan.textContent = parts.join(' • ');

          const tagSpan = document.createElement('span');
          tagSpan.style.fontSize = '10px';
          tagSpan.style.color = 'var(--on-surface-variant)';
          tagSpan.textContent = tr.browserNative && !mediaInfo.needsAudioTranscode ? 'Direct' : 'AAC';

          item.append(labelSpan, tagSpan);
          item.addEventListener('click', () => {
            audioMenu.classList.remove('open');
            if (tr.index === selectedAudioIndex && streamMode === 'compatible') return;
            selectedAudioIndex = tr.index;
            if (mediaInfo.ffmpegAvailable) {
              streamMode = 'compatible';
            }
            const cur = getEffectiveTime();
            const shouldPlay = desiredPlay || !video.paused;
            renderAudioTrackMenu();
            updateMediaBadges();
            loadStreamSourceAt(cur, shouldPlay);
          });
          audioMenu.appendChild(item);
        });
      };

      audioTrackBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        audioMenu.classList.toggle('open');
        revealControls();
      });
      document.addEventListener('click', (e) => {
        if (!audioTrackWrap.contains(e.target)) {
          audioMenu.classList.remove('open');
        }
      });

      const togglePlay = () => {
        revealControls();
        if (!streamInitialized) {
          desiredPlay = !desiredPlay;
          if (desiredPlay) {
            bufferingPill.classList.add('visible');
            bufferingText.textContent = 'Preparing stream…';
          } else {
            bufferingPill.classList.remove('visible');
          }
          syncPlayState();
          return;
        }
        if (desiredPlay && !video.paused) {
          desiredPlay = false;
          isAdaptiveRebuffering = false;
          if (rebufferTimer) { clearInterval(rebufferTimer); rebufferTimer = null; }
          bufferingPill.classList.remove('visible');
          video.pause();
          syncPlayState();
          return;
        }
        desiredPlay = true;
        if (audioNotice.classList.contains('visible') && video.muted) {
          video.muted = false;
          if (video.volume === 0) video.volume = lastNonZeroVolume || 1;
          syncAudioUi();
          hideAudioHint();
        }
        startPlaybackSafely(false);
        syncPlayState();
      };

      const toggleFullscreen = () => {
        revealControls();
        if (!isFullscreenActive()) {
          if (playerCard.requestFullscreen) {
            playerCard.requestFullscreen().catch(() => {});
          } else if (playerCard.webkitRequestFullscreen) {
            playerCard.webkitRequestFullscreen();
          } else if (video.webkitEnterFullscreen) {
            video.webkitEnterFullscreen();
          }
        } else if (document.exitFullscreen) {
          document.exitFullscreen().catch(() => {});
        } else if (document.webkitExitFullscreen) {
          document.webkitExitFullscreen();
        }
      };

      const updateBufferedBar = () => {
        const dur = getDuration();
        if (!video.buffered || video.buffered.length === 0) return;
        const rawCur = video.currentTime || 0;
        let maxRawEnd = 0;
        for (let i = 0; i < video.buffered.length; i += 1) {
          const s = video.buffered.start(i);
          const e = video.buffered.end(i);
          if (rawCur >= s - 1 && e > maxRawEnd) {
            maxRawEnd = e;
          } else if (e > maxRawEnd && maxRawEnd === 0) {
            maxRawEnd = e;
          }
        }
        const effectiveBufferedEnd = streamMode === 'compatible' ? streamOffsetSec + maxRawEnd : maxRawEnd;
        if (effectiveBufferedEnd > lastMaxBufferedEnd + 0.05) {
          lastMaxBufferedEnd = effectiveBufferedEnd;
          lastBufferedAdvanceMs = Date.now();
        }
        if (dur > 0) {
          const pct = Math.min(100, Math.max(0, (effectiveBufferedEnd / dur) * 100));
          seekBuffered.style.width = pct.toFixed(2) + '%';
        }
      };

      const updateTimelineProgress = (timeSec) => {
        const dur = getDuration();
        curSpan.textContent = formatTime(timeSec);
        if (dur > 0) {
          durSpan.textContent = formatTime(dur);
          const ratio = Math.min(1, Math.max(0, timeSec / dur));
          seekInput.value = String(Math.round(ratio * 1000));
          seekPlayed.style.width = (ratio * 100).toFixed(2) + '%';
        }
      };

      const seekToAbsolute = (targetSec) => {
        const dur = getDuration();
        const clamped = Math.max(0, dur > 0 ? Math.min(dur, targetSec) : targetSec);
        savedResumeTime = clamped;
        updateTimelineProgress(clamped);
        if (streamMode === 'compatible') {
          loadStreamSourceAt(clamped, desiredPlay || !video.paused);
        } else {
          video.currentTime = clamped;
        }
        revealControls();
      };

      const seekRelative = (deltaSec) => {
        seekToAbsolute(getEffectiveTime() + deltaSec);
      };

      centerPlay.addEventListener('click', (e) => {
        e.stopPropagation();
        togglePlay();
      });
      playBtn.addEventListener('click', togglePlay);
      video.addEventListener('click', () => togglePlay());
      video.addEventListener('dblclick', () => toggleFullscreen());

      playerCard.addEventListener('mousemove', revealControls);
      playerCard.addEventListener('mousedown', revealControls);
      playerCard.addEventListener('touchstart', revealControls, { passive: true });
      controls.addEventListener('mouseenter', () => {
        pointerInsideControls = true;
        revealControls();
      });
      controls.addEventListener('mouseleave', () => {
        pointerInsideControls = false;
        scheduleHideControls();
      });

      document.addEventListener('fullscreenchange', syncFullscreenUi);
      document.addEventListener('webkitfullscreenchange', syncFullscreenUi);

      playerCard.addEventListener('keydown', (e) => {
        if (e.target && e.target.tagName === 'INPUT' && e.target !== seekInput) return;
        switch (e.key) {
          case ' ':
          case 'k':
          case 'K':
            e.preventDefault();
            togglePlay();
            break;
          case 'ArrowLeft':
          case 'j':
          case 'J':
            e.preventDefault();
            seekRelative(-10);
            break;
          case 'ArrowRight':
          case 'l':
          case 'L':
            e.preventDefault();
            seekRelative(10);
            break;
          case 'ArrowUp':
            e.preventDefault();
            video.muted = false;
            video.volume = Math.min(1, video.volume + 0.1);
            syncAudioUi();
            revealControls();
            break;
          case 'ArrowDown':
            e.preventDefault();
            video.volume = Math.max(0, video.volume - 0.1);
            if (video.volume === 0) video.muted = true;
            syncAudioUi();
            revealControls();
            break;
          case 'm':
          case 'M':
            e.preventDefault();
            muteBtn.click();
            break;
          case 'f':
          case 'F':
            e.preventDefault();
            toggleFullscreen();
            break;
        }
      });

      video.addEventListener('play', () => {
        desiredPlay = true;
        syncPlayState();
      });
      video.addEventListener('playing', () => {
        if (stallTimer) { clearTimeout(stallTimer); stallTimer = null; }
        if (rebufferTimer) { clearInterval(rebufferTimer); rebufferTimer = null; }
        isAdaptiveRebuffering = false;
        bufferingPill.classList.remove('visible');
        hideOverlay();
        setBadge('live', 'Live Stream', true);
        reloadAttempt = 0;
        smoothPlayCheckMs = Date.now();
        syncPlayState();
      });
      video.addEventListener('pause', () => {
        if (!isAdaptiveRebuffering) {
          if (stallTimer) { clearTimeout(stallTimer); stallTimer = null; }
          bufferingPill.classList.remove('visible');
        }
        syncPlayState();
      });

      video.addEventListener('loadedmetadata', () => {
        hasLoadedMetadata = true;
        enableFirstAudioTrack();
        const dur = getDuration();
        if (dur > 0) {
          durSpan.textContent = formatTime(dur);
        }
        emitDiag('loaded_metadata', {
          mode: streamMode,
          durSec: dur.toFixed(1),
          audioTracksCount: video.audioTracks ? video.audioTracks.length : -1,
          detail: (video.videoWidth || 0) + 'x' + (video.videoHeight || 0),
        });
        updateMediaBadges();
        updateBufferedBar();
      });

      video.addEventListener('progress', updateBufferedBar);

      video.addEventListener('timeupdate', () => {
        const eff = getEffectiveTime();
        if (eff > 0) {
          savedResumeTime = eff;
        }
        updateBufferedBar();
        if (!isSeeking) {
          updateTimelineProgress(eff);
        }

        if (bufferingPill.classList.contains('visible') && !video.paused && video.readyState >= 3) {
          bufferingPill.classList.remove('visible');
        }

        if (!audioHealthReported && !video.paused && video.currentTime >= 3.0) {
          audioHealthReported = true;
          emitDiag('audio_health', {
            mode: streamMode,
            timeSec: eff.toFixed(1),
            aheadSec: getBufferedAheadSec().toFixed(2),
            audioTracksCount: video.audioTracks ? video.audioTracks.length : -1,
            decodedAudioBytes:
              typeof video.webkitAudioDecodedByteCount === 'number' ? video.webkitAudioDecodedByteCount : -1,
            detail: 'muted=' + video.muted + ',vol=' + video.volume.toFixed(2),
          });
        }

        // Gradually relax adaptive rebuffer target during sustained smooth playback
        if (!video.paused && !isAdaptiveRebuffering && Date.now() - smoothPlayCheckMs >= 45000) {
          smoothPlayCheckMs = Date.now();
          adaptiveTargetSec = Math.max(2.5, adaptiveTargetSec - 0.5);
        }

        // Detect silent unsupported audio codec (e.g. AC-3 / DTS if probe timed out or FFmpeg unavailable)
        if (
          streamMode === 'direct' &&
          !audioWarningShown &&
          !video.paused &&
          !video.muted &&
          video.volume > 0 &&
          video.currentTime - lastAudioProgressCheckTime >= 2.5
        ) {
          lastAudioProgressCheckTime = video.currentTime;
          const noTracks = video.audioTracks && video.audioTracks.length === 0;
          const zeroDecoded =
            typeof video.webkitAudioDecodedByteCount === 'number' &&
            video.webkitAudioDecodedByteCount === 0 &&
            video.currentTime >= 2.5;
          if (noTracks || zeroDecoded) {
            silentAudioDetected = true;
            emitDiag('silent_audio_detected', {
              mode: streamMode,
              timeSec: eff.toFixed(1),
              audioTracksCount: video.audioTracks ? video.audioTracks.length : -1,
              decodedAudioBytes:
                typeof video.webkitAudioDecodedByteCount === 'number' ? video.webkitAudioDecodedByteCount : -1,
              ffmpegAvailable: mediaInfo ? Boolean(mediaInfo.ffmpegAvailable) : false,
              probed: mediaInfo ? Boolean(mediaInfo.probed) : false,
            });
            if (mediaInfo && mediaInfo.ffmpegAvailable) {
              audioWarningShown = true;
              streamMode = 'compatible';
              updateMediaBadges();
              loadStreamSourceAt(eff, true);
            } else if (!mediaInfo) {
              if (!probeInFlight) {
                fetchMediaProbe(true);
              }
            } else {
              audioWarningShown = true;
              showAudioHint(
                'Silent audio codec detected (AC-3/DTS). Install FFmpeg on relay or run via Docker for auto AAC audio.',
                'Dismiss',
                hideAudioHint,
              );
            }
          }
        }
      });

      video.addEventListener('ended', () => {
        const dur = getDuration();
        const eff = getEffectiveTime();
        if (desiredPlay && dur > 0 && eff < dur - 4.0) {
          emitDiag('ended_early', {
            mode: streamMode,
            timeSec: eff.toFixed(1),
            durSec: dur.toFixed(1),
          });
          // Stream ended prematurely (e.g. proxy timeout or brief host drop); preserve position & resume
          savedResumeTime = eff;
          pollReconnect(false);
          return;
        }
        desiredPlay = false;
        isAdaptiveRebuffering = false;
        bufferingPill.classList.remove('visible');
        syncPlayState();
      });

      seekTrackWrap.addEventListener('mousemove', (e) => {
        const dur = getDuration();
        if (dur <= 0) return;
        const rect = seekTrackWrap.getBoundingClientRect();
        const ratio = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width));
        seekTooltip.textContent = formatTime(ratio * dur);
        seekTooltip.style.left = (ratio * 100).toFixed(2) + '%';
        seekTooltip.classList.add('ready');
      });
      seekTrackWrap.addEventListener('mouseleave', () => {
        seekTooltip.classList.remove('ready');
      });

      seekInput.addEventListener('input', () => {
        isSeeking = true;
        revealControls();
        const dur = getDuration();
        if (dur > 0) {
          const ratio = Number(seekInput.value) / 1000;
          curSpan.textContent = formatTime(ratio * dur);
          seekPlayed.style.width = (ratio * 100).toFixed(2) + '%';
        }
      });

      const commitSeek = () => {
        const dur = getDuration();
        if (dur > 0 && isSeeking) {
          const target = (Number(seekInput.value) / 1000) * dur;
          isSeeking = false;
          seekToAbsolute(target);
        } else {
          isSeeking = false;
        }
        scheduleHideControls();
      };

      seekInput.addEventListener('change', commitSeek);
      seekInput.addEventListener('pointercancel', () => { isSeeking = false; });
      seekInput.addEventListener('blur', () => { isSeeking = false; });

      muteBtn.addEventListener('click', () => {
        if (video.muted || video.volume === 0) {
          video.muted = false;
          if (video.volume === 0) {
            video.volume = lastNonZeroVolume > 0 ? lastNonZeroVolume : 1;
          }
          hideAudioHint();
        } else {
          if (video.volume > 0) lastNonZeroVolume = video.volume;
          video.muted = true;
        }
        syncAudioUi();
        revealControls();
      });

      volInput.addEventListener('input', () => {
        const v = Number(volInput.value);
        video.volume = v;
        if (v > 0) {
          lastNonZeroVolume = v;
          video.muted = false;
          hideAudioHint();
        } else {
          video.muted = true;
        }
        syncAudioUi();
        revealControls();
      });

      video.addEventListener('volumechange', syncAudioUi);
      fsBtn.addEventListener('click', toggleFullscreen);

      const pollReconnect = async (isMediaCodecCandidate = false, activeGen = ++pollGeneration) => {
        if (activeGen !== pollGeneration) return;
        try {
          const res = await fetch('/api/session/' + encodeURIComponent(INITIAL.token) + '/status', { cache: 'no-store' });
          if (activeGen !== pollGeneration) return;
          const info = await res.json();
          if (info.status === 'live') {
            if (isMediaCodecCandidate && !hasLoadedMetadata && reloadAttempt >= 2) {
              if (streamMode === 'compatible' && !forceH264VideoFallback && mediaInfo && mediaInfo.ffmpegAvailable) {
                forceH264VideoFallback = true;
                hideOverlay();
                loadStreamSourceAt(savedResumeTime, true);
                return;
              }
              setBadge('', 'Unsupported Codec', false);
              showOverlay(
                'Unsupported Video Format',
                'Your browser cannot decode this video format or codec while streaming. Try Chrome/Edge or use an MP4 (H.264/AAC) file.',
                true,
              );
              return;
            }
            hideOverlay();
            setBadge('live', 'Live Stream', true);
            loadStreamSourceAt(savedResumeTime, desiredPlay || !video.paused);
            return;
          }
          if (info.status === 'expired') {
            clearTimers();
            renderStateCard('expired');
            return;
          }
          if (info.status === 'offline') {
            clearTimers();
            renderStateCard('offline');
            return;
          }
          setBadge('reconnecting', 'Reconnecting', true);
          showOverlay('Connection Lost', 'The host network was interrupted. Attempting to resume stream…', true);
        } catch (_) {
          if (activeGen !== pollGeneration) return;
          setBadge('reconnecting', 'Reconnecting', true);
          showOverlay('Network Unreachable', 'Unable to reach the relay server. Retrying automatically…', true);
        }
        const delayMs = Math.min(5000, 1500 + reloadAttempt * 500);
        reconnectTimer = setTimeout(() => pollReconnect(isMediaCodecCandidate, activeGen), delayMs);
      };

      const startAdaptiveRebuffer = () => {
        if (!desiredPlay || isSeeking || video.paused) return;
        const dur = getDuration();
        const cur = getEffectiveTime();
        if (dur > 0 && dur - cur <= 1.5) return;

        // Keep Chrome's <video> active (never call video.pause()) so HTTP/TCP reads stay at full speed
        // without triggering false downstream socket backpressure on the relay.
        const ahead = getBufferedAheadSec();
        bufferingPill.classList.add('visible');
        bufferingText.textContent =
          ahead > 0.05 ? 'Buffering (' + ahead.toFixed(1) + 's cached)…' : 'Buffering stream…';

        const now = Date.now();
        if (now - lastStallTelemetryAt >= 2000) {
          lastStallTelemetryAt = now;
          emitDiag('buffering_wait', {
            mode: streamMode,
            timeSec: cur.toFixed(1),
            aheadSec: ahead.toFixed(2),
          });
        }
      };

      const scheduleStallCheck = () => {
        if (!desiredPlay || video.paused) return;
        const ahead = getBufferedAheadSec();
        if (ahead < 0.75) {
          startAdaptiveRebuffer();
        } else {
          bufferingPill.classList.add('visible');
          bufferingText.textContent = 'Buffering stream…';
        }
        if (stallTimer) return;
        const checkTick = async () => {
          stallTimer = null;
          if (!desiredPlay || video.paused || video.readyState >= 3) {
            bufferingPill.classList.remove('visible');
            return;
          }
          try {
            const res = await fetch('/api/session/' + encodeURIComponent(INITIAL.token) + '/status', { cache: 'no-store' });
            const info = await res.json();
            if (info.status === 'reconnecting') {
              clearTimers();
              setBadge('reconnecting', 'Reconnecting', true);
              showOverlay('Connection Lost', 'The host network was interrupted. Attempting to resume stream…', true);
              pollReconnect(false);
              return;
            }
            if (info.status === 'expired') {
              clearTimers();
              renderStateCard('expired');
              return;
            }
            if (info.status === 'offline') {
              clearTimers();
              renderStateCard('offline');
              return;
            }
            // Only reconnect stream if zero bytes progressed for >30s while actively waiting for data
            if (
              !video.paused &&
              video.readyState < 3 &&
              getBufferedAheadSec() < 1.0 &&
              Date.now() - lastBufferedAdvanceMs >= 30000
            ) {
              bufferingText.textContent = 'Reconnecting stream…';
              loadStreamSourceAt(getEffectiveTime(), true);
              return;
            }
            stallTimer = setTimeout(checkTick, 4000);
          } catch (_) {
            stallTimer = setTimeout(checkTick, 4000);
          }
        };
        stallTimer = setTimeout(checkTick, 4000);
      };

      video.addEventListener('waiting', scheduleStallCheck);
      video.addEventListener('stalled', scheduleStallCheck);
      video.addEventListener('canplay', () => {
        bufferingPill.classList.remove('visible');
      });

      video.addEventListener('error', () => {
        clearTimers();
        isAdaptiveRebuffering = false;
        const code = video.error ? video.error.code : 0;
        const isCodecCandidate = (code === 3 || code === 4) && !hasLoadedMetadata;
        emitDiag('video_error', {
          mode: streamMode,
          code,
          timeSec: getEffectiveTime().toFixed(1),
          detail: (video.error && video.error.message) || (isCodecCandidate ? 'codec_candidate' : 'stream_error'),
        });
        setBadge('reconnecting', 'Reconnecting', true);
        if (!isCodecCandidate) {
          showOverlay('Connection Lost', 'The stream connection was interrupted. Checking host status…', true);
        }
        pollReconnect(isCodecCandidate);
      });

      ovBtn.addEventListener('click', () => {
        clearTimers();
        pollReconnect(false);
      });

      qualitySelect.addEventListener('change', () => {
        const cur = getEffectiveTime() > 0.25 ? getEffectiveTime() : savedResumeTime;
        const shouldPlay = desiredPlay || !video.paused;
        selectedQuality = qualitySelect.value;
        const needsServerStream =
          selectedQuality !== '' ||
          silentAudioDetected ||
          selectedAudioIndex !== (mediaInfo ? mediaInfo.defaultAudioIndex : 0) ||
          Boolean(mediaInfo && mediaInfo.needsAudioTranscode);
        streamMode = needsServerStream ? 'compatible' : 'direct';
        renderAudioTrackMenu();
        updateMediaBadges();
        // Before the first load finishes, the pending load picks the new setting up by itself.
        if (streamInitialized) loadStreamSourceAt(cur, shouldPlay);
      });

      syncAudioUi();
      syncPlayState();

      const applyProbeResult = (info, allowHotSwitch) => {
        if (!info) return;
        mediaInfo = info;
        qualitySelect.style.display = info.ffmpegAvailable ? '' : 'none';
        selectedAudioIndex = Number.isInteger(info.defaultAudioIndex) ? info.defaultAudioIndex : 0;
        if (info.durationSeconds > 0) {
          durSpan.textContent = formatTime(info.durationSeconds);
        }
        const shouldUseCompatible =
          (info.needsAudioTranscode || silentAudioDetected || selectedQuality !== '') && info.ffmpegAvailable;
        if (shouldUseCompatible) {
          if (allowHotSwitch && streamInitialized && streamMode !== 'compatible') {
            const resumePos = getEffectiveTime() > 0.25 ? getEffectiveTime() : savedResumeTime;
            const shouldPlay = desiredPlay || !video.paused;
            streamMode = 'compatible';
            renderAudioTrackMenu();
            updateMediaBadges();
            emitDiag('late_probe_switch', {
              timeSec: resumePos.toFixed(1),
              probed: Boolean(info.probed),
              audioCodec:
                info.audioTracks && info.audioTracks[selectedAudioIndex]
                  ? info.audioTracks[selectedAudioIndex].codec
                  : 'unknown',
            });
            loadStreamSourceAt(resumePos, shouldPlay);
            return;
          }
          streamMode = 'compatible';
        } else if (info.needsAudioTranscode && !info.ffmpegAvailable) {
          showAudioHint(
            info.reason || 'Unsupported browser audio codec (AC-3/DTS). Install FFmpeg on relay for AAC transcoding.',
            'Dismiss',
            hideAudioHint,
          );
        }
        renderAudioTrackMenu();
        updateMediaBadges();
      };

      function fetchMediaProbe(hotSwitchOnComplete) {
        const startedAt = Date.now();
        probeInFlight = true;
        return fetch('/api/session/' + encodeURIComponent(INITIAL.token) + '/media', { cache: 'no-store' })
          .then((r) => (r.ok ? r.json() : null))
          .then((resInfo) => {
            probeInFlight = false;
            if (resInfo && hotSwitchOnComplete) {
              emitDiag('probe_late_settled', {
                elapsedMs: Date.now() - startedAt,
                probed: Boolean(resInfo.probed),
                ffmpegAvailable: Boolean(resInfo.ffmpegAvailable),
                needsAudioTranscode: Boolean(resInfo.needsAudioTranscode),
                videoCodec: resInfo.video ? resInfo.video.codec : 'none',
                audioCodec: resInfo.audioTracks && resInfo.audioTracks[0] ? resInfo.audioTracks[0].codec : 'none',
              });
              applyProbeResult(resInfo, true);
            }
            if ((!resInfo || !resInfo.probed) && probeRetryCount < 1 && streamMode === 'direct') {
              probeRetryCount += 1;
              setTimeout(() => {
                if (streamMode === 'direct' && !probeInFlight) {
                  emitDiag('probe_retry', { attempt: probeRetryCount });
                  fetchMediaProbe(true);
                }
              }, 4000);
            }
            return resInfo;
          })
          .catch(() => {
            probeInFlight = false;
            if (probeRetryCount < 1 && streamMode === 'direct') {
              probeRetryCount += 1;
              setTimeout(() => {
                if (streamMode === 'direct' && !probeInFlight) {
                  emitDiag('probe_retry', { attempt: probeRetryCount });
                  fetchMediaProbe(true);
                }
              }, 4000);
            }
            return null;
          });
      }

      // Inspect media codecs first (8s initial budget) and still hot-switch if a slower probe settles late
      (async () => {
        const probeStartedAt = Date.now();
        let raceSettled = false;
        try {
          bufferingPill.classList.add('visible');
          bufferingText.textContent = 'Checking audio & video format…';
          const probePromise = fetchMediaProbe(false).then((resInfo) => {
            if (raceSettled && resInfo) {
              emitDiag('probe_late_settled', {
                elapsedMs: Date.now() - probeStartedAt,
                probed: Boolean(resInfo.probed),
                ffmpegAvailable: Boolean(resInfo.ffmpegAvailable),
                needsAudioTranscode: Boolean(resInfo.needsAudioTranscode),
                videoCodec: resInfo.video ? resInfo.video.codec : 'none',
                audioCodec: resInfo.audioTracks && resInfo.audioTracks[0] ? resInfo.audioTracks[0].codec : 'none',
              });
              applyProbeResult(resInfo, true);
            }
            return resInfo;
          });
          const timeoutPromise = new Promise((resolve) => setTimeout(() => resolve(null), 8000));
          const info = await Promise.race([probePromise, timeoutPromise]);
          raceSettled = true;
          if (info) {
            applyProbeResult(info, false);
          }
          emitDiag('probe_result', {
            timedOut: !info,
            elapsedMs: Date.now() - probeStartedAt,
            mode: streamMode,
            probed: info ? Boolean(info.probed) : false,
            ffmpegAvailable: info ? Boolean(info.ffmpegAvailable) : false,
            needsAudioTranscode: info ? Boolean(info.needsAudioTranscode) : false,
            videoCodec: info && info.video ? info.video.codec : 'none',
            audioCodec: info && info.audioTracks && info.audioTracks[0] ? info.audioTracks[0].codec : 'none',
          });
        } catch (_) {
          // Fallback to direct stream
        } finally {
          bufferingPill.classList.remove('visible');
          loadStreamSourceAt(0, desiredPlay);
        }
      })();
    }

    async function checkStatusAndRender() {
      try {
        const res = await fetch('/api/session/' + encodeURIComponent(INITIAL.token) + '/status', { cache: 'no-store' });
        const data = await res.json();
        if (data.status === 'live') {
          renderPlayer();
        } else if (data.status === 'reconnecting') {
          renderStateCard('reconnecting');
        } else if (data.status === 'offline') {
          renderStateCard('offline');
        } else {
          renderStateCard('expired');
        }
      } catch (_) {
        renderStateCard('reconnecting', 'Network Unreachable', 'Could not reach the relay server. Retrying automatically…');
      }
    }

    if (INITIAL.status === 'live') {
      renderPlayer();
    } else if (INITIAL.status === 'reconnecting') {
      renderStateCard('reconnecting');
    } else if (INITIAL.status === 'offline') {
      renderStateCard('offline');
    } else {
      renderStateCard('expired');
    }
  </script>
</body>
</html>`;
}
