import type http from 'node:http';
import { WebSocketServer, WebSocket } from 'ws';
import type { RelayConfig } from '../config/env.js';
import { extractClientIp, isTrustedProxyIp } from '../security/proxyIp.js';
import type { SlidingRateLimiter } from '../security/rateLimiter.js';
import { timingSafeSecretEqual } from '../security/tokens.js';
import type { SessionManager } from '../sessions/SessionManager.js';
import {
  decodeBinaryFrame,
  FRAME_DATA,
  FRAME_END,
  FRAME_ERROR,
  type HostControlMessage,
  type RelayControlMessage,
} from './protocol.js';

const SUPPORTED_MIME_PREFIXES = ['video/', 'application/octet-stream'];

export class HostWebSocketServer {
  private readonly wss: WebSocketServer;

  private shuttingDown = false;

  constructor(
    server: http.Server,
    private readonly config: RelayConfig,
    private readonly sessions: SessionManager,
    private readonly rateLimiter: SlidingRateLimiter,
  ) {
    this.wss = new WebSocketServer({
      server,
      path: '/ws/host',
      maxPayload: Math.max(config.chunkSizeBytes * 2, 1024 * 1024),
    });

    this.wss.on('connection', (ws, req) => this.handleConnection(ws, req));
  }

  sendControl(ws: WebSocket, msg: RelayControlMessage): boolean {
    if (ws.readyState !== WebSocket.OPEN) return false;
    ws.send(JSON.stringify(msg));
    return true;
  }

  close(): Promise<void> {
    this.shuttingDown = true;
    for (const client of this.wss.clients) {
      if (client.readyState === WebSocket.OPEN || client.readyState === WebSocket.CONNECTING) {
        client.close(1001, 'Server shutting down');
      }
    }
    return new Promise((resolve) => {
      this.wss.close(() => resolve());
    });
  }

  private handleConnection(ws: WebSocket, req: http.IncomingMessage): void {
    if (this.shuttingDown) {
      ws.close(1001, 'Server shutting down');
      return;
    }

    const remoteIp = extractClientIp(req, this.config.trustedProxyPolicy);
    if (!this.rateLimiter.allow(`ws:${remoteIp}`)) {
      this.sendControl(ws, { type: 'error', code: 'RATE_LIMITED', message: 'Too many connections' });
      ws.close(1008, 'Rate limited');
      return;
    }

    let boundToken: string | null = null;
    let isAlive = true;

    const heartbeat = setInterval(() => {
      if (!isAlive) {
        ws.terminate();
        return;
      }
      isAlive = false;
      if (ws.readyState === WebSocket.OPEN) {
        ws.ping();
      }
    }, 20_000);

    ws.on('pong', () => {
      isAlive = true;
    });

    ws.on('message', (raw, isBinary) => {
      isAlive = true;
      if (isBinary) {
        if (!boundToken) return;
        const buf = Buffer.isBuffer(raw) ? raw : Buffer.from(raw as ArrayBuffer);
        this.handleBinaryFrame(boundToken, buf);
        return;
      }

      let parsed: HostControlMessage;
      try {
        parsed = JSON.parse(raw.toString('utf8')) as HostControlMessage;
      } catch {
        this.sendControl(ws, { type: 'error', code: 'INVALID_JSON', message: 'Malformed JSON frame' });
        return;
      }

      switch (parsed.type) {
        case 'register_session': {
          if (
            this.config.hostRegistrationKey &&
            !timingSafeSecretEqual(this.config.hostRegistrationKey, parsed.registrationKey ?? '')
          ) {
            this.sendControl(ws, {
              type: 'error',
              code: 'UNAUTHORIZED',
              message: 'Invalid host registration key',
            });
            ws.close(1008, 'Unauthorized');
            return;
          }

          if (!this.validateRegistration(parsed)) {
            this.sendControl(ws, {
              type: 'error',
              code: 'INVALID_MEDIA',
              message: 'Unsupported or invalid movie metadata',
            });
            return;
          }

          if (boundToken) {
            this.sessions.stopSession(boundToken);
          }

          const session = this.sessions.createSession(ws, {
            filename: sanitizeFilename(parsed.filename),
            mimeType: parsed.mimeType,
            fileSizeBytes: parsed.fileSizeBytes,
            durationSeconds: Math.max(0, Math.floor(parsed.durationSeconds ?? 0)),
            resolution: (parsed.resolution ?? 'HD').slice(0, 24),
          });

          if (!session) {
            this.sendControl(ws, {
              type: 'error',
              code: 'CAPACITY_REACHED',
              message: 'Relay server session capacity reached',
            });
            return;
          }

          boundToken = session.token;
          const baseUrl = this.resolvePublicBaseUrl(req);
          this.sendControl(ws, {
            type: 'session_registered',
            sessionToken: session.token,
            hostSecret: session.hostSecret,
            publicUrl: `${baseUrl}/s/${session.token}`,
            watchUrl: `${baseUrl}/s/${session.token}`,
            streamUrl: `${baseUrl}/stream/${session.token}`,
            chunkSizeBytes: this.config.chunkSizeBytes,
            windowBytes: this.config.streamWindowBytes,
          });
          break;
        }

        case 'reconnect_session': {
          if (
            this.config.hostRegistrationKey &&
            !timingSafeSecretEqual(this.config.hostRegistrationKey, parsed.registrationKey ?? '')
          ) {
            this.sendControl(ws, { type: 'error', code: 'UNAUTHORIZED', message: 'Unauthorized' });
            return;
          }
          const session = this.sessions.reconnectSession(parsed.sessionToken, parsed.hostSecret, ws);
          if (!session) {
            this.sendControl(ws, {
              type: 'error',
              code: 'SESSION_EXPIRED',
              message: 'Session no longer exists or expired',
            });
            return;
          }
          boundToken = session.token;
          const baseUrl = this.resolvePublicBaseUrl(req);
          this.sendControl(ws, {
            type: 'session_registered',
            sessionToken: session.token,
            hostSecret: session.hostSecret,
            publicUrl: `${baseUrl}/s/${session.token}`,
            watchUrl: `${baseUrl}/s/${session.token}`,
            streamUrl: `${baseUrl}/stream/${session.token}`,
            chunkSizeBytes: this.config.chunkSizeBytes,
            windowBytes: this.config.streamWindowBytes,
          });
          break;
        }

        case 'stop_session': {
          if (
            this.config.hostRegistrationKey &&
            !timingSafeSecretEqual(this.config.hostRegistrationKey, parsed.registrationKey ?? '')
          ) {
            this.sendControl(ws, { type: 'error', code: 'UNAUTHORIZED', message: 'Unauthorized' });
            return;
          }

          if (boundToken !== null) {
            if (parsed.sessionToken && parsed.sessionToken !== boundToken) {
              this.sendControl(ws, {
                type: 'error',
                code: 'UNAUTHORIZED',
                message: 'Cannot terminate another session',
              });
              return;
            }
            const active = this.sessions.getSession(boundToken);
            if (!active || active.ws !== ws) {
              this.sendControl(ws, {
                type: 'error',
                code: 'UNAUTHORIZED',
                message: 'Socket is not the active owner of this session',
              });
              boundToken = null;
              return;
            }
            if (parsed.hostSecret && !timingSafeSecretEqual(active.hostSecret, parsed.hostSecret)) {
              this.sendControl(ws, {
                type: 'error',
                code: 'UNAUTHORIZED',
                message: 'Invalid host secret',
              });
              return;
            }
            this.sessions.stopSession(boundToken);
            boundToken = null;
          } else {
            const targetToken = parsed.sessionToken;
            const session = targetToken ? this.sessions.getSession(targetToken) : undefined;
            if (!session || !timingSafeSecretEqual(session.hostSecret, parsed.hostSecret ?? '')) {
              this.sendControl(ws, {
                type: 'error',
                code: 'UNAUTHORIZED',
                message: 'Authentication required to stop session',
              });
              return;
            }
            this.sessions.stopSession(targetToken);
          }
          break;
        }

        case 'ping': {
          this.sendControl(ws, { type: 'pong', ts: parsed.ts ?? Date.now() });
          break;
        }
      }
    });

    ws.on('close', () => {
      clearInterval(heartbeat);
      if (boundToken) {
        this.sessions.markHostDisconnected(boundToken, ws);
      }
    });

    ws.on('error', () => {
      clearInterval(heartbeat);
      if (boundToken) {
        this.sessions.markHostDisconnected(boundToken, ws);
      }
    });
  }

  private handleBinaryFrame(sessionToken: string, buf: Buffer): void {
    const decoded = decodeBinaryFrame(buf);
    if (!decoded) return;

    const session = this.sessions.getSession(sessionToken);
    if (!session) return;

    const stream = session.activeStreams.get(decoded.requestId);
    if (!stream) return;

    switch (decoded.frameType) {
      case FRAME_DATA:
        stream.onData(decoded.payload);
        break;
      case FRAME_END:
        stream.onEnd();
        break;
      case FRAME_ERROR:
        stream.onError(decoded.payload.toString('utf8') || 'Host read error');
        break;
    }
  }

  private validateRegistration(msg: Extract<HostControlMessage, { type: 'register_session' }>): boolean {
    if (!msg.filename || msg.filename.length > 260) return false;
    if (!Number.isFinite(msg.fileSizeBytes) || msg.fileSizeBytes <= 0) return false;
    const mime = (msg.mimeType || '').toLowerCase();
    return SUPPORTED_MIME_PREFIXES.some((prefix) => mime.startsWith(prefix));
  }

  private resolvePublicBaseUrl(req: http.IncomingMessage): string {
    if (this.config.publicBaseUrlConfigured) {
      return this.config.publicBaseUrl;
    }
    const trustedPeer = isTrustedProxyIp(req.socket.remoteAddress, this.config.trustedProxyPolicy);
    const forwardedHost = trustedPeer ? (req.headers['x-forwarded-host'] as string | undefined) : undefined;
    const rawHost = forwardedHost?.split(',')[0]?.trim() || req.headers.host;
    const protoHeader = trustedPeer ? (req.headers['x-forwarded-proto'] as string | undefined) : undefined;
    const proto = protoHeader?.split(',')[0]?.trim() || 'https';
    return rawHost ? `${proto}://${rawHost}` : this.config.publicBaseUrl;
  }
}

function sanitizeFilename(name: string): string {
  return name.replace(/[\r\n\0/\\]/g, '_').trim().slice(0, 220) || 'movie.mp4';
}
