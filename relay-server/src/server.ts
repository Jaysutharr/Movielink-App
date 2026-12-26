import http from 'node:http';
import { loadConfig, type RelayConfig } from './config/env.js';
import { MediaTranscoder } from './media/MediaTranscoder.js';
import { StreamingProxy } from './proxy/StreamingProxy.js';
import { createHttpHandler } from './routes/httpRoutes.js';
import { SlidingRateLimiter } from './security/rateLimiter.js';
import { SessionManager } from './sessions/SessionManager.js';
import { HostWebSocketServer } from './ws/HostWebSocketServer.js';

export interface RelayServerHandle {
  server: http.Server;
  sessions: SessionManager;
  config: RelayConfig;
  port: number;
  close: () => Promise<void>;
}

export async function startRelayServer(overrides: Partial<RelayConfig> = {}): Promise<RelayServerHandle> {
  const config = loadConfig(overrides);
  const startedAtMs = Date.now();
  let shuttingDown = false;
  let closingPromise: Promise<void> | null = null;
  let actualPort = config.port;

  const sessions = new SessionManager(
    config.maxSessions,
    config.sessionTtlMs,
    config.reconnectGraceMs,
    config.offlineSessionTtlMs,
    60_000,
    config.chunkSizeBytes,
    config.sessionCacheBytes,
  );
  const rateLimiter = new SlidingRateLimiter(config.rateLimitWindowMs, config.rateLimitMaxRequests);

  let proxy!: StreamingProxy;
  const server = http.createServer((req, res) => {
    handler(req, res);
  });

  // Allow long-lived video stream responses while protecting headers against slowloris
  server.requestTimeout = 0;
  server.headersTimeout = 30_000;
  server.keepAliveTimeout = 65_000;

  const wsServer = new HostWebSocketServer(server, config, sessions, rateLimiter);
  proxy = new StreamingProxy(config, sessions, wsServer);
  const transcoder = new MediaTranscoder(config, sessions, () => `http://127.0.0.1:${actualPort}`);
  const handler = createHttpHandler(config, sessions, proxy, rateLimiter, startedAtMs, () => shuttingDown, transcoder);

  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen(config.port, () => {
      server.off('error', reject);
      resolve();
    });
  });

  const address = server.address();
  actualPort = typeof address === 'object' && address ? address.port : config.port;

  const close = () => {
    if (closingPromise) return closingPromise;
    shuttingDown = true;

    closingPromise = (async () => {
      sessions.closeAll();
      await wsServer.close();

      await new Promise<void>((resolve) => {
        const forceTimer = setTimeout(() => {
          server.closeAllConnections?.();
          resolve();
        }, config.gracefulShutdownTimeoutMs);
        forceTimer.unref();

        server.close(() => {
          clearTimeout(forceTimer);
          resolve();
        });
        server.closeIdleConnections?.();
      });
    })();

    return closingPromise;
  };

  return {
    server,
    sessions,
    config,
    port: actualPort,
    close,
  };
}
