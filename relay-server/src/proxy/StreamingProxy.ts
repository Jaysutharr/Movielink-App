import crypto from 'node:crypto';
import type http from 'node:http';
import type { RelayConfig } from '../config/env.js';
import { diagLog } from '../logging/diagLogger.js';
import { isValidTokenFormat } from '../security/tokens.js';
import type { SessionManager } from '../sessions/SessionManager.js';
import type { HostWebSocketServer } from '../ws/HostWebSocketServer.js';
import { AlignedBlockCollector } from './RangeChunkCache.js';
import { parseHttpRange } from './RangeParser.js';

export class StreamingProxy {
  constructor(
    private readonly config: RelayConfig,
    private readonly sessions: SessionManager,
    private readonly wsServer: HostWebSocketServer,
  ) {}

  async handleStreamRequest(req: http.IncomingMessage, res: http.ServerResponse, token: string): Promise<void> {
    if (!isValidTokenFormat(token)) {
      this.sendPlainError(res, 404, 'Not Found');
      return;
    }

    let session = this.sessions.getSession(token);
    if (!session) {
      const status = this.sessions.getStatus(token);
      this.sendPlainError(res, status === 'expired' ? 410 : 503, status === 'expired' ? 'Link Expired' : 'Server Offline');
      return;
    }

    if (session.status === 'reconnecting') {
      if (req.destroyed || res.destroyed) return;
      const recovered = await this.sessions.waitForLive(token, this.config.reconnectingWaitMs);
      if (req.destroyed || res.destroyed) return;
      if (!recovered) {
        const curStatus = this.sessions.getStatus(token);
        this.sendPlainError(
          res,
          curStatus === 'expired' ? 410 : 503,
          curStatus === 'reconnecting' ? 'Host Reconnecting' : curStatus === 'expired' ? 'Link Expired' : 'Server Offline',
        );
        return;
      }
      session = recovered;
    }

    if (session.status !== 'live' || !session.ws) {
      this.sendPlainError(res, 503, session.status === 'reconnecting' ? 'Host Reconnecting' : 'Server Offline');
      return;
    }

    const totalSize = session.movie.fileSizeBytes;
    const rangeResult = parseHttpRange(req.headers.range, totalSize);

    if (rangeResult.kind === 'unsatisfiable') {
      res.writeHead(416, {
        'Content-Range': `bytes */${totalSize}`,
        'Accept-Ranges': 'bytes',
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
      });
      res.end();
      return;
    }

    const start = rangeResult.start;
    const end = rangeResult.end;
    const contentLength = end - start + 1;
    const safeDispositionName = session.movie.filename.replace(/["\r\n]/g, '_');

    const headers: http.OutgoingHttpHeaders = {
      'Content-Type': session.movie.mimeType || 'video/mp4',
      'Accept-Ranges': 'bytes',
      'Content-Length': String(contentLength),
      'Content-Disposition': `inline; filename="${safeDispositionName}"`,
      'Cache-Control': 'no-store, no-cache, must-revalidate',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer',
    };

    const statusCode = rangeResult.kind === 'partial' ? 206 : 200;
    if (rangeResult.kind === 'partial') {
      headers['Content-Range'] = `bytes ${start}-${end}/${totalSize}`;
    }

    if (req.method === 'HEAD') {
      res.writeHead(statusCode, headers);
      res.end();
      return;
    }

    if (session.activeStreams.size >= this.config.maxStreamsPerSession) {
      res.writeHead(429, {
        'Content-Type': 'text/plain; charset=utf-8',
        'Retry-After': '5',
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
      });
      res.end('Too Many Concurrent Streams');
      return;
    }

    // Serve any leading contiguous blocks from the bounded session cache before hitting the phone
    let fetchStart = start;
    let bytesSent = 0;
    const ensureHeadersSent = () => {
      if (!res.headersSent && !res.destroyed) {
        res.writeHead(statusCode, headers);
      }
    };

    const cachedPrefix = session.cache.readContiguous(start, end);
    const cacheHitBytes = cachedPrefix ? cachedPrefix.length : 0;
    if (cachedPrefix && cachedPrefix.length > 0) {
      ensureHeadersSent();
      bytesSent += cachedPrefix.length;
      fetchStart += cachedPrefix.length;
      res.write(cachedPrefix);
      if (fetchStart > end) {
        diagLog('proxy', token, 'stream_cache_hit', {
          internal: req.url?.startsWith('/internal/') ?? false,
          start,
          end,
          bytesSent,
          cacheHitBytes,
        });
        if (!res.writableEnded && !res.destroyed) {
          res.end();
        }
        return;
      }
    }

    const requestId = crypto.randomUUID();
    const isInternal = req.url?.startsWith('/internal/') ?? false;
    const reqStartedAt = Date.now();
    let firstPhoneChunkAt: number | null = null;
    let phoneBytesReceived = 0;
    let backpressurePauseCount = 0;
    let creditGrantCount = 0;
    let lastMetricLogAt = reqStartedAt;

    const maxWindowBytes = Math.max(this.config.chunkSizeBytes * 2, this.config.streamWindowBytes);
    const fetchRemaining = Math.max(0, end - fetchStart + 1);
    const initialWindowCap = Math.min(
      maxWindowBytes,
      Math.max(this.config.chunkSizeBytes * 4, this.config.streamInitialWindowBytes),
    );
    const initialWindow = Math.min(fetchRemaining, initialWindowCap);

    const proxyBufferHighWaterMark = Math.min(
      Math.max(this.config.chunkSizeBytes * 4, 1024 * 1024),
      Math.max(16 * 1024, Math.floor(maxWindowBytes / 2)),
    );
    const creditFlushThreshold = Math.min(
      Math.max(this.config.chunkSizeBytes * 2, 128 * 1024),
      Math.max(16 * 1024, Math.floor(maxWindowBytes / 2)),
    );
    const blockCollector = new AlignedBlockCollector(session.cache, totalSize);

    let fileCursor = fetchStart;
    let currentWindow = initialWindow;
    let grantedTotal = initialWindow;
    let unacknowledgedBytes = 0;
    let backpressurePaused = false;
    let finished = false;
    let idleTimer: NodeJS.Timeout | null = null;

    diagLog('proxy', token, 'stream_open', {
      reqId: requestId.slice(0, 8),
      internal: isInternal,
      start,
      end,
      cacheHitBytes,
      activeStreams: session.activeStreams.size + 1,
      chunkSize: this.config.chunkSizeBytes,
      initialWindow,
      maxWindow: maxWindowBytes,
    });

    const clearIdleTimer = () => {
      if (idleTimer) {
        clearTimeout(idleTimer);
        idleTimer = null;
      }
    };

    const resetIdleTimer = () => {
      clearIdleTimer();
      if (finished || backpressurePaused) return;
      idleTimer = setTimeout(() => {
        cleanup(true, true, 'Stream timed out waiting for host');
      }, this.config.streamIdleTimeoutMs);
    };

    const cleanup = (notifyHostCancel: boolean, isFailure = false, errorMessage?: string) => {
      if (finished) return;
      finished = true;
      clearIdleTimer();
      session.activeStreams.delete(requestId);
      const elapsedSec = Math.max(0.001, (Date.now() - reqStartedAt) / 1000);
      diagLog('proxy', token, notifyHostCancel ? 'stream_cancelled' : isFailure ? 'stream_failed' : 'stream_done', {
        reqId: requestId.slice(0, 8),
        internal: isInternal,
        start,
        requestedBytes: contentLength,
        bytesSent,
        phoneBytesReceived,
        cacheHitBytes,
        ttfbMs: firstPhoneChunkAt ? firstPhoneChunkAt - reqStartedAt : null,
        elapsedSec: elapsedSec.toFixed(2),
        phoneMbps: ((phoneBytesReceived * 8) / elapsedSec / 1_000_000).toFixed(2),
        egressMbps: ((bytesSent * 8) / elapsedSec / 1_000_000).toFixed(2),
        targetWindowKB: Math.round(currentWindow / 1024),
        bpPauses: backpressurePauseCount,
        creditsSent: creditGrantCount,
        err: errorMessage,
      });
      if (notifyHostCancel && session.ws) {
        this.wsServer.sendControl(session.ws, {
          type: 'cancel_request',
          requestId,
        });
      }
      if (res.writableEnded || res.destroyed) return;

      if (isFailure) {
        if (!res.headersSent) {
          res.writeHead(503, {
            'Content-Type': 'text/plain; charset=utf-8',
            'Retry-After': '2',
            'Cache-Control': 'no-store',
            'Referrer-Policy': 'no-referrer',
          });
          res.end(errorMessage || 'Stream unavailable');
        } else {
          // Destroy without an Error argument so Node does not throw an unhandled error event
          res.destroy();
        }
      } else {
        res.end();
      }
    };

    const flushCreditsIfReady = () => {
      if (finished || unacknowledgedBytes <= 0 || !session.ws) return;
      unacknowledgedBytes = 0;
      if (currentWindow < maxWindowBytes && phoneBytesReceived >= currentWindow / 2) {
        currentWindow = Math.min(maxWindowBytes, currentWindow + Math.min(currentWindow, 512 * 1024));
      }
      const desiredTotal = Math.min(fetchRemaining, phoneBytesReceived + currentWindow);
      const grant = Math.max(0, desiredTotal - grantedTotal);
      if (grant <= 0) return;
      grantedTotal += grant;
      creditGrantCount += 1;
      this.wsServer.sendControl(session.ws, {
        type: 'credit_grant',
        requestId,
        bytes: grant,
      });
    };

    res.on('error', () => {
      cleanup(true, true, 'response_socket_error');
    });

    req.on('error', () => {
      cleanup(true, true, 'request_socket_error');
    });

    res.on('drain', () => {
      if (finished) return;
      backpressurePaused = false;
      flushCreditsIfReady();
      resetIdleTimer();
    });

    req.on('close', () => {
      if (!finished) {
        cleanup(true, false);
      }
    });

    res.on('close', () => {
      if (!finished) {
        cleanup(true, false);
      }
    });

    session.activeStreams.set(requestId, {
      requestId,
      onData: (chunk: Buffer) => {
        if (finished) return;
        const remaining = contentLength - bytesSent;
        if (remaining <= 0) {
          cleanup(true, false);
          return;
        }
        const now = Date.now();
        if (firstPhoneChunkAt === null) {
          firstPhoneChunkAt = now;
        }
        ensureHeadersSent();
        const slice = chunk.length > remaining ? chunk.subarray(0, remaining) : chunk;
        blockCollector.append(fileCursor, slice);
        fileCursor += slice.length;
        bytesSent += slice.length;
        phoneBytesReceived += slice.length;

        const canWriteMore = res.write(slice);
        unacknowledgedBytes += slice.length;

        // Pause host credits only when socket/response outbound buffer genuinely builds up (e.g. paused viewer or slow client).
        const socketBuffered = (res.socket?.writableLength ?? 0) + res.writableLength;
        const hasRealBackpressure = !canWriteMore && socketBuffered >= proxyBufferHighWaterMark;

        if (hasRealBackpressure) {
          if (!backpressurePaused) {
            backpressurePauseCount += 1;
          }
          backpressurePaused = true;
          clearIdleTimer();
        } else {
          backpressurePaused = false;
          resetIdleTimer();
          if (unacknowledgedBytes >= creditFlushThreshold) {
            flushCreditsIfReady();
          }
        }

        if (now - lastMetricLogAt >= 5000) {
          lastMetricLogAt = now;
          const elapsedSec = Math.max(0.001, (now - reqStartedAt) / 1000);
          diagLog('proxy', token, 'stream_progress', {
            reqId: requestId.slice(0, 8),
            internal: isInternal,
            bytesSentMB: (bytesSent / (1024 * 1024)).toFixed(2),
            phoneMbps: ((phoneBytesReceived * 8) / elapsedSec / 1_000_000).toFixed(2),
            targetWindowKB: Math.round(currentWindow / 1024),
            socketBufferedKB: Math.round(socketBuffered / 1024),
            bpPaused: backpressurePaused,
            bpPauses: backpressurePauseCount,
          });
        }

        if (bytesSent >= contentLength) {
          cleanup(false, false);
        }
      },
      onEnd: () => {
        if (bytesSent < contentLength) {
          cleanup(false, true, 'Host stream ended prematurely');
        } else {
          ensureHeadersSent();
          cleanup(false, false);
        }
      },
      onError: (message: string) => {
        cleanup(false, true, message);
      },
      abort: (reason: string) => {
        cleanup(false, true, reason);
      },
    });

    resetIdleTimer();
    const sent = this.wsServer.sendControl(session.ws, {
      type: 'range_request',
      requestId,
      start: fetchStart,
      end,
      chunkSize: this.config.chunkSizeBytes,
      windowBytes: initialWindow,
    });

    if (!sent) {
      cleanup(false, true, 'Host WebSocket disconnected');
    }
  }

  private sendPlainError(res: http.ServerResponse, code: number, message: string): void {
    if (res.headersSent || res.destroyed) return;
    const headers: http.OutgoingHttpHeaders = {
      'Content-Type': 'text/plain; charset=utf-8',
      'Cache-Control': 'no-store',
      'Referrer-Policy': 'no-referrer',
    };
    if (code === 503) {
      headers['Retry-After'] = '2';
    }
    res.writeHead(code, headers);
    res.end(message);
  }
}
