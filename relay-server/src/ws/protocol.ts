export const FRAME_DATA = 0x01;
export const FRAME_END = 0x02;
export const FRAME_ERROR = 0x03;
export const REQUEST_ID_BYTE_LENGTH = 36;
export const BINARY_HEADER_LENGTH = 1 + REQUEST_ID_BYTE_LENGTH;

export interface MovieMetadata {
  filename: string;
  mimeType: string;
  fileSizeBytes: number;
  durationSeconds: number;
  resolution: string;
}

export type HostControlMessage =
  | {
      type: 'register_session';
      filename: string;
      mimeType: string;
      fileSizeBytes: number;
      durationSeconds?: number;
      resolution?: string;
      registrationKey?: string;
    }
  | {
      type: 'reconnect_session';
      sessionToken: string;
      hostSecret: string;
      registrationKey?: string;
    }
  | {
      type: 'stop_session';
      sessionToken: string;
      hostSecret?: string;
      registrationKey?: string;
    }
  | {
      type: 'ping';
      ts?: number;
    };

export type RelayControlMessage =
  | {
      type: 'session_registered';
      sessionToken: string;
      hostSecret: string;
      publicUrl: string;
      watchUrl: string;
      streamUrl: string;
      chunkSizeBytes: number;
      windowBytes: number;
    }
  | {
      type: 'range_request';
      requestId: string;
      start: number;
      end: number;
      chunkSize: number;
      windowBytes: number;
    }
  | {
      type: 'credit_grant';
      requestId: string;
      bytes: number;
    }
  | {
      type: 'cancel_request';
      requestId: string;
    }
  | {
      type: 'error';
      code: string;
      message: string;
    }
  | {
      type: 'pong';
      ts: number;
    };

export function encodeBinaryFrame(frameType: number, requestId: string, payload?: Buffer): Buffer {
  const idBuf = Buffer.from(requestId.padEnd(REQUEST_ID_BYTE_LENGTH, ' ').slice(0, REQUEST_ID_BYTE_LENGTH), 'ascii');
  const header = Buffer.allocUnsafe(BINARY_HEADER_LENGTH);
  header[0] = frameType;
  idBuf.copy(header, 1);
  if (payload && payload.length > 0) {
    return Buffer.concat([header, payload]);
  }
  return header;
}

export function decodeBinaryFrame(data: Buffer): {
  frameType: number;
  requestId: string;
  payload: Buffer;
} | null {
  if (data.length < BINARY_HEADER_LENGTH) {
    return null;
  }
  const frameType = data[0];
  const requestId = data.subarray(1, BINARY_HEADER_LENGTH).toString('ascii').trim();
  const payload = data.subarray(BINARY_HEADER_LENGTH);
  return { frameType, requestId, payload };
}
