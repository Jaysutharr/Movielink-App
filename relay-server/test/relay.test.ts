import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import http from 'node:http';
import test from 'node:test';
import vm from 'node:vm';
import { WebSocket } from 'ws';
import { parseHttpRange } from '../src/proxy/RangeParser.js';
import { renderBrowserPlayerHtml } from '../src/routes/playerTemplate.js';
import { compileTrustedProxyPolicy, extractClientIp } from '../src/security/proxyIp.js';
import { timingSafeSecretEqual } from '../src/security/tokens.js';
import { SessionManager } from '../src/sessions/SessionManager.js';
import { startRelayServer } from '../src/server.js';
import { encodeBinaryFrame, FRAME_DATA, FRAME_END, FRAME_ERROR } from '../src/ws/protocol.js';

function httpRequest(
  url: string,
  headers: Record<string, string> = {},
): Promise<{ status: number; headers: http.IncomingHttpHeaders; body: Buffer }> {
  return new Promise((resolve, reject) => {
    const req = http.get(url, { headers }, (res) => {
      const chunks: Buffer[] = [];
      res.on('data', (c: Buffer) => chunks.push(c));
      res.on('end', () => {
        resolve({
          status: res.statusCode ?? 0,
          headers: res.headers,
          body: Buffer.concat(chunks),
        });
      });
    });
    req.on('error', reject);
  });
}

test('RangeParser handles full, partial, suffix, malformed digits, and RFC 9110 units', () => {
  assert.deepEqual(parseHttpRange(undefined, 1000), { kind: 'full', start: 0, end: 999 });
  assert.deepEqual(parseHttpRange('bytes=0-99', 1000), { kind: 'partial', start: 0, end: 99 });
  assert.deepEqual(parseHttpRange('bytes=500-', 1000), { kind: 'partial', start: 500, end: 999 });
  assert.deepEqual(parseHttpRange('bytes=-250', 1000), { kind: 'partial', start: 750, end: 999 });
  assert.deepEqual(parseHttpRange('bytes=1000-1200', 1000), { kind: 'unsatisfiable' });
  assert.deepEqual(parseHttpRange('bytes=0abc-10', 1000), { kind: 'unsatisfiable' });
  assert.deepEqual(parseHttpRange('bytes=10-xyz', 1000), { kind: 'unsatisfiable' });
  assert.deepEqual(parseHttpRange('bytes=-10abc', 1000), { kind: 'unsatisfiable' });
  assert.deepEqual(parseHttpRange('items=0-10', 1000), { kind: 'full', start: 0, end: 999 });
});

test('Relay streams byte ranges, supports seeking, reconnects, and invalidates expired tokens', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    reconnectGraceMs: 2000,
  });

  const movieBytes = crypto.randomBytes(512 * 1024);
  const cancelledIds: string[] = [];

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((resolve, reject) => {
      ws.once('open', () => resolve());
      ws.once('error', reject);
    });

    const attachHostHandlers = (socket: WebSocket) => {
      socket.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'range_request') {
          const { requestId, start, end, chunkSize } = msg;
          let cursor = start;
          const sendNext = () => {
            if (cancelledIds.includes(requestId) || socket.readyState !== WebSocket.OPEN) return;
            if (cursor > end) {
              socket.send(encodeBinaryFrame(FRAME_END, requestId));
              return;
            }
            const nextEnd = Math.min(end, cursor + chunkSize - 1);
            const slice = movieBytes.subarray(cursor, nextEnd + 1);
            socket.send(encodeBinaryFrame(FRAME_DATA, requestId, slice));
            cursor = nextEnd + 1;
            setImmediate(sendNext);
          };
          sendNext();
        } else if (msg.type === 'cancel_request') {
          cancelledIds.push(msg.requestId);
        }
      });
    };

    attachHostHandlers(ws);

    const registeredPromise = new Promise<{
      sessionToken: string;
      hostSecret: string;
      publicUrl: string;
    }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'Dune_Part_Two_<script>.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: movieBytes.length,
        durationSeconds: 3600,
        resolution: '1080p',
      }),
    );

    const reg = await registeredPromise;
    assert.ok(reg.sessionToken.length >= 16);
    assert.equal(reg.publicUrl, `https://relay.test.movielink/s/${reg.sessionToken}`);

    // 1. Browser watch HTML page & privacy/security headers
    const pageRes = await httpRequest(`http://127.0.0.1:${relay.port}/s/${reg.sessionToken}`);
    assert.equal(pageRes.status, 200);
    assert.equal(pageRes.headers['referrer-policy'], 'no-referrer');
    assert.ok(String(pageRes.headers['content-security-policy']).includes("default-src 'self'"));
    const html = pageRes.body.toString('utf8');
    assert.ok(html.includes('MovieLink'));
    assert.ok(html.includes('controlsList'));
    assert.ok(html.includes("addEventListener('change'"));
    assert.ok(html.includes("status === 'reconnecting'"));
    assert.ok(!html.includes('fonts.googleapis.com'));
    assert.ok(!html.includes('<script>.mp4'));

    // 2. Range request (initial bytes)
    const range1 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=0-65535',
    });
    assert.equal(range1.status, 206);
    assert.equal(range1.headers['accept-ranges'], 'bytes');
    assert.equal(range1.headers['content-range'], `bytes 0-65535/${movieBytes.length}`);
    assert.ok(String(range1.headers['content-disposition']).startsWith('inline;'));
    assert.deepEqual(range1.body, movieBytes.subarray(0, 65536));

    // 3. Seek request (middle bytes)
    const range2 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=300000-420000',
    });
    assert.equal(range2.status, 206);
    assert.equal(range2.headers['content-range'], `bytes 300000-420000/${movieBytes.length}`);
    assert.deepEqual(range2.body, movieBytes.subarray(300000, 420001));

    // 4. Out-of-bounds range returns 416
    const badRange = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: `bytes=${movieBytes.length + 10}-`,
    });
    assert.equal(badRange.status, 416);

    // 5. Temporary host disconnect + reconnect recovers session
    ws.close();
    await new Promise((r) => setTimeout(r, 80));
    const reconnectingStatus = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/${reg.sessionToken}/status`,
    );
    assert.equal(JSON.parse(reconnectingStatus.body.toString('utf8')).status, 'reconnecting');

    const ws2 = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((resolve) => ws2.once('open', () => resolve()));
    attachHostHandlers(ws2);
    const reRegPromise = new Promise<void>((resolve) => {
      ws2.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') resolve();
      });
    });
    ws2.send(
      JSON.stringify({
        type: 'reconnect_session',
        sessionToken: reg.sessionToken,
        hostSecret: reg.hostSecret,
      }),
    );
    await reRegPromise;

    const rangeAfterReconnect = await httpRequest(
      `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}?r=1`,
      { Range: 'bytes=100-500' },
    );
    assert.equal(rangeAfterReconnect.status, 206);
    assert.deepEqual(rangeAfterReconnect.body, movieBytes.subarray(100, 501));

    // 6. Stopping session invalidates public link -> 410 Gone
    ws2.send(JSON.stringify({ type: 'stop_session', sessionToken: reg.sessionToken }));
    await new Promise((r) => setTimeout(r, 80));
    const expiredRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
    );
    assert.equal(expiredRes.status, 410);
    ws2.close();
  } finally {
    await relay.close();
  }
});

test('Relay supports HTTP 200 full stream, HEAD requests, concurrent range requests, and cancellation', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    chunkSizeBytes: 32 * 1024,
    streamWindowBytes: 256 * 1024,
    sessionCacheBytes: 0,
  });

  const movieBytes = crypto.randomBytes(256 * 1024);
  const cancelledIds: string[] = [];
  let hostRangeRequestsCount = 0;

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((resolve, reject) => {
      ws.once('open', () => resolve());
      ws.once('error', reject);
    });

    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'range_request') {
          hostRangeRequestsCount += 1;
          const { requestId, start, end, chunkSize } = msg;
          let cursor = start;
          const sendNext = () => {
            if (cancelledIds.includes(requestId) || ws.readyState !== WebSocket.OPEN) return;
            if (cursor > end) {
              ws.send(encodeBinaryFrame(FRAME_END, requestId));
              return;
            }
            const nextEnd = Math.min(end, cursor + chunkSize - 1);
            ws.send(encodeBinaryFrame(FRAME_DATA, requestId, movieBytes.subarray(cursor, nextEnd + 1)));
            cursor = nextEnd + 1;
            setTimeout(sendNext, 2);
          };
          sendNext();
        } else if (msg.type === 'cancel_request') {
          cancelledIds.push(msg.requestId);
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'ConcurrentTest.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: movieBytes.length,
      }),
    );

    const reg = await regPromise;

    // 1. HEAD without Range -> 200 OK with Content-Length & Accept-Ranges, no host range request triggered
    const headFull = await new Promise<{ status: number; headers: http.IncomingHttpHeaders; bodyLen: number }>(
      (resolve, reject) => {
        const req = http.request(
          `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
          { method: 'HEAD' },
          (res) => {
            const chunks: Buffer[] = [];
            res.on('data', (c: Buffer) => chunks.push(c));
            res.on('end', () =>
              resolve({ status: res.statusCode ?? 0, headers: res.headers, bodyLen: Buffer.concat(chunks).length }),
            );
          },
        );
        req.on('error', reject);
        req.end();
      },
    );
    assert.equal(headFull.status, 200);
    assert.equal(headFull.headers['content-length'], String(movieBytes.length));
    assert.equal(headFull.headers['accept-ranges'], 'bytes');
    assert.equal(headFull.bodyLen, 0);
    assert.equal(hostRangeRequestsCount, 0);

    // 2. GET without Range -> 200 OK full body, no Content-Range header
    const fullGet = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`);
    assert.equal(fullGet.status, 200);
    assert.equal(fullGet.headers['content-range'], undefined);
    assert.equal(fullGet.headers['content-length'], String(movieBytes.length));
    assert.deepEqual(fullGet.body, movieBytes);

    // 3. Multiple concurrent Range requests correlate properly by requestId
    const [r1, r2, r3] = await Promise.all([
      httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, { Range: 'bytes=0-49999' }),
      httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, { Range: 'bytes=90000-149999' }),
      httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, { Range: 'bytes=-10000' }),
    ]);
    assert.equal(r1.status, 206);
    assert.equal(r1.headers['content-length'], '50000');
    assert.deepEqual(r1.body, movieBytes.subarray(0, 50000));

    assert.equal(r2.status, 206);
    assert.equal(r2.headers['content-length'], '60000');
    assert.deepEqual(r2.body, movieBytes.subarray(90000, 150000));

    assert.equal(r3.status, 206);
    assert.equal(r3.headers['content-length'], '10000');
    assert.deepEqual(r3.body, movieBytes.subarray(movieBytes.length - 10000));

    // 4. Aborting a client HTTP request sends cancel_request to host
    await new Promise<void>((resolve) => {
      const req = http.get(
        `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
        { headers: { Range: 'bytes=0-' } },
        (res) => {
          res.once('data', () => {
            req.destroy();
            setTimeout(resolve, 60);
          });
        },
      );
      req.on('error', () => {});
    });
    assert.ok(cancelledIds.length >= 1, 'Expected cancel_request to be sent when browser aborts stream');

    // 5. Health endpoint & invalid HTTP method
    const healthRes = await httpRequest(`http://127.0.0.1:${relay.port}/health`);
    assert.equal(healthRes.status, 200);
    assert.equal(JSON.parse(healthRes.body.toString('utf8')).ok, true);

    const postStatus = await new Promise<number>((resolve, reject) => {
      const req = http.request(
        `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
        { method: 'POST' },
        (res) => resolve(res.statusCode ?? 0),
      );
      req.on('error', reject);
      req.end();
    });
    assert.equal(postStatus, 405);

    ws.close();
  } finally {
    await relay.close();
  }
});

test('Relay enforces hostRegistrationKey when configured', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    hostRegistrationKey: 'super-secret-host-key',
  });

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((resolve) => ws.once('open', () => resolve()));

    const errPromise = new Promise<{ code: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'error') resolve(msg);
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'test.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: 1024,
        registrationKey: 'wrong-key',
      }),
    );

    const err = await errPromise;
    assert.equal(err.code, 'UNAUTHORIZED');
    ws.close();
  } finally {
    await relay.close();
  }
});

test('Unauthorized stop_session attempts are rejected while valid owner can stop', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
  });

  try {
    const victimWs = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    const attackerWs = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await Promise.all([
      new Promise<void>((r) => victimWs.once('open', () => r())),
      new Promise<void>((r) => attackerWs.once('open', () => r())),
    ]);

    const regPromise = new Promise<{ sessionToken: string; hostSecret: string }>((resolve) => {
      victimWs.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') resolve(msg);
      });
    });

    victimWs.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'VictimMovie.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: 1024,
      }),
    );
    const victimReg = await regPromise;

    const collectError = (socket: WebSocket) =>
      new Promise<{ code: string }>((resolve) => {
        socket.once('message', (raw, isBinary) => {
          if (!isBinary) resolve(JSON.parse(raw.toString('utf8')));
        });
      });

    // Attacker (unbound) tries stop_session with victim token and no hostSecret
    const err1Promise = collectError(attackerWs);
    attackerWs.send(JSON.stringify({ type: 'stop_session', sessionToken: victimReg.sessionToken }));
    assert.equal((await err1Promise).code, 'UNAUTHORIZED');

    // Attacker sends wrong hostSecret
    const err2Promise = collectError(attackerWs);
    attackerWs.send(
      JSON.stringify({
        type: 'stop_session',
        sessionToken: victimReg.sessionToken,
        hostSecret: 'wrong-secret',
      }),
    );
    assert.equal((await err2Promise).code, 'UNAUTHORIZED');

    // Session must still be live!
    const statusRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/${victimReg.sessionToken}/status`,
    );
    assert.equal(JSON.parse(statusRes.body.toString('utf8')).status, 'live');

    // Victim registers own bound socket -> still cannot stop without session match, so valid stop succeeds
    victimWs.send(
      JSON.stringify({
        type: 'stop_session',
        sessionToken: victimReg.sessionToken,
        hostSecret: victimReg.hostSecret,
      }),
    );
    await new Promise((r) => setTimeout(r, 60));

    const expiredRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/${victimReg.sessionToken}/status`,
    );
    assert.equal(JSON.parse(expiredRes.body.toString('utf8')).status, 'expired');

    victimWs.close();
    attackerWs.close();
  } finally {
    await relay.close();
  }
});

test('Relay survives host disconnect mid-stream, FRAME_ERROR, and concurrent stream cap without crashing', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    maxStreamsPerSession: 2,
    chunkSizeBytes: 16 * 1024,
    sessionCacheBytes: 0,
  });

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));

    let requestMode: 'error_before_data' | 'error_after_data' | 'hang' | 'drop_socket' = 'error_before_data';
    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'range_request') {
          if (requestMode === 'error_before_data') {
            ws.send(encodeBinaryFrame(FRAME_ERROR, msg.requestId, Buffer.from('Read error')));
          } else if (requestMode === 'error_after_data') {
            ws.send(encodeBinaryFrame(FRAME_DATA, msg.requestId, Buffer.alloc(16384, 7)));
            setTimeout(() => {
              ws.send(encodeBinaryFrame(FRAME_ERROR, msg.requestId, Buffer.from('Mid-stream failure')));
            }, 15);
          } else if (requestMode === 'drop_socket') {
            ws.send(encodeBinaryFrame(FRAME_DATA, msg.requestId, Buffer.alloc(16384, 9)));
            setTimeout(() => ws.terminate(), 15);
          }
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'Resilience.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: 256 * 1024,
      }),
    );
    const reg = await regPromise;

    // 1. FRAME_ERROR before headers sent returns clean 503
    requestMode = 'error_before_data';
    const err503 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=0-65535',
    });
    assert.equal(err503.status, 503);

    // 2. FRAME_ERROR after partial headers/body closes cleanly without crashing Node.js
    requestMode = 'error_after_data';
    await new Promise<void>((resolve) => {
      const req = http.get(
        `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
        { headers: { Range: 'bytes=0-65535' } },
        (res) => {
          res.on('data', () => {});
          res.on('close', () => resolve());
          res.on('end', () => resolve());
          res.on('error', () => resolve());
        },
      );
      req.on('error', () => resolve());
    });

    // 3. Enforce maxStreamsPerSession = 2 -> 3rd concurrent request gets 429
    requestMode = 'hang';
    const openReqs: http.ClientRequest[] = [];
    for (let i = 0; i < 2; i += 1) {
      const r = http.get(
        `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
        { headers: { Range: `bytes=${i * 1000}-${i * 1000 + 500}` } },
        () => {},
      );
      r.on('error', () => {});
      openReqs.push(r);
    }
    await new Promise((r) => setTimeout(r, 40));
    const res429 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=0-100',
    });
    assert.equal(res429.status, 429);
    assert.equal(res429.headers['retry-after'], '5');
    for (const r of openReqs) r.destroy();
    await new Promise((r) => setTimeout(r, 40));

    // 4. Abrupt host WebSocket drop mid-stream leaves relay server healthy
    requestMode = 'drop_socket';
    await new Promise<void>((resolve) => {
      const req = http.get(
        `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`,
        { headers: { Range: 'bytes=0-65535' } },
        (res) => {
          res.on('data', () => {});
          res.on('close', () => resolve());
          res.on('end', () => resolve());
          res.on('error', () => resolve());
        },
      );
      req.on('error', () => resolve());
    });

    const health = await httpRequest(`http://127.0.0.1:${relay.port}/health`);
    assert.equal(health.status, 200);
  } finally {
    await relay.close();
  }
});

test('Paused viewer stream suspends idle timeout during backpressure and resumes intact', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    streamIdleTimeoutMs: 120,
    chunkSizeBytes: 16 * 1024,
    streamWindowBytes: 64 * 1024,
  });

  // 2 MB payload exceeds kernel socket buffer easily so res.write() hits backpressure when reader pauses
  const movieBytes = crypto.randomBytes(2 * 1024 * 1024);

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));

    const credits = new Map<string, number>();
    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'credit_grant') {
          credits.set(msg.requestId, (credits.get(msg.requestId) ?? 0) + msg.bytes);
          return;
        }
        if (msg.type === 'range_request') {
          const { requestId, start, end, chunkSize, windowBytes } = msg;
          credits.set(requestId, windowBytes);
          let cursor = start;
          const pump = () => {
            if (ws.readyState !== WebSocket.OPEN) return;
            while (cursor <= end) {
              const nextEnd = Math.min(end, cursor + chunkSize - 1);
              const sliceLen = nextEnd - cursor + 1;
              const avail = credits.get(requestId) ?? 0;
              if (avail < sliceLen) {
                setTimeout(pump, 10);
                return;
              }
              credits.set(requestId, avail - sliceLen);
              ws.send(encodeBinaryFrame(FRAME_DATA, requestId, movieBytes.subarray(cursor, nextEnd + 1)));
              cursor = nextEnd + 1;
            }
            ws.send(encodeBinaryFrame(FRAME_END, requestId));
          };
          pump();
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'PauseTest.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: movieBytes.length,
      }),
    );
    const reg = await regPromise;

    const downloaded = await new Promise<Buffer>((resolve, reject) => {
      const req = http.get(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, (res) => {
        assert.equal(res.statusCode, 200);
        const chunks: Buffer[] = [];
        let pausedOnce = false;
        res.on('data', (c: Buffer) => {
          chunks.push(c);
          if (!pausedOnce) {
            pausedOnce = true;
            res.pause();
            // Sleep longer than streamIdleTimeoutMs (120ms) while paused
            setTimeout(() => res.resume(), 280);
          }
        });
        res.on('end', () => resolve(Buffer.concat(chunks)));
        res.on('error', reject);
      });
      req.on('error', reject);
    });

    assert.equal(downloaded.length, movieBytes.length);
    assert.deepEqual(downloaded, movieBytes);
    ws.close();
  } finally {
    await relay.close();
  }
});

test('timingSafeSecretEqual rejects empty secrets and SessionManager purges abandoned offline sessions', () => {
  assert.equal(timingSafeSecretEqual('', ''), false);
  assert.equal(timingSafeSecretEqual('secret', ''), false);
  assert.equal(timingSafeSecretEqual('', 'secret'), false);
  assert.equal(timingSafeSecretEqual('secret', 'secret'), true);

  const mgr = new SessionManager(10, 60_000, 1_000, 500, 60_000);
  try {
    const fakeWs = { readyState: 1 } as unknown as WebSocket;
    const s = mgr.createSession(fakeWs, {
      filename: 'Test.mp4',
      mimeType: 'video/mp4',
      fileSizeBytes: 100,
      durationSeconds: 10,
      resolution: '1080p',
    });
    assert.ok(s);
    s.status = 'offline';
    s.offlineAt = Date.now() - 1000;
    mgr.pruneExpired(Date.now());
    assert.equal(mgr.activeCount(), 0);
    assert.equal(mgr.getStatus(s.token), 'expired');
  } finally {
    mgr.closeAll();
  }
});

test('Trusted proxy policy prevents X-Forwarded-For spoofing', () => {
  const fakeReq = (remoteAddress: string, xff?: string) =>
    ({
      socket: { remoteAddress },
      headers: xff ? { 'x-forwarded-for': xff } : {},
    }) as unknown as http.IncomingMessage;

  // Disabled policy always uses socket peer IP
  const disabled = compileTrustedProxyPolicy('false');
  assert.equal(extractClientIp(fakeReq('127.0.0.1', '198.51.100.2'), disabled), '127.0.0.1');

  // Private policy trusts loopback/Docker peers and peels right-most untrusted IP
  const privatePolicy = compileTrustedProxyPolicy('private');
  assert.equal(
    extractClientIp(fakeReq('::ffff:172.18.0.2', '1.2.3.4, 198.51.100.7, 127.0.0.1'), privatePolicy),
    '198.51.100.7',
  );
  // Direct untrusted internet peer cannot spoof X-Forwarded-For
  assert.equal(
    extractClientIp(fakeReq('203.0.113.9', '10.0.0.1, 198.51.100.7'), privatePolicy),
    '203.0.113.9',
  );

  // Explicit CIDR allowlist
  const custom = compileTrustedProxyPolicy('127.0.0.1,10.20.0.0/16');
  assert.equal(extractClientIp(fakeReq('10.20.5.4', '198.51.100.99'), custom), '198.51.100.99');
  assert.equal(extractClientIp(fakeReq('10.21.5.4', '198.51.100.99'), custom), '10.21.5.4');
});

test('Health check reports healthy status and graceful shutdown closes open WebSockets cleanly', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    gracefulShutdownTimeoutMs: 500,
  });

  const health = await httpRequest(`http://127.0.0.1:${relay.port}/health`);
  assert.equal(health.status, 200);
  const body = JSON.parse(health.body.toString('utf8'));
  assert.equal(body.ok, true);
  assert.equal(body.status, 'healthy');

  const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
  await new Promise<void>((r) => ws.once('open', () => r()));

  const closeCodePromise = new Promise<number>((resolve) => {
    ws.once('close', (code) => resolve(code));
  });

  // Calling close() twice must be idempotent and finish promptly with close code 1001
  await Promise.all([relay.close(), relay.close()]);
  const closeCode = await closeCodePromise;
  assert.equal(closeCode, 1001);
});

test('Browser Web Viewer renders valid JavaScript, fullscreen overlay controls, auto-hide, audio transcoding, and adaptive rebuffering', () => {
  const html = renderBrowserPlayerHtml({
    token: 'testtoken12345678',
    status: 'live',
    movie: {
      filename: 'Sample_Movie_4K.mkv',
      mimeType: 'video/x-matroska',
      fileSizeBytes: 1024 * 1024,
      durationSeconds: 7200,
      resolution: '2160p',
    },
  });

  // Extract inline script and verify it parses with zero JavaScript syntax errors
  const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
  assert.ok(scriptMatch, 'Expected inline script block in Web Viewer HTML');
  assert.doesNotThrow(() => new vm.Script(scriptMatch[1]));

  // Verify fixed CSS/JS behaviors for fullscreen, auto-hide, audio track switching, late probe switch, and non-pausing buffering
  assert.ok(html.includes('.player-card:fullscreen .controls'));
  assert.ok(html.includes('.player-card.playing:not(.controls-visible) .controls'));
  assert.ok(!html.includes('.stage:hover .center-play.hidden-playing'));
  assert.ok(html.includes('seek-buffered'));
  assert.ok(html.includes('buffering-pill'));
  assert.ok(html.includes('lastNonZeroVolume'));
  assert.ok(html.includes('/api/session/'));
  assert.ok(html.includes('/compatible?start='));
  assert.ok(html.includes('startAdaptiveRebuffer'));
  assert.ok(html.includes('applyProbeResult'));
  assert.ok(html.includes('late_probe_switch'));
  assert.ok(html.includes('probe_retry'));
  assert.ok(!html.includes('Pause playback momentarily so browser builds a real buffer cushion'));
  assert.ok(html.includes('never call video.pause()'));
  assert.ok(html.includes('audio-track-wrap'));
  assert.ok(html.includes("video.preload = 'auto'"));
});

test('RangeChunkCache caches aligned blocks cleanly and enforces memory bounds', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    chunkSizeBytes: 32 * 1024,
    sessionCacheBytes: 64 * 1024,
  });

  const movieBytes = crypto.randomBytes(128 * 1024);
  let phoneRangeRequests = 0;

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));

    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'range_request') {
          phoneRangeRequests += 1;
          const { requestId, start, end, chunkSize } = msg;
          let cursor = start;
          while (cursor <= end) {
            const nextEnd = Math.min(end, cursor + chunkSize - 1);
            ws.send(encodeBinaryFrame(FRAME_DATA, requestId, movieBytes.subarray(cursor, nextEnd + 1)));
            cursor = nextEnd + 1;
          }
          ws.send(encodeBinaryFrame(FRAME_END, requestId));
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'CacheTest.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: movieBytes.length,
      }),
    );
    const reg = await regPromise;

    // First read fetches 0-32767 (1 aligned block) from phone
    const r1 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=0-32767',
    });
    assert.equal(r1.status, 206);
    assert.deepEqual(r1.body, movieBytes.subarray(0, 32768));
    assert.equal(phoneRangeRequests, 1);

    // Repeating same sub-range hits bounded cache with zero additional phone requests
    const r2 = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=0-16383',
    });
    assert.equal(r2.status, 206);
    assert.deepEqual(r2.body, movieBytes.subarray(0, 16384));
    assert.equal(phoneRangeRequests, 1);

    // Verify LRU eviction stays strictly <= sessionCacheBytes (64 KB)
    await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`, {
      Range: 'bytes=32768-98303',
    });
    const session = relay.sessions.getSession(reg.sessionToken);
    assert.ok(session);
    assert.ok(session.cache.byteSize <= 64 * 1024);

    ws.close();
  } finally {
    await relay.close();
  }
});

test('MediaTranscoder inspects AC-3 audio over WebSocket range requests and transcodes audio to AAC while keeping H.264 video', async (t) => {
  const { execFileSync, spawnSync } = await import('node:child_process');
  const fs = await import('node:fs');
  const os = await import('node:os');
  const path = await import('node:path');

  const ffmpegCheck = spawnSync('ffmpeg', ['-version'], { stdio: 'ignore' });
  const ffprobeCheck = spawnSync('ffprobe', ['-version'], { stdio: 'ignore' });
  if (ffmpegCheck.status !== 0 || ffprobeCheck.status !== 0) {
    t.skip('ffmpeg/ffprobe not installed in environment');
    return;
  }

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'movielink-test-'));
  const mkvPath = path.join(tmpDir, 'sample_ac3.mkv');
  const outMp4Path = path.join(tmpDir, 'transcoded_out.mp4');

  // Create a 3s H.264 + AC-3 MKV test clip
  execFileSync(
    'ffmpeg',
    [
      '-y',
      '-f',
      'lavfi',
      '-i',
      'testsrc=duration=3:size=320x180:rate=24',
      '-f',
      'lavfi',
      '-i',
      'sine=frequency=440:duration=3',
      '-c:v',
      'libx264',
      '-preset',
      'ultrafast',
      '-c:a',
      'ac3',
      '-b:a',
      '192k',
      mkvPath,
    ],
    { stdio: 'ignore' },
  );

  const movieBytes = fs.readFileSync(mkvPath);
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    chunkSizeBytes: 64 * 1024,
  });

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));

    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'range_request') {
          const { requestId, start, end, chunkSize } = msg;
          let cursor = start;
          const sendNext = () => {
            if (ws.readyState !== WebSocket.OPEN) return;
            if (cursor > end) {
              ws.send(encodeBinaryFrame(FRAME_END, requestId));
              return;
            }
            const nextEnd = Math.min(end, cursor + chunkSize - 1);
            ws.send(encodeBinaryFrame(FRAME_DATA, requestId, movieBytes.subarray(cursor, nextEnd + 1)));
            cursor = nextEnd + 1;
            setImmediate(sendNext);
          };
          sendNext();
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'Sample_Movie_AC3.mkv',
        mimeType: 'video/x-matroska',
        fileSizeBytes: movieBytes.length,
        durationSeconds: 3,
        resolution: '360p',
      }),
    );
    const reg = await regPromise;

    // 1. /api/session/:token/media detects AC-3 as non-browser-native and requests AAC audio transcode
    const mediaRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/${reg.sessionToken}/media`,
    );
    assert.equal(mediaRes.status, 200);
    const media = JSON.parse(mediaRes.body.toString('utf8'));
    assert.equal(media.probed, true);
    assert.equal(media.ffmpegAvailable, true);
    assert.equal(media.needsAudioTranscode, true);
    assert.equal(media.canCopyVideo, true);
    assert.equal(media.video.codec, 'h264');
    assert.equal(media.audioTracks[0].codec, 'ac3');
    assert.equal(media.audioTracks[0].browserNative, false);

    // 2. /stream/:token/compatible streams fragmented MP4 with copied H.264 video + AAC stereo audio
    const transcodeRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}/compatible?start=1.0&audio=0&cid=testtab`,
    );
    assert.equal(transcodeRes.status, 200);
    assert.equal(transcodeRes.headers['content-type'], 'video/mp4');
    assert.equal(transcodeRes.headers['x-movielink-audio-mode'], 'aac-transcode');
    assert.equal(transcodeRes.headers['x-movielink-video-mode'], 'copy');
    assert.ok(transcodeRes.body.length > 1000);

    fs.writeFileSync(outMp4Path, transcodeRes.body);
    const outProbe = JSON.parse(
      execFileSync(
        'ffprobe',
        ['-v', 'quiet', '-print_format', 'json', '-show_streams', outMp4Path],
        { encoding: 'utf8' },
      ),
    );
    const outVideo = outProbe.streams.find((s: { codec_type: string }) => s.codec_type === 'video');
    const outAudio = outProbe.streams.find((s: { codec_type: string }) => s.codec_type === 'audio');
    assert.equal(outVideo.codec_name, 'h264');
    assert.equal(outAudio.codec_name, 'aac');
    assert.equal(outAudio.channels, 2);

    ws.close();
  } finally {
    await relay.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('Diagnostic logger hashes/redacts tokens and telemetry endpoint returns 204 for live sessions', async () => {
  const { sessionLogId, scrubLogValue } = await import('../src/logging/diagLogger.js');
  const rawToken = 'AbCdEfGhIjKlMnOpQrStUvWxYz123456';
  const sid = sessionLogId(rawToken);
  assert.equal(sid.length, 8);
  assert.notEqual(sid, rawToken.slice(0, 8));
  const scrubbed = scrubLogValue('/stream/' + rawToken + '/compatible?start=1');
  assert.ok(!scrubbed.includes(rawToken), 'scrubLogValue must redact raw session token in paths');
  assert.ok(scrubbed.includes('[REDACTED]'));

  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
  });

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));
    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') resolve(msg);
      });
    });
    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'TelemetryTest.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: 65536,
      }),
    );
    const reg = await regPromise;

    const okRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/${reg.sessionToken}/telemetry?ev=probe_result&timedOut=true&elapsedMs=3502`,
    );
    assert.equal(okRes.status, 204);

    const unknownRes = await httpRequest(
      `http://127.0.0.1:${relay.port}/api/session/nonexistenttoken123456/telemetry?ev=probe_result`,
    );
    assert.equal(unknownRes.status, 404);

    ws.close();
  } finally {
    await relay.close();
  }
});

test('RangeChunkCache stitches unaligned probe spans seamlessly into aligned blocks within memory limits', async () => {
  const { RangeChunkCache, AlignedBlockCollector } = await import('../src/proxy/RangeChunkCache.js');
  const totalSize = 300_000;
  const cache = new RangeChunkCache(64 * 1024, 512 * 1024);
  const collector = new AlignedBlockCollector(cache, totalSize);
  const raw = crypto.randomBytes(totalSize);

  // Feed an unaligned moov-like read starting at offset 50_000 (spanning 50_000..199_999) in 32KB pieces
  let cursor = 50_000;
  while (cursor < 200_000) {
    const end = Math.min(200_000, cursor + 32_768);
    collector.append(cursor, raw.subarray(cursor, end));
    cursor = end;
  }

  // Must return exact unaligned span + following aligned blocks (50_000..196_607 = 146_608 bytes)
  const hit = cache.readContiguous(50_000, 196_607);
  assert.ok(hit, 'Expected contiguous cache hit starting at unaligned offset');
  assert.equal(hit.length, 146_608);
  assert.deepEqual(hit, raw.subarray(50_000, 196_608));
  assert.ok(cache.byteSize <= 512 * 1024);
});

test('StreamingProxy slow-start grants small initial window (256KB) and ramps via credit_grant', async () => {
  const relay = await startRelayServer({
    port: 0,
    publicBaseUrl: 'https://relay.test.movielink',
    chunkSizeBytes: 64 * 1024,
    streamInitialWindowBytes: 256 * 1024,
    streamWindowBytes: 2 * 1024 * 1024,
    sessionCacheBytes: 0,
  });

  const movieBytes = crypto.randomBytes(1_536 * 1024); // 1.5 MB
  let initialWindowSeen = 0;
  let creditGrantsSeen = 0;

  try {
    const ws = new WebSocket(`ws://127.0.0.1:${relay.port}/ws/host`);
    await new Promise<void>((r) => ws.once('open', () => r()));

    const credits = new Map<string, number>();
    const regPromise = new Promise<{ sessionToken: string }>((resolve) => {
      ws.on('message', (raw, isBinary) => {
        if (isBinary) return;
        const msg = JSON.parse(raw.toString('utf8'));
        if (msg.type === 'session_registered') {
          resolve(msg);
          return;
        }
        if (msg.type === 'credit_grant') {
          creditGrantsSeen += 1;
          credits.set(msg.requestId, (credits.get(msg.requestId) ?? 0) + msg.bytes);
          return;
        }
        if (msg.type === 'range_request') {
          const { requestId, start, end, chunkSize, windowBytes } = msg;
          initialWindowSeen = windowBytes;
          credits.set(requestId, windowBytes);
          let cursor = start;
          const pump = () => {
            if (ws.readyState !== WebSocket.OPEN) return;
            while (cursor <= end) {
              const nextEnd = Math.min(end, cursor + chunkSize - 1);
              const sliceLen = nextEnd - cursor + 1;
              const avail = credits.get(requestId) ?? 0;
              if (avail < sliceLen) {
                setTimeout(pump, 5);
                return;
              }
              credits.set(requestId, avail - sliceLen);
              ws.send(encodeBinaryFrame(FRAME_DATA, requestId, movieBytes.subarray(cursor, nextEnd + 1)));
              cursor = nextEnd + 1;
            }
            ws.send(encodeBinaryFrame(FRAME_END, requestId));
          };
          pump();
        }
      });
    });

    ws.send(
      JSON.stringify({
        type: 'register_session',
        filename: 'SlowStart.mp4',
        mimeType: 'video/mp4',
        fileSizeBytes: movieBytes.length,
      }),
    );
    const reg = await regPromise;

    const fullRes = await httpRequest(`http://127.0.0.1:${relay.port}/stream/${reg.sessionToken}`);
    assert.equal(fullRes.status, 200);
    assert.equal(fullRes.body.length, movieBytes.length);
    assert.deepEqual(fullRes.body, movieBytes);
    assert.equal(initialWindowSeen, 256 * 1024, 'Initial window must start at 256KB to avoid 6MB probe/seek bloat');
    assert.ok(creditGrantsSeen >= 2, 'Expected dynamic credit_grant ramp-ups for full 1.5MB stream');

    ws.close();
  } finally {
    await relay.close();
  }
});

test('Internal stream path refuses requests forwarded by a tunnel', async () => {
  const relay = await startRelayServer({ port: 0, publicBaseUrl: 'https://relay.test.movielink' });
  try {
    for (const header of ['x-forwarded-for', 'cf-connecting-ip']) {
      const res = await fetch(`http://127.0.0.1:${relay.port}/internal/stream/abc`, {
        headers: { [header]: '203.0.113.9' },
      });
      assert.strictEqual(res.status, 403);
      await res.text();
    }
  } finally {
    await relay.close();
  }
});
