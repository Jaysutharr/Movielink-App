import type { WebSocket } from 'ws';
import type { ActiveTranscodeHandle, MediaProbeResult } from '../media/MediaTranscoder.js';
import { RangeChunkCache } from '../proxy/RangeChunkCache.js';
import type { MovieMetadata } from '../ws/protocol.js';
import { generateHostSecret, generateSessionToken, isValidTokenFormat, timingSafeSecretEqual } from '../security/tokens.js';

export type SessionStatus = 'live' | 'reconnecting' | 'offline' | 'expired';

export interface ActiveStreamHandle {
  requestId: string;
  onData: (chunk: Buffer) => void;
  onEnd: () => void;
  onError: (message: string) => void;
  abort: (reason: string) => void;
}

export interface SessionRecord {
  token: string;
  hostSecret: string;
  movie: MovieMetadata;
  status: SessionStatus;
  createdAt: number;
  expiresAt: number;
  offlineAt: number | null;
  ws: WebSocket | null;
  graceTimer: NodeJS.Timeout | null;
  activeStreams: Map<string, ActiveStreamHandle>;
  activeTranscodes: Map<string, ActiveTranscodeHandle>;
  cache: RangeChunkCache;
  mediaProbe: MediaProbeResult | null;
  mediaProbePromise: Promise<MediaProbeResult> | null;
  liveWaiters: Set<(session: SessionRecord | undefined) => void>;
}

const MAX_EXPIRED_TOKENS = 10_000;

export class SessionManager {
  private readonly sessions = new Map<string, SessionRecord>();
  private readonly expiredTokens = new Map<string, number>();
  private readonly cleanupInterval: NodeJS.Timeout;

  constructor(
    private readonly maxSessions: number,
    private readonly sessionTtlMs: number,
    private readonly reconnectGraceMs: number,
    private readonly offlineSessionTtlMs = 10 * 60 * 1000,
    cleanupIntervalMs = 60_000,
    private readonly cacheBlockBytes = 256 * 1024,
    private readonly sessionCacheBytes = 16 * 1024 * 1024,
  ) {
    this.cleanupInterval = setInterval(() => this.pruneExpired(), cleanupIntervalMs);
    this.cleanupInterval.unref();
  }

  createSession(ws: WebSocket, movie: MovieMetadata): SessionRecord | null {
    this.pruneExpired();
    if (this.sessions.size >= this.maxSessions) {
      return null;
    }

    const token = generateSessionToken();
    const hostSecret = generateHostSecret();
    const now = Date.now();
    const record: SessionRecord = {
      token,
      hostSecret,
      movie,
      status: 'live',
      createdAt: now,
      expiresAt: now + this.sessionTtlMs,
      offlineAt: null,
      ws,
      graceTimer: null,
      activeStreams: new Map(),
      activeTranscodes: new Map(),
      cache: new RangeChunkCache(this.cacheBlockBytes, this.sessionCacheBytes),
      mediaProbe: null,
      mediaProbePromise: null,
      liveWaiters: new Set(),
    };
    this.sessions.set(token, record);
    return record;
  }

  reconnectSession(token: string, hostSecret: string, ws: WebSocket): SessionRecord | null {
    this.pruneExpired();
    if (!isValidTokenFormat(token)) return null;
    const session = this.sessions.get(token);
    if (!session || session.status === 'expired') return null;
    if (!timingSafeSecretEqual(session.hostSecret, hostSecret)) return null;

    if (session.graceTimer) {
      clearTimeout(session.graceTimer);
      session.graceTimer = null;
    }
    session.offlineAt = null;
    session.ws = ws;
    session.status = 'live';
    this.resolveLiveWaiters(session, session);
    return session;
  }

  getSession(token: string): SessionRecord | undefined {
    this.pruneExpired();
    if (!isValidTokenFormat(token)) return undefined;
    return this.sessions.get(token);
  }

  async waitForLive(token: string, timeoutMs: number): Promise<SessionRecord | undefined> {
    const existing = this.getSession(token);
    if (!existing) return undefined;
    if (existing.status === 'live' && existing.ws) return existing;
    if (existing.status !== 'reconnecting' || timeoutMs <= 0) return undefined;

    return new Promise((resolve) => {
      let settled = false;
      const onResolve = (rec: SessionRecord | undefined) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        existing.liveWaiters.delete(onResolve);
        resolve(rec);
      };
      const timer = setTimeout(() => onResolve(undefined), timeoutMs);
      timer.unref?.();
      existing.liveWaiters.add(onResolve);
    });
  }

  getStatus(token: string): SessionStatus {
    this.pruneExpired();
    if (!isValidTokenFormat(token)) return 'expired';
    const active = this.sessions.get(token);
    if (active) return active.status;
    if (this.expiredTokens.has(token)) return 'expired';
    return 'expired';
  }

  markHostDisconnected(token: string, ws: WebSocket): void {
    const session = this.sessions.get(token);
    if (!session || session.ws !== ws) return;

    session.ws = null;
    session.status = 'reconnecting';
    for (const stream of session.activeStreams.values()) {
      stream.abort('Host connection interrupted');
    }
    session.activeStreams.clear();
    for (const transcode of session.activeTranscodes.values()) {
      transcode.kill();
    }
    session.activeTranscodes.clear();

    if (session.graceTimer) {
      clearTimeout(session.graceTimer);
    }
    session.graceTimer = setTimeout(() => {
      const current = this.sessions.get(token);
      if (current && current.ws === null) {
        current.status = 'offline';
        current.offlineAt = Date.now();
        current.graceTimer = null;
        this.resolveLiveWaiters(current, undefined);
      }
    }, this.reconnectGraceMs);
  }

  stopSession(token: string): boolean {
    const session = this.sessions.get(token);
    if (!session) return false;

    if (session.graceTimer) {
      clearTimeout(session.graceTimer);
      session.graceTimer = null;
    }
    for (const stream of session.activeStreams.values()) {
      stream.abort('Host stopped the streaming session');
    }
    session.activeStreams.clear();
    for (const transcode of session.activeTranscodes.values()) {
      transcode.kill();
    }
    session.activeTranscodes.clear();
    session.cache.clear();
    session.status = 'expired';
    session.ws = null;
    this.resolveLiveWaiters(session, undefined);
    this.sessions.delete(token);
    this.recordExpiredToken(token);
    return true;
  }

  activeCount(): number {
    this.pruneExpired();
    return this.sessions.size;
  }

  closeAll(): void {
    clearInterval(this.cleanupInterval);
    for (const token of Array.from(this.sessions.keys())) {
      this.stopSession(token);
    }
  }

  pruneExpired(now = Date.now()): void {
    for (const [token, session] of this.sessions.entries()) {
      const isTtlExpired = now >= session.expiresAt;
      const isAbandonedOffline =
        session.status === 'offline' &&
        session.offlineAt !== null &&
        now - session.offlineAt >= this.offlineSessionTtlMs;
      if (isTtlExpired || isAbandonedOffline) {
        this.stopSession(token);
      }
    }
    for (const [token, until] of this.expiredTokens.entries()) {
      if (now >= until) {
        this.expiredTokens.delete(token);
      }
    }
  }

  private resolveLiveWaiters(session: SessionRecord, value: SessionRecord | undefined): void {
    for (const waiter of Array.from(session.liveWaiters)) {
      waiter(value);
    }
    session.liveWaiters.clear();
  }

  private recordExpiredToken(token: string): void {
    if (this.expiredTokens.size >= MAX_EXPIRED_TOKENS) {
      const oldestKey = this.expiredTokens.keys().next().value;
      if (oldestKey !== undefined) {
        this.expiredTokens.delete(oldestKey);
      }
    }
    this.expiredTokens.set(token, Date.now() + this.sessionTtlMs);
  }
}
