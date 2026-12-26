package com.example.files

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.model.MovieInfo
import com.example.utils.Formatters
import com.example.utils.VideoFormatValidator
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

object SafMoviePickerHelper {

  fun takePersistableReadPermission(context: Context, uri: Uri): Boolean {
    if (com.example.embedded.MakeSmaller.isOwnCopy(uri)) return true
    return runCatching {
      context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
      true
    }
      .getOrDefault(false)
  }

  fun verifyReadable(context: Context, uri: Uri): Boolean {
    return runCatching {
      context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).use { fis ->
          fis.channel.position(0L)
          true
        }
      } ?: false
    }
      .getOrDefault(false)
  }

  fun extractMetadata(
    context: Context,
    uri: Uri,
    hasPersistablePermission: Boolean,
  ): Result<MovieInfo> {
    return runCatching {
      val resolver = context.contentResolver
      var displayName = "Selected_Movie.mp4"
      var fileSizeBytes = 0L

      resolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
          if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) {
              cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
            }
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
              fileSizeBytes = cursor.getLong(sizeIdx)
            }
          }
        }

      resolver.openFileDescriptor(uri, "r")?.use { pfd ->
        if (fileSizeBytes <= 0L && pfd.statSize > 0L) {
          fileSizeBytes = pfd.statSize
        }
        try {
          FileInputStream(pfd.fileDescriptor).use { fis -> fis.channel.position(0L) }
        } catch (ioe: IOException) {
          throw IOException(
            "Selected video is from a non-seekable provider (such as an uncached cloud stream). Please choose a local file.",
            ioe,
          )
        }
      } ?: error("Unable to open selected video file.")

      require(fileSizeBytes > 0L) {
        "Unable to read file size or file is empty. Ensure the selected video is readable."
      }

      val rawMime = resolver.getType(uri)
      val validation = VideoFormatValidator.validate(displayName, rawMime)

      var durationMs = 0L
      var width = 0
      var height = 0
      var frameBitmap: Bitmap? = null

      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uri)
        durationMs =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: 0L
        width =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            ?: 0
        height =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            ?: 0
        val frameTimeUs = if (durationMs > 2000L) 1_500_000L else 0L
        frameBitmap = extractScaledThumbnail(retriever, frameTimeUs)
      } catch (_: Exception) {
        // Container metadata may be partial for some MKV/custom streams
      } finally {
        runCatching { retriever.release() }
      }

      val durationSec = (durationMs / 1000L).coerceAtLeast(0L)
      MovieInfo(
        id = uri.toString(),
        contentUri = uri,
        filename = displayName,
        mimeType = validation.normalizedMimeType,
        formatBadge = validation.formatBadge,
        fileSizeBytes = fileSizeBytes,
        sizeFormatted = Formatters.formatBytes(fileSizeBytes),
        codecLabel = validation.codecLabel,
        durationFormatted = Formatters.formatDuration(durationSec),
        durationSeconds = durationSec,
        resolution = Formatters.formatResolution(width, height),
        compatibility = validation.compatibility,
        compatibilityNote = validation.compatibilityNote,
        hasPersistablePermission = hasPersistablePermission,
        thumbnailBitmap = frameBitmap,
      )
    }
  }

  private fun extractScaledThumbnail(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      val scaled =
        runCatching {
          retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 360)
        }
          .getOrNull()
      if (scaled != null) return scaled
    }
    val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
    if (raw.width <= 640 && raw.height <= 360) return raw
    val ratio = minOf(640f / raw.width.toFloat(), 360f / raw.height.toFloat())
    val targetW = (raw.width * ratio).toInt().coerceAtLeast(1)
    val targetH = (raw.height * ratio).toInt().coerceAtLeast(1)
    val resized = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
    if (resized !== raw) raw.recycle()
    return resized
  }

  /**
   * Streams a byte range [start..end] from the SAF Uri in bounded chunks without loading the
   * movie into RAM. Returns true when all bytes through [end] were transmitted, or false if
   * cancelled via [awaitPermit]. Throws IOException on unexpected EOF or non-seekable descriptors.
   */
  suspend fun streamRangeChunks(
    context: Context,
    uri: Uri,
    start: Long,
    end: Long,
    chunkSize: Int,
    awaitPermit: suspend (Int) -> Boolean,
    onChunk: suspend (ByteArray) -> Unit,
  ): Boolean {
    val resolver = context.contentResolver
    val pfd =
      resolver.openFileDescriptor(uri, "r")
        ?: error("File access permission lost or movie file no longer exists.")

    pfd.use { descriptor ->
      FileInputStream(descriptor.fileDescriptor).use { fis ->
        val channel = fis.channel
        try {
          channel.position(start)
        } catch (ioe: IOException) {
          throw IOException("Movie file is not seekable for byte-range streaming.", ioe)
        }

        var cursor = start
        val buffer = ByteArray(chunkSize)

        while (cursor <= end) {
          val remaining = (end - cursor + 1L).coerceAtMost(chunkSize.toLong()).toInt()
          if (!awaitPermit(remaining)) {
            return false
          }
          val byteBuf = ByteBuffer.wrap(buffer, 0, remaining)
          var totalRead = 0
          while (totalRead < remaining) {
            val read = channel.read(byteBuf)
            if (read <= 0) break
            totalRead += read
          }
          if (totalRead <= 0) {
            throw IOException("Unexpected EOF at offset $cursor (expected up to $end); file may be truncated.")
          }

          val payload = if (totalRead == buffer.size) buffer.copyOf() else buffer.copyOf(totalRead)
          onChunk(payload)
          cursor += totalRead
        }
        return true
      }
    }
  }
}
