import type http from 'node:http';
import net from 'node:net';

export interface TrustedProxyPolicy {
  enabled: boolean;
  trustAll: boolean;
  cidrs: Array<{ network: number; mask: number }>;
  exactIps: Set<string>;
}

const DEFAULT_PRIVATE_CIDRS = [
  '127.0.0.0/8',
  '10.0.0.0/8',
  '172.16.0.0/12',
  '192.168.0.0/16',
  '100.64.0.0/10',
  '169.254.0.0/16',
];

function normalizeIp(raw: string | undefined): string {
  if (!raw) return '';
  let ip = raw.trim();
  if (ip.startsWith('::ffff:')) {
    ip = ip.slice(7);
  }
  const zoneIdx = ip.indexOf('%');
  if (zoneIdx !== -1) {
    ip = ip.slice(0, zoneIdx);
  }
  return ip.toLowerCase();
}

function ipv4ToInt(ip: string): number | null {
  if (net.isIPv4(ip) === false) return null;
  const parts = ip.split('.').map((p) => Number.parseInt(p, 10));
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
    return null;
  }
  return (((parts[0] << 24) >>> 0) + (parts[1] << 16) + (parts[2] << 8) + parts[3]) >>> 0;
}

function parseCidr(spec: string): { network: number; mask: number } | null {
  const [ipPart, prefixPart] = spec.split('/');
  const ipInt = ipv4ToInt(normalizeIp(ipPart));
  if (ipInt === null) return null;
  const prefix = prefixPart === undefined ? 32 : Number.parseInt(prefixPart, 10);
  if (!Number.isInteger(prefix) || prefix < 0 || prefix > 32) return null;
  const mask = prefix === 0 ? 0 : (~0 << (32 - prefix)) >>> 0;
  return { network: (ipInt & mask) >>> 0, mask };
}

export function compileTrustedProxyPolicy(setting: string | boolean): TrustedProxyPolicy {
  if (setting === false) {
    return { enabled: false, trustAll: false, cidrs: [], exactIps: new Set() };
  }

  const raw = setting === true ? 'private' : setting.trim();
  const lowered = raw.toLowerCase();

  if (!lowered || lowered === 'false' || lowered === '0' || lowered === 'off' || lowered === 'no') {
    return { enabled: false, trustAll: false, cidrs: [], exactIps: new Set() };
  }

  const cidrs: Array<{ network: number; mask: number }> = [];
  const exactIps = new Set<string>();
  let trustAll = false;

  if (lowered === 'all' || lowered === '*') {
    trustAll = true;
  } else if (lowered === 'loopback') {
    const loop = parseCidr('127.0.0.0/8');
    if (loop) cidrs.push(loop);
    exactIps.add('::1');
  } else if (lowered === 'true' || lowered === '1' || lowered === 'private' || lowered === 'yes') {
    for (const c of DEFAULT_PRIVATE_CIDRS) {
      const parsed = parseCidr(c);
      if (parsed) cidrs.push(parsed);
    }
    exactIps.add('::1');
  } else {
    for (const token of raw.split(',').map((t) => t.trim()).filter(Boolean)) {
      const tLower = token.toLowerCase();
      if (tLower === 'loopback') {
        const loop = parseCidr('127.0.0.0/8');
        if (loop) cidrs.push(loop);
        exactIps.add('::1');
      } else if (tLower === 'private') {
        for (const c of DEFAULT_PRIVATE_CIDRS) {
          const parsed = parseCidr(c);
          if (parsed) cidrs.push(parsed);
        }
        exactIps.add('::1');
      } else if (token.includes('/')) {
        const parsed = parseCidr(token);
        if (parsed) cidrs.push(parsed);
      } else {
        const normalized = normalizeIp(token);
        if (normalized) exactIps.add(normalized);
      }
    }
  }

  return {
    enabled: trustAll || cidrs.length > 0 || exactIps.size > 0,
    trustAll,
    cidrs,
    exactIps,
  };
}

export function isTrustedProxyIp(rawIp: string | undefined, policy: TrustedProxyPolicy): boolean {
  if (!policy.enabled) return false;
  if (policy.trustAll) return true;
  const ip = normalizeIp(rawIp);
  if (!ip) return false;
  if (policy.exactIps.has(ip)) return true;
  const ipv4 = ipv4ToInt(ip);
  if (ipv4 === null) return false;
  return policy.cidrs.some(({ network, mask }) => ((ipv4 & mask) >>> 0) === network);
}

export function extractClientIp(req: http.IncomingMessage, policy: TrustedProxyPolicy): string {
  const peerIp = normalizeIp(req.socket.remoteAddress) || 'unknown';
  if (!policy.enabled || !isTrustedProxyIp(peerIp, policy)) {
    return peerIp;
  }

  const forwarded = req.headers['x-forwarded-for'];
  const headerVal = Array.isArray(forwarded) ? forwarded.join(',') : forwarded;
  if (!headerVal) {
    return peerIp;
  }

  // Walk right-to-left so client-supplied spoofed prefixes cannot bypass trusted-proxy peeling
  const chain = headerVal
    .split(',')
    .map((part) => normalizeIp(part))
    .filter((ip) => ip.length > 0 && net.isIP(ip) !== 0);

  if (chain.length === 0) {
    return peerIp;
  }

  if (policy.trustAll) {
    return chain[chain.length - 1];
  }

  for (let i = chain.length - 1; i >= 0; i -= 1) {
    if (!isTrustedProxyIp(chain[i], policy)) {
      return chain[i];
    }
  }

  return chain[0];
}
