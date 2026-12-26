import { compileTrustedProxyPolicy, type TrustedProxyPolicy } from '../security/proxyIp.js';

export interface RelayConfig {
  port: number;
  publicBaseUrl: string;
  publicBaseUrlConfigured: boolean;
  trustProxy: boolean;
  trustProxySetting: string;
  trustedProxyPolicy: TrustedProxyPolicy;
  hostRegistrationKey: string;
  maxSessions: number;
  sessionTtlMs: number;
  reconnectGraceMs: number;
  offlineSessionTtlMs: number;
  reconnectingWaitMs: number;
  chunkSizeBytes: number;
  streamWindowBytes: number;
  streamInitialWindowBytes: number;
  sessionCacheBytes: number;
  streamIdleTimeoutMs: number;
  maxStreamsPerSession: number;
  maxTranscodesPerSession: number;
  rateLimitWindowMs: number;
  rateLimitMaxRequests: number;
  gracefulShutdownTimeoutMs: number;
  ffmpegPath: string;
  ffprobePath: string;
}

function parseIntEnv(name: string, fallback: number, min = 1): number {
  const raw = process.env[name];
  if (!raw) return fallback;
  const parsed = Number.parseInt(raw, 10);
  if (!Number.isFinite(parsed) || parsed < min) return fallback;
  return parsed;
}

export function loadConfig(overrides: Partial<RelayConfig> = {}): RelayConfig {
  const envPublicBase = process.env.PUBLIC_BASE_URL?.trim();
  const rawOverrideBase = overrides.publicBaseUrl?.trim();
  const effectiveBase = (rawOverrideBase ?? envPublicBase ?? '').replace(/\/+$/, '');
  const publicBaseUrlConfigured = effectiveBase.length > 0;
  const publicBaseUrl = publicBaseUrlConfigured ? effectiveBase : 'https://localhost:8080';

  const trustProxyInput: string | boolean =
    overrides.trustProxySetting ??
    (overrides.trustProxy !== undefined ? overrides.trustProxy : (process.env.TRUST_PROXY ?? 'private'));
  const trustProxySetting =
    typeof trustProxyInput === 'boolean' ? String(trustProxyInput) : trustProxyInput.trim() || 'private';
  const trustedProxyPolicy =
    overrides.trustedProxyPolicy ?? compileTrustedProxyPolicy(trustProxyInput);

  return {
    port: overrides.port ?? parseIntEnv('PORT', 8080, 0),
    publicBaseUrl,
    publicBaseUrlConfigured: overrides.publicBaseUrlConfigured ?? publicBaseUrlConfigured,
    trustProxy: overrides.trustProxy ?? trustedProxyPolicy.enabled,
    trustProxySetting,
    trustedProxyPolicy,
    hostRegistrationKey: overrides.hostRegistrationKey ?? (process.env.HOST_REGISTRATION_KEY ?? '').trim(),
    maxSessions: overrides.maxSessions ?? parseIntEnv('MAX_SESSIONS', 100),
    sessionTtlMs: overrides.sessionTtlMs ?? parseIntEnv('SESSION_TTL_MS', 6 * 60 * 60 * 1000),
    reconnectGraceMs: overrides.reconnectGraceMs ?? parseIntEnv('RECONNECT_GRACE_MS', 45_000, 1000),
    offlineSessionTtlMs:
      overrides.offlineSessionTtlMs ?? parseIntEnv('OFFLINE_SESSION_TTL_MS', 10 * 60 * 1000, 1000),
    reconnectingWaitMs:
      overrides.reconnectingWaitMs ?? parseIntEnv('RECONNECTING_WAIT_MS', 2_500, 0),
    chunkSizeBytes: overrides.chunkSizeBytes ?? parseIntEnv('CHUNK_SIZE_BYTES', 64 * 1024, 16 * 1024),
    streamWindowBytes:
      overrides.streamWindowBytes ?? parseIntEnv('STREAM_WINDOW_BYTES', 2 * 1024 * 1024, 128 * 1024),
    streamInitialWindowBytes:
      overrides.streamInitialWindowBytes ?? parseIntEnv('STREAM_INITIAL_WINDOW_BYTES', 256 * 1024, 64 * 1024),
    sessionCacheBytes:
      overrides.sessionCacheBytes ?? parseIntEnv('SESSION_CACHE_BYTES', 16 * 1024 * 1024, 0),
    streamIdleTimeoutMs:
      overrides.streamIdleTimeoutMs ?? parseIntEnv('STREAM_IDLE_TIMEOUT_MS', 45_000, 500),
    maxStreamsPerSession:
      overrides.maxStreamsPerSession ?? parseIntEnv('MAX_STREAMS_PER_SESSION', 12, 1),
    maxTranscodesPerSession:
      overrides.maxTranscodesPerSession ?? parseIntEnv('MAX_TRANSCODES_PER_SESSION', 3, 1),
    rateLimitWindowMs: overrides.rateLimitWindowMs ?? parseIntEnv('RATE_LIMIT_WINDOW_MS', 60_000, 1000),
    rateLimitMaxRequests: overrides.rateLimitMaxRequests ?? parseIntEnv('RATE_LIMIT_MAX_REQUESTS', 360, 10),
    gracefulShutdownTimeoutMs:
      overrides.gracefulShutdownTimeoutMs ?? parseIntEnv('GRACEFUL_SHUTDOWN_TIMEOUT_MS', 5_000, 100),
    ffmpegPath: overrides.ffmpegPath ?? (process.env.FFMPEG_PATH?.trim() || 'ffmpeg'),
    ffprobePath: overrides.ffprobePath ?? (process.env.FFPROBE_PATH?.trim() || 'ffprobe'),
  };
}
