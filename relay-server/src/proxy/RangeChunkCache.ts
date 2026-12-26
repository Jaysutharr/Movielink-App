export interface CachedBlockSlice {
  data: Buffer;
  nextOffset: number;
}

interface CacheEntry {
  blockIndex: number;
  data: Buffer;
}

interface UnalignedSpanEntry {
  start: number;
  data: Buffer;
}

/**
 * Bounded per-session aligned block cache (LRU) with bounded unaligned probe prefix support
 * so ffprobe, ffmpeg, or browser range probes reuse headers and moov atoms without redundant
 * phone reads. Never loads the full movie into memory.
 */
export class RangeChunkCache {
  private readonly blocks = new Map<number, CacheEntry>();
  private readonly unalignedSpans = new Map<number, UnalignedSpanEntry>();
  private currentBytes = 0;

  constructor(
    public readonly blockSizeBytes: number,
    private readonly maxBytes: number,
  ) {}

  get byteSize(): number {
    return this.currentBytes;
  }

  /**
   * Returns contiguous cached bytes starting at exact offset [start..end], if present.
   */
  readContiguous(start: number, end: number): Buffer | null {
    if (this.maxBytes <= 0 || start > end) return null;
    const chunks: Buffer[] = [];
    let cursor = start;

    while (cursor <= end) {
      const blockIdx = Math.floor(cursor / this.blockSizeBytes);
      const entry = this.blocks.get(blockIdx);
      if (entry) {
        // Refresh LRU order
        this.blocks.delete(blockIdx);
        this.blocks.set(blockIdx, entry);

        const blockStart = blockIdx * this.blockSizeBytes;
        const offsetInBlock = cursor - blockStart;
        if (offsetInBlock >= entry.data.length) break;

        const available = entry.data.length - offsetInBlock;
        const needed = end - cursor + 1;
        const take = Math.min(available, needed);
        chunks.push(entry.data.subarray(offsetInBlock, offsetInBlock + take));
        cursor += take;
        continue;
      }

      const span = this.findUnalignedSpan(cursor);
      if (!span) break;

      const offsetInSpan = cursor - span.start;
      const available = span.data.length - offsetInSpan;
      const needed = end - cursor + 1;
      const take = Math.min(available, needed);
      chunks.push(span.data.subarray(offsetInSpan, offsetInSpan + take));
      cursor += take;
    }

    if (chunks.length === 0) return null;
    return chunks.length === 1 ? chunks[0] : Buffer.concat(chunks);
  }

  private findUnalignedSpan(cursor: number): UnalignedSpanEntry | undefined {
    for (const [key, span] of this.unalignedSpans.entries()) {
      if (cursor >= span.start && cursor < span.start + span.data.length) {
        this.unalignedSpans.delete(key);
        this.unalignedSpans.set(key, span);
        return span;
      }
    }
    return undefined;
  }

  /**
   * Stores a block-aligned piece if a complete block (or tail block at EOF) was received.
   */
  putAlignedBlock(blockIndex: number, data: Buffer): void {
    if (this.maxBytes <= 0 || data.length === 0 || data.length > this.maxBytes) return;

    const existing = this.blocks.get(blockIndex);
    if (existing) {
      this.currentBytes -= existing.data.length;
      this.blocks.delete(blockIndex);
    }

    this.evictToFit(data.length);

    this.blocks.set(blockIndex, { blockIndex, data });
    this.currentBytes += data.length;
  }

  /**
   * Stores a small leading unaligned span (at most one block) so unaligned moov/cue reads
   * by ffprobe can be replayed contiguously into aligned blocks for ffmpeg.
   */
  putUnalignedSpan(start: number, data: Buffer): void {
    const maxSpanBytes = Math.min(this.blockSizeBytes, Math.floor(this.maxBytes / 4));
    if (this.maxBytes <= 0 || data.length === 0 || data.length > maxSpanBytes) return;

    const existing = this.unalignedSpans.get(start);
    if (existing) {
      if (existing.data.length >= data.length) return;
      this.currentBytes -= existing.data.length;
      this.unalignedSpans.delete(start);
    }

    // Keep unaligned spans capped to at most 8 recent probes
    while (this.unalignedSpans.size >= 8) {
      const oldestSpanKey = this.unalignedSpans.keys().next().value;
      if (oldestSpanKey === undefined) break;
      const removed = this.unalignedSpans.get(oldestSpanKey);
      if (removed) this.currentBytes -= removed.data.length;
      this.unalignedSpans.delete(oldestSpanKey);
    }

    this.evictToFit(data.length);

    this.unalignedSpans.set(start, { start, data: Buffer.from(data) });
    this.currentBytes += data.length;
  }

  private evictToFit(incomingLength: number): void {
    while (this.currentBytes + incomingLength > this.maxBytes && (this.blocks.size > 0 || this.unalignedSpans.size > 0)) {
      if (this.unalignedSpans.size > 0 && (this.blocks.size === 0 || this.unalignedSpans.size > 4)) {
        const oldestSpan = this.unalignedSpans.keys().next().value;
        if (oldestSpan !== undefined) {
          const removed = this.unalignedSpans.get(oldestSpan);
          if (removed) this.currentBytes -= removed.data.length;
          this.unalignedSpans.delete(oldestSpan);
          continue;
        }
      }
      const oldestKey = this.blocks.keys().next().value;
      if (oldestKey === undefined) break;
      const removed = this.blocks.get(oldestKey);
      if (removed) {
        this.currentBytes -= removed.data.length;
      }
      this.blocks.delete(oldestKey);
    }
  }

  clear(): void {
    this.blocks.clear();
    this.unalignedSpans.clear();
    this.currentBytes = 0;
  }
}

/**
 * Accumulates streamed range bytes and commits full aligned blocks (and leading unaligned probe
 * spans) into RangeChunkCache without buffering unbounded data in memory.
 */
export class AlignedBlockCollector {
  private currentBlockIdx = -1;
  private accumulator: Buffer | null = null;
  private filled = 0;
  private unalignedSpanStart = -1;
  private unalignedBuf: Buffer | null = null;
  private unalignedFilled = 0;

  constructor(
    private readonly cache: RangeChunkCache,
    private readonly totalFileSize: number,
  ) {}

  append(offset: number, chunk: Buffer): void {
    if (this.cache.blockSizeBytes <= 0 || chunk.length === 0) return;
    const blockSize = this.cache.blockSizeBytes;
    let srcPos = 0;
    let fileCursor = offset;

    while (srcPos < chunk.length) {
      const blockIdx = Math.floor(fileCursor / blockSize);
      const blockStart = blockIdx * blockSize;
      const expectedBlockLen = Math.min(blockSize, this.totalFileSize - blockStart);
      if (expectedBlockLen <= 0) break;

      const offsetInBlock = fileCursor - blockStart;

      if (this.currentBlockIdx !== blockIdx) {
        if (offsetInBlock !== 0) {
          const skipToNext = expectedBlockLen - offsetInBlock;
          const step = Math.min(skipToNext, chunk.length - srcPos);

          // Collect contiguous unaligned prefix up to next block boundary for probe/moov reuse
          if (this.unalignedSpanStart === -1) {
            this.unalignedSpanStart = fileCursor;
            this.unalignedBuf = Buffer.allocUnsafe(skipToNext);
            this.unalignedFilled = 0;
          }
          if (
            this.unalignedBuf &&
            fileCursor === this.unalignedSpanStart + this.unalignedFilled &&
            this.unalignedFilled + step <= this.unalignedBuf.length
          ) {
            chunk.copy(this.unalignedBuf, this.unalignedFilled, srcPos, srcPos + step);
            this.unalignedFilled += step;
            if (this.unalignedFilled === this.unalignedBuf.length) {
              this.cache.putUnalignedSpan(this.unalignedSpanStart, this.unalignedBuf);
              this.unalignedSpanStart = -1;
              this.unalignedBuf = null;
              this.unalignedFilled = 0;
            }
          }

          srcPos += step;
          fileCursor += step;
          continue;
        }
        this.currentBlockIdx = blockIdx;
        this.accumulator = Buffer.allocUnsafe(expectedBlockLen);
        this.filled = 0;
      }

      if (!this.accumulator || offsetInBlock !== this.filled) {
        this.reset();
        continue;
      }

      const copyLen = Math.min(expectedBlockLen - this.filled, chunk.length - srcPos);
      chunk.copy(this.accumulator, this.filled, srcPos, srcPos + copyLen);
      this.filled += copyLen;
      srcPos += copyLen;
      fileCursor += copyLen;

      if (this.filled === expectedBlockLen) {
        this.cache.putAlignedBlock(blockIdx, this.accumulator);
        this.reset();
      }
    }
  }

  private reset(): void {
    this.currentBlockIdx = -1;
    this.accumulator = null;
    this.filled = 0;
  }
}
