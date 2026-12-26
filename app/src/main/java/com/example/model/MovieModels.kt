package com.example.model

import android.graphics.Bitmap
import android.net.Uri

enum class VideoCompatibility {
  UNIVERSAL_BROWSER,
  CHROMIUM_MOST_BROWSERS,
  LIMITED_OR_UNSUPPORTED,
}

data class MovieInfo(
  val id: String,
  val contentUri: Uri,
  val filename: String,
  val mimeType: String,
  val formatBadge: String,
  val fileSizeBytes: Long,
  val sizeFormatted: String,
  val codecLabel: String,
  val durationFormatted: String,
  val durationSeconds: Long,
  val resolution: String,
  val compatibility: VideoCompatibility,
  val compatibilityNote: String?,
  val hasPersistablePermission: Boolean,
  val thumbnailBitmap: Bitmap? = null,
)

data class RelayConfig(
  val relayBaseUrl: String = "",
  val hostRegistrationKey: String = "",
) {
  val isConfigured: Boolean
    get() = RelayUrlValidator.validate(relayBaseUrl).isValid
}

object RelayUrlValidator {
  private val LOCAL_DEV_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

  private val PRIVATE_LAN_HOST =
    Regex("""(10\.\d{1,3}|192\.168|172\.(1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}""")

  data class Result(val isValid: Boolean, val normalizedUrl: String = "", val error: String? = null)

  fun validate(rawUrl: String, allowLocalHttp: Boolean = com.example.BuildConfig.DEBUG): Result {
    val trimmed = rawUrl.trim().trimEnd('/')
    if (trimmed.isBlank()) {
      return Result(false, error = "Relay URL is required.")
    }
    if (trimmed.contains("example.com", ignoreCase = true)) {
      return Result(false, error = "Replace the example placeholder with your relay domain.")
    }
    val parsed =
      runCatching { java.net.URI(trimmed) }.getOrNull()
        ?: return Result(false, error = "Enter a valid URL (e.g. https://relay.yourdomain.com).")
    val scheme = parsed.scheme?.lowercase() ?: ""
    val host = parsed.host?.lowercase() ?: ""
    if (host.isBlank()) {
      return Result(false, error = "Relay URL must include a valid domain or host.")
    }
    return when (scheme) {
      "https" -> Result(true, normalizedUrl = trimmed)
      "http" -> {
        if ((allowLocalHttp && host in LOCAL_DEV_HOSTS) || PRIVATE_LAN_HOST.matches(host)) {
          Result(true, normalizedUrl = trimmed)
        } else {
          Result(
            false,
            error = "Use https://, or http:// with your laptop Wi-Fi IP such as http://192.168.1.5:8080",
          )
        }
      }
      else -> Result(false, error = "Relay URL must start with https://.")
    }
  }
}

data class StreamSession(
  val token: String,
  val hostSecret: String,
  val publicUrl: String,
  val watchUrl: String,
  val streamUrl: String,
  val displayHostPath: String,
  val chunkSizeBytes: Int,
  val windowBytes: Int,
)

sealed interface ServerState {
  data object Offline : ServerState

  data class Starting(val progress: Float, val stepLabel: String) : ServerState

  data class Live(val session: StreamSession) : ServerState

  data class Reconnecting(
    val session: StreamSession,
    val attempt: Int,
    val maxAttempts: Int,
    val reason: String,
  ) : ServerState

  data class Error(
    val title: String,
    val message: String,
    val isExpired: Boolean = false,
  ) : ServerState
}

enum class BrowserStreamState {
  LIVE_STREAM,
  CONNECTION_LOST,
  SERVER_OFFLINE,
  LINK_EXPIRED,
}

enum class AppScreen {
  HOST,
  BROWSER_PLAYER,
}

data class MovieLinkUiState(
  val selectedMovie: MovieInfo? = null,
  val relayConfig: RelayConfig = RelayConfig(),
  val serverState: ServerState = ServerState.Offline,
  val uptimeSeconds: Long = 0L,
  val activeTransfersCount: Int = 0,
  val bytesStreamedTotal: Long = 0L,
  val currentScreen: AppScreen = AppScreen.HOST,
  val browserState: BrowserStreamState = BrowserStreamState.LIVE_STREAM,
  val isPlaying: Boolean = false,
  val isMuted: Boolean = false,
  val volumeLevel: Float = 1f,
  val playbackPositionSeconds: Long = 0L,
  val isFullscreen: Boolean = false,
  val copiedFeedback: Boolean = false,
  val shareFeedback: Boolean = false,
  val isLoadingMovie: Boolean = false,
  val fileErrorMessage: String? = null,
  val hasExpiredSession: Boolean = false,
  val lastSessionDisplayPath: String? = null,
  val showRelayConfigDialog: Boolean = false,
  val isBatteryOptimizationIgnored: Boolean = true,
  val showBatteryOptimizationPrompt: Boolean = false,
)
