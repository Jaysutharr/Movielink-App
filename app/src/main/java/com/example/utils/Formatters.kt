package com.example.utils

import com.example.model.VideoCompatibility
import java.util.Locale
import kotlin.math.roundToInt

object Formatters {
  fun formatDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
  }

  fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) {
      return String.format(Locale.US, "%.2f GB", gb)
    }
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) {
      return "${mb.roundToInt()} MB"
    }
    val kb = (bytes / 1024.0).roundToInt().coerceAtLeast(1)
    return "$kb KB"
  }

  fun formatResolution(width: Int, height: Int): String {
    val minDim = minOf(width, height)
    val maxDim = maxOf(width, height)
    return when {
      maxDim >= 3800 || minDim >= 2100 -> "4K"
      maxDim >= 2500 || minDim >= 1400 -> "1440p"
      maxDim >= 1900 || minDim >= 1000 -> "1080p"
      maxDim >= 1200 || minDim >= 700 -> "720p"
      minDim > 0 -> "${minDim}p"
      else -> "HD"
    }
  }
}

object VideoFormatValidator {

  data class ValidationResult(
    val formatBadge: String,
    val normalizedMimeType: String,
    val codecLabel: String,
    val compatibility: VideoCompatibility,
    val compatibilityNote: String?,
  )

  fun validate(filename: String, rawMimeType: String?): ValidationResult {
    val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)
    val mime = (rawMimeType ?: "").lowercase(Locale.US)

    return when {
      ext == "mp4" || ext == "m4v" || mime == "video/mp4" ->
        ValidationResult(
          formatBadge = "MP4",
          normalizedMimeType = "video/mp4",
          codecLabel = "MP4 • H.264",
          compatibility = VideoCompatibility.UNIVERSAL_BROWSER,
          compatibilityNote = null,
        )
      ext == "webm" || mime == "video/webm" ->
        ValidationResult(
          formatBadge = "WEBM",
          normalizedMimeType = "video/webm",
          codecLabel = "WEBM • VP9",
          compatibility = VideoCompatibility.UNIVERSAL_BROWSER,
          compatibilityNote = null,
        )
      ext == "mov" || mime == "video/quicktime" ->
        ValidationResult(
          formatBadge = "MOV",
          normalizedMimeType = "video/mp4",
          codecLabel = "MOV • H.264",
          compatibility = VideoCompatibility.CHROMIUM_MOST_BROWSERS,
          compatibilityNote = "MOV streams best in Chrome, Safari, and Edge.",
        )
      ext == "mkv" || mime == "video/x-matroska" ->
        ValidationResult(
          formatBadge = "MKV",
          normalizedMimeType = "video/x-matroska",
          codecLabel = "MKV • HEVC/H.264",
          compatibility = VideoCompatibility.CHROMIUM_MOST_BROWSERS,
          compatibilityNote = "MKV playback depends on the viewer's browser codecs (Chrome/Edge recommended).",
        )
      ext == "3gp" || mime == "video/3gpp" ->
        ValidationResult(
          formatBadge = "3GP",
          normalizedMimeType = "video/3gpp",
          codecLabel = "3GP • MPEG-4",
          compatibility = VideoCompatibility.CHROMIUM_MOST_BROWSERS,
          compatibilityNote = "Older 3GP containers may not play in all desktop browsers.",
        )
      mime.startsWith("video/") ->
        ValidationResult(
          formatBadge = ext.uppercase(Locale.US).ifBlank { "VIDEO" },
          normalizedMimeType = mime,
          codecLabel = "${ext.uppercase(Locale.US).ifBlank { "VIDEO" }} Stream",
          compatibility = VideoCompatibility.LIMITED_OR_UNSUPPORTED,
          compatibilityNote = "This video format may have limited browser support. MP4 or WebM works best.",
        )
      else ->
        ValidationResult(
          formatBadge = ext.uppercase(Locale.US).ifBlank { "FILE" },
          normalizedMimeType = "application/octet-stream",
          codecLabel = "Unsupported Format",
          compatibility = VideoCompatibility.LIMITED_OR_UNSUPPORTED,
          compatibilityNote = "Unsupported video format for browser playback. Please select an MP4, WebM, MOV, or MKV file.",
        )
    }
  }
}
