// One command: starts the Cloudflare tunnel and the MovieLink server, then prints what to type in the app.
import { spawn, spawnSync } from 'node:child_process';
import { existsSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const port = Number(process.env.PORT) || 8080;
const isTermux = Boolean(process.env.TERMUX_VERSION);

// Use a .exe dropped into this folder (Windows), otherwise whatever is on PATH.
const tool = (name) => (existsSync(path.join(here, `${name}.exe`)) ? path.join(here, `${name}.exe`) : name);

const serverEntry = path.join(here, 'dist', 'src', 'server.js');
if (!existsSync(serverEntry)) {
  console.error('Server is not built yet. Run:  npm install  and then  npm run build');
  process.exit(1);
}
const { startRelayServer } = await import('./dist/src/server.js');

process.env.FFMPEG_PATH ||= tool('ffmpeg');
process.env.FFPROBE_PATH ||= tool('ffprobe');
if (spawnSync(process.env.FFMPEG_PATH, ['-version'], { stdio: 'ignore' }).status !== 0) {
  console.warn('WARNING: ffmpeg not found. The 720p/480p options and MKV audio will not work until you install it.');
}

let tunnel = null;
function openTunnel() {
  return new Promise((resolve, reject) => {
    tunnel = spawn(tool('cloudflared'), ['tunnel', '--url', `http://127.0.0.1:${port}`], {
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    let log = '';
    const timer = setTimeout(() => reject(new Error(`No tunnel address after 60s.\n${log.slice(-800)}`)), 60_000);
    const read = (chunk) => {
      log = (log + chunk).slice(-4000);
      const match = log.match(/https:\/\/(?!api\.)[a-z0-9-]+\.trycloudflare\.com/);
      if (match) {
        clearTimeout(timer);
        resolve(match[0]);
      }
    };
    tunnel.stdout.on('data', read);
    tunnel.stderr.on('data', read);
    tunnel.on('error', () => {
      clearTimeout(timer);
      reject(new Error('cloudflared not found. Install it, or put cloudflared.exe in this folder.'));
    });
    tunnel.on('exit', (code) => {
      clearTimeout(timer);
      reject(new Error(`cloudflared stopped (code ${code}).\n${log.slice(-800)}`));
    });
  });
}

function wifiAddresses() {
  try {
    return Object.entries(os.networkInterfaces())
      .filter(([name]) => !/vethernet|virtualbox|vmware|wsl|docker|hyper-v/i.test(name))
      .flatMap(([, list]) => list ?? [])
      .filter((i) => i.family === 'IPv4' && !i.internal)
      .map((i) => i.address)
      .filter((a) => /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(a))
      .sort((a, b) => Number(b.startsWith('192.168.')) - Number(a.startsWith('192.168.')));
  } catch {
    return [];
  }
}

try {
  // Set PUBLIC_BASE_URL yourself if you already run your own tunnel or domain.
  const publicBaseUrl = process.env.PUBLIC_BASE_URL?.trim() || (await openTunnel());
  const relay = await startRelayServer({ port, publicBaseUrl });
  tunnel?.removeAllListeners('exit');
  tunnel?.on('exit', () => console.error('\nCloudflare tunnel stopped. Close this window and start again.'));

  const addresses = isTermux ? ['127.0.0.1'] : wifiAddresses();
  console.log('\n==================================================');
  console.log(' In the MovieLink app, set the Relay Endpoint to:');
  if (addresses.length) for (const a of addresses) console.log(`     http://${a}:${relay.port}`);
  else console.log(`     ${publicBaseUrl}   (no Wi-Fi address found)`);
  console.log(`\n Links for friends will start with:\n     ${publicBaseUrl}`);
  if (!isTermux) console.log('\n Phone and laptop must be on the same Wi-Fi or hotspot.');
  console.log('==================================================\n');

  const stop = async () => {
    tunnel?.removeAllListeners('exit');
    tunnel?.kill();
    await relay.close();
    process.exit(0);
  };
  process.on('SIGINT', stop);
  process.on('SIGTERM', stop);
} catch (error) {
  console.error(error.message);
  tunnel?.kill();
  process.exit(1);
}
