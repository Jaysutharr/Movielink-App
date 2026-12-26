import crypto from 'node:crypto';

const isTestRun =
  process.env.NODE_ENV === 'test' ||
  process.argv.some((arg) => arg.endsWith('.test.js') || arg.includes('--test'));

export function isDiagLoggingEnabled(): boolean {
  const override = process.env.MOVIELINK_DIAG_LOG?.trim();
  if (override === '1' || override === 'true') return true;
  if (override === '0' || override === 'false') return false;
  return !isTestRun;
}

/**
 * Produces an irreversible 8-character log identifier from a session token so logs
 * can correlate events without ever exposing the raw share token or secrets.
 */
export function sessionLogId(token: string): string {
  if (!token) return 'unknown';
  return crypto.createHash('sha256').update(token).digest('hex').slice(0, 8);
}

export function scrubLogValue(value: unknown, maxLen = 160): string {
  return String(value ?? '')
    .replace(/[\r\n\t\0]/g, ' ')
    .replace(/\/(?:stream|s|watch|api\/session)\/[A-Za-z0-9_-]{8,}/g, '/$1/[REDACTED]')
    .trim()
    .slice(0, maxLen);
}

export function diagLog(
  component: string,
  token: string | null,
  event: string,
  fields: Record<string, string | number | boolean | null | undefined> = {},
): void {
  if (!isDiagLoggingEnabled()) return;
  const ts = new Date().toISOString();
  const sid = token ? ` sid=${sessionLogId(token)}` : '';
  const extras = Object.entries(fields)
    .filter(([, v]) => v !== undefined && v !== null)
    .map(([k, v]) => `${k}=${typeof v === 'string' ? scrubLogValue(v) : String(v)}`)
    .join(' ');
  console.log(`[MovieLink][${ts}][${component}]${sid} event=${event}${extras ? ' ' + extras : ''}`);
}
