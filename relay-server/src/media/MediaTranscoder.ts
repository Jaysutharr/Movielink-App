import { spawn, type ChildProcess } from 'node:child_process';
import type http from 'node:http';
import type { RelayConfig } from '../config/env.js';
import { diagLog } from '../logging/diagLogger.js';
import type { SessionManager, SessionRecord } from '../sessions/SessionManager.js';

export interface VideoTrackInfo {
  streamIndex?: number;
  codec: string;
  width: number;
  height: number;
  profile: string | null;
  browserNative: boolean;
  copySupportedInMp4: boolean;
}

export interface AudioTrackInfo {
  index: number;
  streamIndex: number;
  codec: string;
  channels: number;
  channelLayout: string | null;
  sampleRate: number;
  language: string | null;
  title: string | null;
  browserNative: boolean;
  reason: string | null;
}

export interface MediaProbeResult {
  probed: boolean;
  ffmpegAvailable: boolean;
  container: string;
  durationSeconds: number;
  video: VideoTrackInfo | null;
  audioTracks: AudioTrackInfo[];
  defaultAudioIndex: number;
  needsAudioTranscode: boolean;
  canCopyVideo: boolean;
  reason: string | null;
}

const BROWSER_NATIVE_AUDIO_CODECS = new Set(['aac', 'mp3', 'opus', 'vorbis', 'flac']);
const UNSUPPORTED_SURROUND_OR_MOVIE_AUDIO = new Set([
  'ac3',
  'eac3',
  'dts',
  'dca',
  'truehd',
  'mlp',
  'mp2',
  'wmav1',
  'wmav2',
  'wmapro',
  'alac',
]);
const COPY_VIDEO_CODECS_MP4 = new Set(['h264', 'hevc', 'h265', 'vp9', 'av1']);
const BROWSER_NATIVE_VIDEO_CODECS = new Set(['h264', 'vp8', 'vp9', 'av1', 'hevc']);

/** Low-bitrate presets for viewers who cannot keep up with the original file. */
const QUALITY_PRESETS: Record<string, { height: number; video: string; max: string; buffer: string; audio: string }> = {
  '720': { height: 720, video: '2200k', max: '2500k', buffer: '5000k', audio: '128k' },
  '480': { height: 480, video: '900k', max: '1100k', buffer: '2200k', audio: '96k' },
};

export class MediaTranscoder {
  private availabilityPromise: Promise<{ ffmpeg: boolean; ffprobe: boolean }> | null = null;

  constructor(
    private readonly config: RelayConfig,
    private readonly sessions: SessionManager,
    private readonly getInternalBaseUrl: () => string,
  ) {}

  async checkAvailability(): Promise<{ ffmpeg: boolean; ffprobe: boolean }> {
    if (!this.availabilityPromise) {
      this.availabilityPromise = (async () => {
        const [ffmpegOk, ffprobeOk] = await Promise.all([
          this.checkBinary(this.config.ffmpegPath),
          this.checkBinary(this.config.ffprobePath),
        ]);
        diagLog('MediaTranscoder', null, 'binary_check', {
          ffmpegAvailable: ffmpegOk,
          ffprobeAvailable: ffprobeOk,
        });
        return { ffmpeg: ffmpegOk, ffprobe: ffprobeOk };
      })();
    }
    return this.availabilityPromise;
  }

  private checkBinary(binPath: string): Promise<boolean> {
    return new Promise((resolve) => {
      try {
        const proc = spawn(binPath, ['-version'], { stdio: 'ignore' });
        const timer = setTimeout(() => {
          try {
            proc.kill('SIGKILL');
          } catch {
            // ignore
          }
          resolve(false);
        }, 3000);
        proc.once('error', () => {
          clearTimeout(timer);
          resolve(false);
        });
        proc.once('exit', (code) => {
          clearTimeout(timer);
          resolve(code === 0);
        });
      } catch {
        resolve(false);
      }
    });
  }

  async probeSessionMedia(session: SessionRecord): Promise<MediaProbeResult> {
    if (session.mediaProbe) {
      return session.mediaProbe;
    }
    if (session.mediaProbePromise) {
      return session.mediaProbePromise;
    }

    const promise = this.runProbe(session).finally(() => {
      session.mediaProbePromise = null;
    });
    session.mediaProbePromise = promise;
    const result = await promise;
    if (result.probed) {
      session.mediaProbe = result;
      if (result.durationSeconds > 0 && session.movie.durationSeconds <= 0) {
        session.movie.durationSeconds = Math.floor(result.durationSeconds);
      }
    }
    return result;
  }

  private async runProbe(session: SessionRecord): Promise<MediaProbeResult> {
    const startedAt = Date.now();
    const avail = await this.checkAvailability();
    const fallback = this.buildHeuristicFallback(session, avail.ffmpeg);
    if (!avail.ffprobe || session.status !== 'live') {
      diagLog('ffprobe', session.token, 'probe_skipped', {
        ffprobeAvailable: avail.ffprobe,
        sessionStatus: session.status,
        fallbackTranscode: fallback.needsAudioTranscode,
      });
      return fallback;
    }

    const inputUrl = `${this.getInternalBaseUrl()}/internal/stream/${encodeURIComponent(session.token)}`;
    const args = [
      '-v',
      'error',
      '-print_format',
      'json',
      '-show_format',
      '-show_streams',
      '-analyzeduration',
      '4000000',
      '-probesize',
      '4000000',
      inputUrl,
    ];

    diagLog('ffprobe', session.token, 'probe_start', {
      fileSizeMB: (session.movie.fileSizeBytes / (1024 * 1024)).toFixed(1),
      mimeType: session.movie.mimeType,
    });

    const probeRun = await new Promise<{ json: string | null; timedOut: boolean; exitCode: number | null; stderr: string }>(
      (resolve) => {
        let stdout = '';
        let stderr = '';
        let settled = false;
        const proc = spawn(this.config.ffprobePath, args, { stdio: ['ignore', 'pipe', 'pipe'] });
        const timer = setTimeout(() => {
          if (settled) return;
          settled = true;
          try {
            proc.kill('SIGKILL');
          } catch {
            // ignore
          }
          resolve({ json: null, timedOut: true, exitCode: null, stderr });
        }, 25_000);

        proc.stdout.setEncoding('utf8');
        proc.stdout.on('data', (chunk: string) => {
          if (stdout.length < 512 * 1024) {
            stdout += chunk;
          }
        });
        proc.stderr.setEncoding('utf8');
        proc.stderr.on('data', (chunk: string) => {
          if (stderr.length < 2048) {
            stderr += chunk;
          }
        });
        proc.once('error', (err) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          resolve({ json: null, timedOut: false, exitCode: -1, stderr: err.message });
        });
        proc.once('exit', (code) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          resolve({
            json: code === 0 && stdout.trim().startsWith('{') ? stdout : null,
            timedOut: false,
            exitCode: code,
            stderr,
          });
        });
      },
    );

    if (!probeRun.json) {
      diagLog('ffprobe', session.token, 'probe_failed', {
        elapsedMs: Date.now() - startedAt,
        timedOut: probeRun.timedOut,
        exitCode: probeRun.exitCode,
        stderr: probeRun.stderr || 'no_output',
        fallbackTranscode: fallback.needsAudioTranscode,
      });
      return fallback;
    }

    const rawJson = probeRun.json;

    try {
      const parsed = JSON.parse(rawJson) as {
        format?: { format_name?: string; duration?: string };
        streams?: Array<{
          index?: number;
          codec_type?: string;
          codec_name?: string;
          width?: number;
          height?: number;
          profile?: string;
          pix_fmt?: string;
          channels?: number;
          channel_layout?: string;
          sample_rate?: string;
          tags?: Record<string, string>;
          disposition?: Record<string, number>;
        }>;
      };

      const streams = Array.isArray(parsed.streams) ? parsed.streams : [];
      const containerRaw = (parsed.format?.format_name ?? '').toLowerCase();
      const durationParsed = Number.parseFloat(parsed.format?.duration ?? '0');
      const durationSeconds =
        Number.isFinite(durationParsed) && durationParsed > 0
          ? Math.round(durationParsed)
          : session.movie.durationSeconds;

      const vStream = streams.find((s) => s.codec_type === 'video' && s.disposition?.attached_pic !== 1);
      const vCodec = (vStream?.codec_name ?? '').toLowerCase();
      const vProfile = vStream?.profile ?? null;
      const vPixFmt = (vStream?.pix_fmt ?? '').toLowerCase();
      const is10BitH264 =
        vCodec === 'h264' &&
        (vPixFmt.includes('10') || (vProfile ?? '').toLowerCase().includes('10'));
      const video: VideoTrackInfo | null = vStream
        ? {
            streamIndex: vStream.index,
            codec: vCodec || 'unknown',
            width: vStream.width ?? 0,
            height: vStream.height ?? 0,
            profile: vProfile,
            browserNative: BROWSER_NATIVE_VIDEO_CODECS.has(vCodec) && !is10BitH264,
            copySupportedInMp4: COPY_VIDEO_CODECS_MP4.has(vCodec) && !is10BitH264,
          }
        : null;

      const audioStreams = streams.filter((s) => s.codec_type === 'audio');
      const isMatroskaOrAvi =
        containerRaw.includes('matroska') ||
        containerRaw.includes('webm') ||
        containerRaw.includes('avi') ||
        containerRaw.includes('mpegts') ||
        session.movie.filename.toLowerCase().endsWith('.mkv') ||
        session.movie.filename.toLowerCase().endsWith('.avi');

      const audioTracks: AudioTrackInfo[] = audioStreams.map((a, idx) => {
        const codec = (a.codec_name ?? 'unknown').toLowerCase();
        const channels = Number(a.channels ?? 2);
        const sampleRate = Number.parseInt(String(a.sample_rate ?? '48000'), 10) || 48000;
        const lang = a.tags?.language || a.tags?.LANGUAGE || null;
        const title = a.tags?.title || a.tags?.TITLE || null;

        let browserNative = BROWSER_NATIVE_AUDIO_CODECS.has(codec);
        let reason: string | null = null;

        if (UNSUPPORTED_SURROUND_OR_MOVIE_AUDIO.has(codec) || codec.startsWith('pcm_')) {
          browserNative = false;
          reason = `${codec.toUpperCase()} audio is not natively supported by most desktop browsers`;
        } else if (!browserNative) {
          reason = `${codec.toUpperCase()} audio requires AAC transcoding for browser playback`;
        } else if (isMatroskaOrAvi && codec !== 'opus' && codec !== 'vorbis') {
          reason = 'Container audio remux/AAC normalization recommended for MKV/AVI';
        } else if (channels > 2 && codec === 'aac') {
          reason = 'Multichannel audio downmixed to stereo AAC for browser clarity';
        }

        return {
          index: idx,
          streamIndex: a.index ?? idx,
          codec,
          channels,
          channelLayout: a.channel_layout ?? null,
          sampleRate,
          language: lang,
          title,
          browserNative,
          reason,
        };
      });

      const defaultIdx = Math.max(
        0,
        audioTracks.findIndex((t) => t.browserNative),
      );
      const firstTrack = audioTracks[0];
      const ext = session.movie.filename.toLowerCase().split('.').pop() ?? '';
      const isDirectContainer = ext === 'mp4' || ext === 'm4v' || ext === 'mov' || ext === 'webm';

      let needsAudioTranscode = false;
      let reason: string | null = null;

      if (audioTracks.length > 0 && firstTrack && !firstTrack.browserNative) {
        needsAudioTranscode = true;
        reason = firstTrack.reason ?? `Unsupported browser audio codec (${firstTrack.codec.toUpperCase()})`;
      } else if (!isDirectContainer && (containerRaw.includes('matroska') || containerRaw.includes('avi') || containerRaw.includes('mpegts'))) {
        needsAudioTranscode = true;
        reason = 'Container requires browser-compatible fMP4 audio/remux stream';
      } else if (audioTracks.length > 0 && firstTrack && firstTrack.channels > 2) {
        needsAudioTranscode = true;
        reason = firstTrack.reason ?? 'Downmixing surround audio to stereo AAC';
      }

      const result: MediaProbeResult = {
        probed: true,
        ffmpegAvailable: avail.ffmpeg,
        container: containerRaw || ext || 'mp4',
        durationSeconds,
        video,
        audioTracks,
        defaultAudioIndex: audioTracks.length > 0 ? (firstTrack && !firstTrack.browserNative ? 0 : defaultIdx) : 0,
        needsAudioTranscode,
        canCopyVideo: video ? video.copySupportedInMp4 : true,
        reason,
      };
      diagLog('ffprobe', session.token, 'probe_success', {
        elapsedMs: Date.now() - startedAt,
        container: result.container,
        durationSec: result.durationSeconds,
        videoCodec: result.video?.codec ?? 'none',
        videoRes: result.video ? `${result.video.width}x${result.video.height}` : 'unknown',
        audioSummary:
          audioTracks.map((t) => `${t.codec}:${t.channels}ch:${t.browserNative ? 'native' : 'transcode'}`).join(',') ||
          'none',
        needsAudioTranscode: result.needsAudioTranscode,
        reason: result.reason ?? 'direct_ok',
      });
      return result;
    } catch (err) {
      diagLog('ffprobe', session.token, 'probe_parse_error', {
        elapsedMs: Date.now() - startedAt,
        error: err instanceof Error ? err.message : 'parse_error',
      });
      return fallback;
    }
  }

  private buildHeuristicFallback(session: SessionRecord, ffmpegAvailable: boolean): MediaProbeResult {
    const ext = session.movie.filename.toLowerCase().split('.').pop() ?? 'mp4';
    const likelyNeedsRemux = ext === 'mkv' || ext === 'avi' || ext === 'ts' || ext === 'wmv' || ext === 'flv';
    return {
      probed: false,
      ffmpegAvailable,
      container: ext,
      durationSeconds: session.movie.durationSeconds,
      video: null,
      audioTracks: [],
      defaultAudioIndex: 0,
      needsAudioTranscode: likelyNeedsRemux && ffmpegAvailable,
      canCopyVideo: true,
      reason: likelyNeedsRemux ? `${ext.toUpperCase()} container uses browser-compatible audio remux` : null,
    };
  }

  async handleTranscodedStream(
    req: http.IncomingMessage,
    res: http.ServerResponse,
    token: string,
    query: URLSearchParams,
  ): Promise<void> {
    const avail = await this.checkAvailability();
    if (!avail.ffmpeg) {
      this.sendError(res, 501, 'FFmpeg is not available on the relay server for audio transcoding');
      return;
    }

    const session = await this.sessions.waitForLive(token, this.config.reconnectingWaitMs);
    if (!session) {
      const status = this.sessions.getStatus(token);
      this.sendError(res, status === 'expired' ? 410 : 503, status === 'reconnecting' ? 'Host Reconnecting' : 'Server Offline');
      return;
    }

    const probe = await this.probeSessionMedia(session);
    const rawStart = Number.parseFloat(query.get('start') ?? '0');
    const startSec = Number.isFinite(rawStart) && rawStart > 0 ? rawStart : 0;

    const rawAudio = Number.parseInt(query.get('audio') ?? String(probe.defaultAudioIndex), 10);
    const audioTrackIdx = Number.isFinite(rawAudio) && rawAudio >= 0 ? rawAudio : 0;
    const selectedAudio = probe.audioTracks[audioTrackIdx] ?? probe.audioTracks[0] ?? null;

    const clientId = (query.get('cid') ?? '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 32);

    // Supersede previous ffmpeg transcode from the exact same viewer tab (e.g. rapid seek)
    if (clientId) {
      for (const [id, activeProc] of session.activeTranscodes.entries()) {
        if (activeProc.clientId === clientId) {
          session.activeTranscodes.delete(id);
          activeProc.kill();
        }
      }
    }

    if (session.activeTranscodes.size >= this.config.maxTranscodesPerSession) {
      this.sendError(res, 429, 'Too Many Active Transcode Streams');
      return;
    }

    const inputUrl = `${this.getInternalBaseUrl()}/internal/stream/${encodeURIComponent(token)}`;
    const args: string[] = [
      '-hide_banner',
      '-loglevel',
      'error',
      '-reconnect',
      '1',
      '-reconnect_streamed',
      '1',
      '-reconnect_on_network_error',
      '1',
      '-reconnect_delay_max',
      '2',
    ];

    if (startSec > 0.05) {
      args.push('-ss', startSec.toFixed(3));
    }

    args.push('-i', inputUrl);
    if (probe.video?.streamIndex !== undefined) {
      args.push('-map', `0:${probe.video.streamIndex}`);
    } else {
      args.push('-map', '0:v:0');
    }
    if (selectedAudio) {
      args.push('-map', `0:${selectedAudio.streamIndex}`);
    } else {
      args.push('-map', '0:a:0?');
    }

    const quality = QUALITY_PRESETS[query.get('q') ?? ''];
    const forceVideoTranscode =
      quality !== undefined ||
      query.get('vcodec') === 'h264' ||
      (probe.video !== null && !probe.video.copySupportedInMp4);
    // A keyframe every 2s keeps MP4 fragments short, so playback starts quickly after a seek.
    const keyframes = ['-force_key_frames', 'expr:gte(t,n_forced*2)'];
    if (quality) {
      args.push(
        '-vf', `scale=-2:'trunc(min(${quality.height},ih)/2)*2'`,
        '-c:v', 'libx264', '-preset', 'veryfast', '-pix_fmt', 'yuv420p',
        '-b:v', quality.video, '-maxrate', quality.max, '-bufsize', quality.buffer,
        ...keyframes,
      );
    } else if (forceVideoTranscode) {
      args.push('-c:v', 'libx264', '-preset', 'veryfast', '-crf', '20', '-pix_fmt', 'yuv420p', ...keyframes);
    } else {
      args.push('-c:v', 'copy');
      if (probe.video?.codec === 'hevc' || probe.video?.codec === 'h265') {
        args.push('-tag:v', 'hvc1');
      }
    }

    // Always transcode audio to universal stereo AAC (48kHz, 192k)
    args.push('-c:a', 'aac', '-b:a', quality?.audio ?? '192k', '-ac', '2', '-ar', '48000');

    args.push(
      '-max_muxing_queue_size',
      '2048',
      '-flush_packets',
      '1',
      '-f',
      'mp4',
      '-movflags',
      'frag_keyframe+empty_moov+default_base_moof',
      '-reset_timestamps',
      '1',
      '-avoid_negative_ts',
      'make_zero',
      'pipe:1',
    );

    const procStartedAt = Date.now();
    diagLog('ffmpeg', token, 'ffmpeg_start', {
      startSec: startSec.toFixed(2),
      audioTrackIdx,
      audioSrcCodec: selectedAudio?.codec ?? 'unknown',
      audioSrcChannels: selectedAudio?.channels ?? 0,
      videoMode: quality ? `h264-${quality.height}p` : forceVideoTranscode ? 'h264-transcode' : 'copy',
      audioMode: `aac-${quality?.audio ?? '192k'}-stereo`,
    });

    const proc = spawn(this.config.ffmpegPath, args, {
      stdio: ['ignore', 'pipe', 'pipe'],
    });

    const transcodeId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    let cleanedUp = false;
    let headersSent = false;
    let stderrTail = '';
    let bytesOut = 0;
    let firstByteAt: number | null = null;
    let pauseCount = 0;

    const cleanup = (reasonTag = 'cleanup') => {
      if (cleanedUp) return;
      cleanedUp = true;
      session.activeTranscodes.delete(transcodeId);
      const elapsedSec = Math.max(0.001, (Date.now() - procStartedAt) / 1000);
      diagLog('ffmpeg', token, 'ffmpeg_stop', {
        reason: reasonTag,
        bytesOutMB: (bytesOut / (1024 * 1024)).toFixed(2),
        avgMbps: ((bytesOut * 8) / elapsedSec / 1_000_000).toFixed(2),
        elapsedSec: elapsedSec.toFixed(1),
        pauseCount,
        stderr: stderrTail.trim() || undefined,
      });
      try {
        proc.stdout.removeAllListeners();
        proc.stderr.removeAllListeners();
        proc.stdout.destroy();
        proc.stderr.destroy();
        if (!proc.killed) {
          proc.kill('SIGKILL');
        }
      } catch {
        // ignore
      }
      if (!res.writableEnded && !res.destroyed) {
        if (!headersSent) {
          this.sendError(res, 503, stderrTail.trim() || 'Transcode stream interrupted');
        } else {
          res.destroy();
        }
      }
    };

    session.activeTranscodes.set(transcodeId, {
      id: transcodeId,
      clientId,
      kill: () => {
        if (!cleanedUp) {
          cleanedUp = true;
          session.activeTranscodes.delete(transcodeId);
          diagLog('ffmpeg', token, 'ffmpeg_killed_superseded', {
            bytesOutMB: (bytesOut / (1024 * 1024)).toFixed(2),
          });
          try {
            proc.stdout.destroy();
            proc.stderr.destroy();
            if (!proc.killed) proc.kill('SIGKILL');
          } catch {
            // ignore
          }
          if (!res.writableEnded && !res.destroyed) {
            res.destroy();
          }
        }
      },
    });

    const ensureHeaders = () => {
      if (headersSent || res.headersSent || res.destroyed) return;
      headersSent = true;
      res.writeHead(200, {
        'Content-Type': 'video/mp4',
        'Cache-Control': 'no-store, no-cache, must-revalidate',
        'X-Content-Type-Options': 'nosniff',
        'Referrer-Policy': 'no-referrer',
        'X-MovieLink-Audio-Mode': 'aac-transcode',
        'X-MovieLink-Video-Mode': forceVideoTranscode ? 'h264-transcode' : 'copy',
      });
    };

    proc.stderr.setEncoding('utf8');
    proc.stderr.on('data', (chunk: string) => {
      stderrTail = (stderrTail + chunk).slice(-500);
      if (chunk.trim()) {
        diagLog('ffmpeg', token, 'ffmpeg_stderr', { msg: chunk.trim() });
      }
    });

    proc.stdout.on('data', (chunk: Buffer) => {
      if (cleanedUp || res.destroyed || res.writableEnded) return;
      if (firstByteAt === null) {
        firstByteAt = Date.now();
        diagLog('ffmpeg', token, 'ffmpeg_first_byte', {
          ttfbMs: firstByteAt - procStartedAt,
          firstChunkBytes: chunk.length,
        });
      }
      bytesOut += chunk.length;
      ensureHeaders();
      const ok = res.write(chunk);
      if (!ok) {
        pauseCount += 1;
        // Pause ffmpeg stdout cleanly when browser pauses playback
        proc.stdout.pause();
      }
    });

    res.on('drain', () => {
      if (!cleanedUp) {
        proc.stdout.resume();
      }
    });

    proc.stdout.on('end', () => {
      if (cleanedUp) return;
      cleanedUp = true;
      session.activeTranscodes.delete(transcodeId);
      const elapsedSec = Math.max(0.001, (Date.now() - procStartedAt) / 1000);
      diagLog('ffmpeg', token, 'ffmpeg_eof', {
        bytesOutMB: (bytesOut / (1024 * 1024)).toFixed(2),
        avgMbps: ((bytesOut * 8) / elapsedSec / 1_000_000).toFixed(2),
        elapsedSec: elapsedSec.toFixed(1),
      });
      if (!res.writableEnded && !res.destroyed) {
        if (headersSent) {
          res.end();
        } else {
          this.sendError(res, 503, stderrTail.trim() || 'Unable to transcode stream');
        }
      }
    });

    proc.once('error', (err) => cleanup(`spawn_error:${err.message}`));
    proc.once('exit', (code, signal) => {
      if (cleanedUp) return;
      if (code !== 0 && !headersSent) {
        cleanup(`exit_code:${code ?? 'null'}_sig:${signal ?? 'none'}`);
      } else if (code !== 0) {
        diagLog('ffmpeg', token, 'ffmpeg_nonzero_exit', {
          exitCode: code,
          signal: signal ?? 'none',
          stderr: stderrTail.trim() || undefined,
        });
      }
    });

    req.on('close', () => cleanup('client_closed'));
    res.on('close', () => cleanup('res_closed'));
    res.on('error', () => cleanup('res_error'));
    req.on('error', () => cleanup('req_error'));
  }

  private sendError(res: http.ServerResponse, code: number, message: string): void {
    if (res.headersSent || res.destroyed) return;
    res.writeHead(code, {
      'Content-Type': 'text/plain; charset=utf-8',
      'Cache-Control': 'no-store',
      'Referrer-Policy': 'no-referrer',
      ...(code === 503 ? { 'Retry-After': '2' } : {}),
    });
    res.end(message);
  }
}

export type ActiveTranscodeHandle = {
  id: string;
  clientId: string;
  kill: () => void;
};
