import crypto from 'node:crypto';

const TOKEN_PATTERN = /^[A-Za-z0-9_-]{16,64}$/;

export function generateSessionToken(): string {
  return crypto.randomBytes(18).toString('base64url');
}

export function generateHostSecret(): string {
  return crypto.randomBytes(24).toString('base64url');
}

export function isValidTokenFormat(token: string): boolean {
  return TOKEN_PATTERN.test(token);
}

export function timingSafeSecretEqual(expected: string, actual: string): boolean {
  if (!expected || !actual) return false;
  const a = Buffer.from(expected, 'utf8');
  const b = Buffer.from(actual, 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}
