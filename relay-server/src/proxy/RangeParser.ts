export type ParsedRangeResult =
  | { kind: 'full'; start: number; end: number }
  | { kind: 'partial'; start: number; end: number }
  | { kind: 'unsatisfiable' };

const DIGITS_ONLY = /^\d+$/;

export function parseHttpRange(rangeHeader: string | undefined, totalSize: number): ParsedRangeResult {
  if (!Number.isFinite(totalSize) || totalSize <= 0) {
    return { kind: 'unsatisfiable' };
  }

  if (!rangeHeader) {
    return { kind: 'full', start: 0, end: totalSize - 1 };
  }

  const trimmed = rangeHeader.trim();
  if (trimmed === '') {
    return { kind: 'full', start: 0, end: totalSize - 1 };
  }

  // Per RFC 9110 §14.1.2, ignore Range headers using unsupported units (serve 200 OK full content)
  if (!trimmed.toLowerCase().startsWith('bytes=')) {
    return { kind: 'full', start: 0, end: totalSize - 1 };
  }

  // Multi-range requests are collapsed to the first byte range spec for media streaming
  const firstSpec = trimmed.slice(6).split(',')[0]?.trim();
  if (!firstSpec) {
    return { kind: 'unsatisfiable' };
  }

  const dashIndex = firstSpec.indexOf('-');
  if (dashIndex === -1) {
    return { kind: 'unsatisfiable' };
  }

  const startStr = firstSpec.slice(0, dashIndex).trim();
  const endStr = firstSpec.slice(dashIndex + 1).trim();

  if (startStr === '' && endStr === '') {
    return { kind: 'unsatisfiable' };
  }

  if (startStr === '') {
    // Suffix byte range: bytes=-500
    if (!DIGITS_ONLY.test(endStr)) {
      return { kind: 'unsatisfiable' };
    }
    const suffixLength = Number.parseInt(endStr, 10);
    if (!Number.isSafeInteger(suffixLength) || suffixLength <= 0) {
      return { kind: 'unsatisfiable' };
    }
    const start = Math.max(0, totalSize - suffixLength);
    return { kind: 'partial', start, end: totalSize - 1 };
  }

  if (!DIGITS_ONLY.test(startStr)) {
    return { kind: 'unsatisfiable' };
  }
  const start = Number.parseInt(startStr, 10);
  if (!Number.isSafeInteger(start) || start < 0 || start >= totalSize) {
    return { kind: 'unsatisfiable' };
  }

  if (endStr === '') {
    return { kind: 'partial', start, end: totalSize - 1 };
  }

  if (!DIGITS_ONLY.test(endStr)) {
    return { kind: 'unsatisfiable' };
  }
  const requestedEnd = Number.parseInt(endStr, 10);
  if (!Number.isSafeInteger(requestedEnd) || requestedEnd < start) {
    return { kind: 'unsatisfiable' };
  }

  const end = Math.min(requestedEnd, totalSize - 1);
  return { kind: 'partial', start, end };
}
