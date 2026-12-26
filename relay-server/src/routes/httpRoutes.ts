import type http from 'node:http';
import type { RelayConfig } from '../config/env.js';
import { diagLog, scrubLogValue } from '../logging/diagLogger.js';
import type { MediaTranscoder } from '../media/MediaTranscoder.js';
import type { StreamingProxy } from '../proxy/StreamingProxy.js';
import { extractClientIp } from '../security/proxyIp.js';
import type { SlidingRateLimiter } from '../security/rateLimiter.js';
import { isValidTokenFormat } from '../security/tokens.js';
import type { SessionManager } from '../sessions/SessionManager.js';
import { renderBrowserPlayerHtml } from './playerTemplate.js';

function isLoopbackRemote(address: string | undefined): boolean {
  if (!address) return false;
  const clean = address.startsWith('::ffff:') ? address.slice(7) : address;
  return clean === '127.0.0.1' || clean === '::1';
}

export function createHttpHandler(
  config: RelayConfig,
  sessions: SessionManager,
  proxy: StreamingProxy,
  rateLimiter: SlidingRateLimiter,
  startedAtMs: number,
  isShuttingDown: () => boolean = () => false,
  transcoder?: MediaTranscoder,
): http.RequestListener {
  return (req, res) => {
    const method = req.method ?? 'GET';
    const url = new URL(req.url ?? '/', 'http://localhost');
    const pathname = url.pathname;

    if (pathname === '/health' && (method === 'GET' || method === 'HEAD')) {
      const healthy = !isShuttingDown();
      const payload = JSON.stringify({
        ok: healthy,
        status: healthy ? 'healthy' : 'shutting_down',
        activeSessions: sessions.activeCount(),
        uptimeSec: Math.floor((Date.now() - startedAtMs) / 1000),
      });
      res.writeHead(healthy ? 200 : 503, {
        'Content-Type': 'application/json; charset=utf-8',
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
      });
      if (method === 'GET') res.end(payload);
      else res.end();
      return;
    }

    // Internal loopback-only stream path used by local ffprobe/ffmpeg (bypasses public rate limit)
    if (pathname.startsWith('/internal/stream/') && (method === 'GET' || method === 'HEAD')) {
      // cloudflared and other local tunnels connect from loopback too, so also refuse forwarded requests.
      const forwarded = req.headers['x-forwarded-for'] ?? req.headers['cf-connecting-ip'];
      if (!isLoopbackRemote(req.socket.remoteAddress) || forwarded !== undefined) {
        res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8' });
        res.end('Forbidden');
        return;
      }
      const token = pathname.slice('/internal/stream/'.length);
      void proxy.handleStreamRequest(req, res, token);
      return;
    }

    const remoteIp = extractClientIp(req, config.trustedProxyPolicy);
    if (!rateLimiter.allow(`http:${remoteIp}`)) {
      res.writeHead(429, { 'Content-Type': 'text/plain; charset=utf-8', 'Retry-After': '30' });
      res.end('Too Many Requests');
      return;
    }

    if (method !== 'GET' && method !== 'HEAD') {
      res.writeHead(405, { 'Content-Type': 'text/plain; charset=utf-8', Allow: 'GET, HEAD' });
      res.end('Method Not Allowed');
      return;
    }

    if (pathname.startsWith('/s/') || pathname.startsWith('/watch/')) {
      const token = pathname.split('/')[2] ?? '';
      const playerHeaders = {
        'Content-Type': 'text/html; charset=utf-8',
        'Cache-Control': 'no-store',
        'X-Content-Type-Options': 'nosniff',
        'Referrer-Policy': 'no-referrer',
        'Content-Security-Policy':
          "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; media-src 'self' blob:; connect-src 'self'; img-src 'self' data:; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
      };
      if (!isValidTokenFormat(token)) {
        const html = renderBrowserPlayerHtml({ token, status: 'expired' });
        res.writeHead(404, playerHeaders);
        if (method === 'GET') res.end(html);
        else res.end();
        return;
      }

      const session = sessions.getSession(token);
      const status = session ? session.status : sessions.getStatus(token);
      if (method === 'GET' && session && status === 'live' && transcoder) {
        void transcoder.probeSessionMedia(session).catch(() => {});
      }
      const html = renderBrowserPlayerHtml({
        token,
        status,
        movie: session?.movie,
      });
      const httpStatus = status === 'live' ? 200 : status === 'expired' ? 410 : 503;
      res.writeHead(httpStatus, playerHeaders);
      if (method === 'GET') res.end(html);
      else res.end();
      return;
    }

    if (pathname.startsWith('/api/session/') && pathname.endsWith('/status')) {
      const parts = pathname.split('/');
      const token = parts[3] ?? '';
      const session = isValidTokenFormat(token) ? sessions.getSession(token) : undefined;
      const status = session ? session.status : sessions.getStatus(token);
      const payload = JSON.stringify({
        status,
        filename: session?.movie.filename ?? null,
        resolution: session?.movie.resolution ?? null,
        durationSeconds: session?.movie.durationSeconds ?? 0,
      });
      res.writeHead(200, {
        'Content-Type': 'application/json; charset=utf-8',
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff',
      });
      if (method === 'GET') res.end(payload);
      else res.end();
      return;
    }

    if (pathname.startsWith('/api/session/') && pathname.endsWith('/telemetry')) {
      const parts = pathname.split('/');
      const token = parts[3] ?? '';
      const session = isValidTokenFormat(token) ? sessions.getSession(token) : undefined;
      if (!session) {
        res.writeHead(404, {
          'Content-Type': 'text/plain; charset=utf-8',
          'Cache-Control': 'no-store',
          'Referrer-Policy': 'no-referrer',
        });
        res.end('Not Found');
        return;
      }

      const ev = scrubLogValue(url.searchParams.get('ev') ?? 'unknown', 40) || 'unknown';
      const allowedKeys = [
        'mode',
        'probed',
        'timedOut',
        'ffmpegAvailable',
        'needsAudioTranscode',
        'videoCodec',
        'audioCodec',
        'aheadSec',
        'timeSec',
        'durSec',
        'adaptiveTargetSec',
        'audioTracksCount',
        'decodedAudioBytes',
        'elapsedMs',
        'code',
        'detail',
      ];
      const fields: Record<string, string> = {};
      for (const key of allowedKeys) {
        const val = url.searchParams.get(key);
        if (val !== null && val !== '') {
          fields[key] = scrubLogValue(val, 80);
        }
      }
      diagLog('browser', token, ev, fields);
      res.writeHead(204, {
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff',
      });
      res.end();
      return;
    }

    if (pathname.startsWith('/api/session/') && pathname.endsWith('/media')) {
      const parts = pathname.split('/');
      const token = parts[3] ?? '';
      const session = isValidTokenFormat(token) ? sessions.getSession(token) : undefined;
      if (!session || !transcoder) {
        res.writeHead(session ? 200 : 404, {
          'Content-Type': 'application/json; charset=utf-8',
          'Cache-Control': 'no-store',
          'Referrer-Policy': 'no-referrer',
        });
        if (method === 'GET') {
          res.end(
            JSON.stringify({
              probed: false,
              ffmpegAvailable: false,
              needsAudioTranscode: false,
              audioTracks: [],
              defaultAudioIndex: 0,
            }),
          );
        } else {
          res.end();
        }
        return;
      }

      diagLog('http', token, 'media_probe_request', { method });
      const startedAt = Date.now();
      void transcoder.probeSessionMedia(session).then((probe) => {
        diagLog('http', token, 'media_probe_response', {
          elapsedMs: Date.now() - startedAt,
          probed: probe.probed,
          ffmpegAvailable: probe.ffmpegAvailable,
          needsAudioTranscode: probe.needsAudioTranscode,
          videoCodec: probe.video?.codec ?? 'none',
          audioCodec: probe.audioTracks[0]?.codec ?? 'none',
          closedEarly: res.writableEnded || res.destroyed,
        });
        if (res.writableEnded || res.destroyed) return;
        res.writeHead(200, {
          'Content-Type': 'application/json; charset=utf-8',
          'Cache-Control': 'no-store',
          'Referrer-Policy': 'no-referrer',
          'X-Content-Type-Options': 'nosniff',
        });
        if (method === 'GET') res.end(JSON.stringify(probe));
        else res.end();
      });
      return;
    }

    if (pathname.startsWith('/stream/') && pathname.endsWith('/compatible')) {
      const parts = pathname.split('/');
      const token = parts[2] ?? '';
      if (!isValidTokenFormat(token)) {
        res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
        res.end('Not Found');
        return;
      }
      diagLog('http', token, 'compatible_stream_request', {
        method,
        start: scrubLogValue(url.searchParams.get('start') ?? '0', 16),
        audio: scrubLogValue(url.searchParams.get('audio') ?? '0', 8),
        vcodec: scrubLogValue(url.searchParams.get('vcodec') ?? 'copy', 16),
        quality: scrubLogValue(url.searchParams.get('q') ?? 'original', 8),
      });
      if (!transcoder || method === 'HEAD') {
        res.writeHead(transcoder ? 200 : 501, {
          'Content-Type': 'video/mp4',
          'Cache-Control': 'no-store',
        });
        res.end();
        return;
      }
      void transcoder.handleTranscodedStream(req, res, token, url.searchParams);
      return;
    }

    if (pathname.startsWith('/stream/')) {
      const token = pathname.slice('/stream/'.length);
      void proxy.handleStreamRequest(req, res, token);
      return;
    }

    res.writeHead(404, {
      'Content-Type': 'text/plain; charset=utf-8',
      'Cache-Control': 'no-store',
      'Referrer-Policy': 'no-referrer',
    });
    res.end('Not Found');
  };
}
