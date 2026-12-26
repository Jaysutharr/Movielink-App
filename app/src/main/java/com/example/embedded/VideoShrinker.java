package com.example.embedded;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.view.Surface;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Re-encodes a video to a lighter H.264 MP4 with the phone's hardware codecs. AAC audio is copied. */
final class VideoShrinker {
  interface Progress {
    void percent(int value);
  }

  volatile boolean cancelled;

  private static final long WAIT_US = 10_000;

  void shrink(Context context, Uri source, File target, int shortSide, int bitrate, Progress progress)
      throws IOException, InterruptedException {
    long durationUs = 0;
    int rotation = 0;
    MediaMetadataRetriever info = new MediaMetadataRetriever();
    try {
      info.setDataSource(context, source);
      durationUs = number(info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) * 1000;
      rotation = (int) number(info.extractMetadata(24)); // METADATA_KEY_VIDEO_ROTATION
    } finally {
      info.release();
    }

    MediaExtractor video = new MediaExtractor();
    MediaExtractor audio = new MediaExtractor();
    MediaCodec decoder = null;
    MediaCodec encoder = null;
    MediaMuxer muxer = null;
    Gl gl = null;
    boolean finished = false;
    try {
      video.setDataSource(context, source, null);
      audio.setDataSource(context, source, null);
      MediaFormat in = select(video, "video/");
      if (in == null) throw new IOException("No video found in this file.");
      MediaFormat sound = select(audio, "audio/");
      if (sound != null && !"audio/mp4a-latm".equals(sound.getString(MediaFormat.KEY_MIME))) {
        throw new IOException("This file's sound format cannot be copied. Please share the original.");
      }

      int width = in.getInteger(MediaFormat.KEY_WIDTH);
      int height = in.getInteger(MediaFormat.KEY_HEIGHT);
      double scale = Math.min(1.0, (double) shortSide / Math.min(width, height));
      int outWidth = roundTo16(width * scale);
      int outHeight = roundTo16(height * scale);

      MediaFormat out = MediaFormat.createVideoFormat("video/avc", outWidth, outHeight);
      out.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
      out.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
      out.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
      out.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
      encoder = MediaCodec.createEncoderByType("video/avc");
      encoder.configure(out, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
      gl = new Gl(encoder.createInputSurface(), outWidth, outHeight);
      encoder.start();

      // Keep the frames as stored and write the rotation into the new file instead.
      in.setInteger("rotation-degrees", 0);
      decoder = MediaCodec.createDecoderByType(in.getString(MediaFormat.KEY_MIME));
      decoder.configure(in, gl.decoderSurface, null, 0);
      decoder.start();

      muxer = new MediaMuxer(target.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      muxer.setOrientationHint(rotation);

      MediaCodec.BufferInfo decoded = new MediaCodec.BufferInfo();
      MediaCodec.BufferInfo encoded = new MediaCodec.BufferInfo();
      MediaCodec.BufferInfo audioInfo = new MediaCodec.BufferInfo();
      ByteBuffer audioBuffer = ByteBuffer.allocate(1024 * 1024);
      int videoTrack = -1;
      int audioTrack = -1;
      boolean inputDone = false;
      boolean decodeDone = false;
      long nextFrameUs = 0;
      long lastProgressAt = System.currentTimeMillis();
      int lastPercent = -1;

      while (true) {
        if (cancelled) throw new InterruptedException();
        if (System.currentTimeMillis() - lastProgressAt > 30_000) {
          throw new IOException("The phone's video converter stopped responding.");
        }

        if (!inputDone) {
          int index = decoder.dequeueInputBuffer(WAIT_US);
          if (index >= 0) {
            int size = video.readSampleData(decoder.getInputBuffer(index), 0);
            if (size < 0) {
              decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
              inputDone = true;
            } else {
              decoder.queueInputBuffer(index, 0, size, video.getSampleTime(), 0);
              video.advance();
            }
          }
        }

        // Empty the encoder first so that drawing the next frame cannot block.
        while (true) {
          int index = encoder.dequeueOutputBuffer(encoded, decodeDone ? WAIT_US : 0);
          if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            videoTrack = muxer.addTrack(encoder.getOutputFormat());
            if (sound != null) audioTrack = muxer.addTrack(sound);
            muxer.start();
          } else if (index >= 0) {
            boolean config = (encoded.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
            boolean end = (encoded.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            if (!config && encoded.size > 0) {
              // Write sound up to this moment first, so sound and picture sit together in the file.
              if (sound != null) {
                copyAudio(audio, muxer, audioTrack, audioBuffer, audioInfo, encoded.presentationTimeUs);
              }
              muxer.writeSampleData(videoTrack, encoder.getOutputBuffer(index), encoded);
              lastProgressAt = System.currentTimeMillis();
              int percent = durationUs > 0 ? (int) Math.min(99, encoded.presentationTimeUs * 100 / durationUs) : 0;
              if (percent != lastPercent) progress.percent(lastPercent = percent);
            }
            encoder.releaseOutputBuffer(index, false);
            if (end) {
              if (sound != null) copyAudio(audio, muxer, audioTrack, audioBuffer, audioInfo, Long.MAX_VALUE);
              muxer.stop();
              finished = true;
              return;
            }
          } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
            break;
          }
        }

        if (!decodeDone) {
          int index = decoder.dequeueOutputBuffer(decoded, WAIT_US);
          if (index >= 0) {
            boolean end = (decoded.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            // 60 fps recordings are thinned to about 30 fps.
            boolean draw = decoded.size > 0 && decoded.presentationTimeUs >= nextFrameUs;
            decoder.releaseOutputBuffer(index, draw);
            if (draw) {
              nextFrameUs = Math.max(nextFrameUs + 33_333, decoded.presentationTimeUs + 25_000);
              gl.drawFrame(decoded.presentationTimeUs);
              lastProgressAt = System.currentTimeMillis();
            }
            if (end) {
              decodeDone = true;
              encoder.signalEndOfInputStream();
            }
          }
        }
      }
    } finally {
      release(decoder);
      release(encoder);
      if (gl != null) gl.release();
      if (muxer != null) {
        try {
          muxer.release();
        } catch (RuntimeException ignored) {
          // a half-written file is deleted below
        }
      }
      video.release();
      audio.release();
      if (!finished) target.delete();
    }
  }

  private static void copyAudio(MediaExtractor audio, MediaMuxer muxer, int track, ByteBuffer buffer,
      MediaCodec.BufferInfo info, long untilUs) {
    while (true) {
      long time = audio.getSampleTime();
      if (audio.getSampleTrackIndex() < 0 || time > untilUs) return;
      int size = audio.readSampleData(buffer, 0);
      if (size < 0) return;
      info.set(0, size, Math.max(0, time), MediaCodec.BUFFER_FLAG_SYNC_FRAME);
      muxer.writeSampleData(track, buffer, info);
      audio.advance();
    }
  }

  private static MediaFormat select(MediaExtractor extractor, String prefix) {
    for (int i = 0; i < extractor.getTrackCount(); i++) {
      MediaFormat format = extractor.getTrackFormat(i);
      if (format.getString(MediaFormat.KEY_MIME).startsWith(prefix)) {
        extractor.selectTrack(i);
        return format;
      }
    }
    return null;
  }

  private static void release(MediaCodec codec) {
    if (codec == null) return;
    try {
      codec.stop();
    } catch (RuntimeException ignored) {
      // it was never started, or already failed
    }
    codec.release();
  }

  private static long number(String text) {
    try {
      return Long.parseLong(text);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  static int roundTo16(double value) {
    return Math.max(16, (int) Math.round(value / 16.0) * 16);
  }

  /** Draws decoded frames, scaled, onto the encoder's input surface. */
  private static final class Gl implements SurfaceTexture.OnFrameAvailableListener {
    private final Surface encoderSurface;
    final Surface decoderSurface;
    private final SurfaceTexture texture;
    private final EGLDisplay display;
    private final EGLContext context;
    private final EGLSurface surface;
    private final int program;
    private final int textureId;
    private final Object lock = new Object();
    private boolean frameReady;
    private final float[] matrix = new float[16];
    private final FloatBuffer corners;

    Gl(Surface target, int width, int height) throws IOException {
      encoderSurface = target;
      display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
      int[] version = new int[2];
      if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw new IOException("Graphics setup failed.");
      int[] wanted = {
        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
        0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE
      };
      EGLConfig[] configs = new EGLConfig[1];
      int[] count = new int[1];
      if (!EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) || count[0] == 0) {
        throw new IOException("Graphics setup failed.");
      }
      context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
          new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
      surface = EGL14.eglCreateWindowSurface(display, configs[0], target, new int[] {EGL14.EGL_NONE}, 0);
      if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IOException("Graphics setup failed.");

      program = GLES20.glCreateProgram();
      attach(GLES20.GL_VERTEX_SHADER,
          "attribute vec4 position; uniform mat4 matrix; varying vec2 at;"
              + "void main(){ gl_Position = position;"
              + " at = (matrix * vec4(position.xy * 0.5 + 0.5, 0.0, 1.0)).xy; }");
      attach(GLES20.GL_FRAGMENT_SHADER,
          "#extension GL_OES_EGL_image_external : require\n"
              + "precision mediump float; varying vec2 at; uniform samplerExternalOES image;"
              + "void main(){ gl_FragColor = texture2D(image, at); }");
      GLES20.glLinkProgram(program);
      int[] linked = new int[1];
      GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
      if (linked[0] == 0) throw new IOException("Graphics setup failed.");

      int[] ids = new int[1];
      GLES20.glGenTextures(1, ids, 0);
      textureId = ids[0];
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      texture = new SurfaceTexture(textureId);
      // The callback arrives on the app's main thread while the worker thread waits for it.
      texture.setOnFrameAvailableListener(this);
      decoderSurface = new Surface(texture);
      corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
      corners.put(new float[] {-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
      GLES20.glViewport(0, 0, width, height);
    }

    private void attach(int type, String source) {
      int shader = GLES20.glCreateShader(type);
      GLES20.glShaderSource(shader, source);
      GLES20.glCompileShader(shader);
      GLES20.glAttachShader(program, shader);
    }

    @Override
    public void onFrameAvailable(SurfaceTexture ignored) {
      synchronized (lock) {
        frameReady = true;
        lock.notifyAll();
      }
    }

    void drawFrame(long timeUs) throws IOException, InterruptedException {
      synchronized (lock) {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!frameReady) {
          long left = deadline - System.currentTimeMillis();
          if (left <= 0) throw new IOException("The phone's video decoder stopped responding.");
          lock.wait(left);
        }
        frameReady = false;
      }
      texture.updateTexImage();
      texture.getTransformMatrix(matrix);
      GLES20.glUseProgram(program);
      int position = GLES20.glGetAttribLocation(program, "position");
      GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 8, corners);
      GLES20.glEnableVertexAttribArray(position);
      GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, matrix, 0);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
      EGLExt.eglPresentationTimeANDROID(display, surface, timeUs * 1000);
      EGL14.eglSwapBuffers(display, surface);
    }

    void release() {
      decoderSurface.release();
      texture.release();
      EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
      EGL14.eglDestroySurface(display, surface);
      EGL14.eglDestroyContext(display, context);
      encoderSurface.release();
    }
  }
}
