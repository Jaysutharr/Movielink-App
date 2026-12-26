interface RateEntry {
  count: number;
  resetAt: number;
}

export class SlidingRateLimiter {
  private readonly hits = new Map<string, RateEntry>();

  constructor(
    private readonly windowMs: number,
    private readonly maxRequests: number,
  ) {}

  allow(key: string, now = Date.now()): boolean {
    const existing = this.hits.get(key);
    if (!existing || now >= existing.resetAt) {
      this.hits.set(key, { count: 1, resetAt: now + this.windowMs });
      if (this.hits.size > 10_000) {
        this.prune(now);
      }
      return true;
    }
    if (existing.count >= this.maxRequests) {
      return false;
    }
    existing.count += 1;
    return true;
  }

  private prune(now: number): void {
    for (const [k, entry] of this.hits.entries()) {
      if (now >= entry.resetAt) {
        this.hits.delete(k);
      }
    }
  }
}
