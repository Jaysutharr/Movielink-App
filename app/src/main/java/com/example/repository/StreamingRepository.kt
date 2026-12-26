package com.example.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import com.example.files.SafMoviePickerHelper
import com.example.model.AppScreen
import com.example.model.BrowserStreamState
import com.example.model.MovieLinkUiState
import com.example.model.RelayConfig
import com.example.model.ServerState
import com.example.model.StreamSession
import com.example.network.KtorRelayClient
import com.example.network.RelaySessionCallbacks
import com.example.service.MovieLinkForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StreamingRepository private constructor(private val appContext: Context) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val configRepo = RelayConfigRepository(appContext)
  private val relayClient = KtorRelayClient(appContext)

  private val _uiState = MutableStateFlow(MovieLinkUiState())
  val uiState: StateFlow<MovieLinkUiState> = _uiState.asStateFlow()

  private var uptimeJob: Job? = null
  private var copyJob: Job? = null
  private var shareJob: Job? = null

  init {
    refreshBatteryOptimizationStatus()
    scope.launch {
      configRepo.relayConfigFlow.collect { cfg ->
        _uiState.update { it.copy(relayConfig = cfg) }
      }
    }
    scope.launch {
      val savedUriStr = runCatching { configRepo.selectedMovieUriFlow.first() }.getOrNull()
      if (!savedUriStr.isNullOrBlank()) {
        val uri = Uri.parse(savedUriStr)
        val readable = withContext(Dispatchers.IO) { SafMoviePickerHelper.verifyReadable(appContext, uri) }
        if (readable) {
          val result = withContext(Dispatchers.IO) {
            SafMoviePickerHelper.extractMetadata(appContext, uri, hasPersistablePermission = true)
          }
          result.onSuccess { movie ->
            _uiState.update {
              if (it.selectedMovie == null) it.copy(selectedMovie = movie) else it
            }
          }
        } else {
          configRepo.saveSelectedMovieUri(null)
          _uiState.update {
            if (it.selectedMovie == null) {
              it.copy(
                fileErrorMessage = "Access to your previously selected movie expired or the file moved. Please select it again."
              )
            } else it
          }
        }
      }
    }
  }

  fun refreshBatteryOptimizationStatus() {
    val ignored =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        runCatching {
          val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
          pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        }
          .getOrDefault(true)
      } else {
        true
      }
    _uiState.update { it.copy(isBatteryOptimizationIgnored = ignored) }
  }

  fun selectMovie(uri: Uri) {
    com.example.embedded.MakeSmaller.offer(uri)
    scope.launch {
      _uiState.update { it.copy(isLoadingMovie = true, fileErrorMessage = null) }
      val persisted = SafMoviePickerHelper.takePersistableReadPermission(appContext, uri)
      val result =
        withContext(Dispatchers.IO) {
          SafMoviePickerHelper.extractMetadata(appContext, uri, persisted)
        }
      result.fold(
        onSuccess = { movie ->
          if (persisted) {
            configRepo.saveSelectedMovieUri(uri.toString())
          }
          _uiState.update {
            it.copy(
              selectedMovie = movie,
              isLoadingMovie = false,
              fileErrorMessage = null,
              playbackPositionSeconds = 0L,
            )
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              isLoadingMovie = false,
              fileErrorMessage = err.localizedMessage ?: "Failed to read selected video.",
            )
          }
        },
      )
    }
  }

  fun removeSelectedMovie() {
    if (_uiState.value.serverState is ServerState.Live ||
      _uiState.value.serverState is ServerState.Starting ||
      _uiState.value.serverState is ServerState.Reconnecting
    ) {
      stopServer()
    }
    scope.launch { configRepo.saveSelectedMovieUri(null) }
    _uiState.update {
      it.copy(
        selectedMovie = null,
        fileErrorMessage = null,
        playbackPositionSeconds = 0L,
      )
    }
  }

  fun openRelayConfigDialog() {
    _uiState.update { it.copy(showRelayConfigDialog = true) }
  }

  fun dismissRelayConfigDialog() {
    _uiState.update { it.copy(showRelayConfigDialog = false) }
  }

  fun saveRelayConfig(relayBaseUrl: String, hostKey: String) {
    scope.launch {
      configRepo.saveRelayConfig(relayBaseUrl, hostKey)
      _uiState.update { it.copy(showRelayConfigDialog = false) }
    }
  }

  fun startServer() {
    val state = _uiState.value
    val movie = state.selectedMovie ?: run {
      _uiState.update { it.copy(fileErrorMessage = "Please select a movie file first.") }
      return
    }

    if (!SafMoviePickerHelper.verifyReadable(appContext, movie.contentUri)) {
      _uiState.update {
        it.copy(
          serverState =
            ServerState.Error(
              title = "File Access Lost",
              message = "Cannot read the selected movie file. Please tap Select Movie to grant access again.",
            )
        )
      }
      return
    }

    if (!state.relayConfig.isConfigured) {
      _uiState.update { it.copy(showRelayConfigDialog = true) }
      return
    }

    startForegroundHostService(movie.filename)
    beginRelayConnection(movie, state.relayConfig)
  }

  private fun beginRelayConnection(
    movie: com.example.model.MovieInfo,
    config: RelayConfig,
  ) {
    _uiState.update {
      it.copy(
        serverState = ServerState.Starting(0.15f, "Opening WebSocket tunnel"),
        uptimeSeconds = 0L,
        bytesStreamedTotal = 0L,
        activeTransfersCount = 0,
        hasExpiredSession = false,
      )
    }

    relayClient.start(
      scope = scope,
      movie = movie,
      config = config,
      callbacks =
        object : RelaySessionCallbacks {
          override fun onConnecting(progress: Float, stepLabel: String) {
            _uiState.update {
              it.copy(serverState = ServerState.Starting(progress, stepLabel))
            }
          }

          override fun onLive(session: StreamSession) {
            _uiState.update {
              it.copy(
                serverState = ServerState.Live(session),
                lastSessionDisplayPath = session.displayHostPath,
                hasExpiredSession = false,
              )
            }
            startUptimeTicker()
            updateForegroundNotification("Streaming: ${movie.filename}", session.publicUrl)
          }

          override fun onReconnecting(
            session: StreamSession,
            attempt: Int,
            maxAttempts: Int,
            reason: String,
          ) {
            _uiState.update {
              it.copy(
                serverState = ServerState.Reconnecting(session, attempt, maxAttempts, reason)
              )
            }
            updateForegroundNotification(
              "Reconnecting ($attempt/$maxAttempts)…",
              movie.filename,
            )
          }

          override fun onTransferStateChanged(activeCount: Int, bytesDelta: Long) {
            _uiState.update {
              it.copy(
                activeTransfersCount = activeCount,
                bytesStreamedTotal = it.bytesStreamedTotal + bytesDelta,
              )
            }
          }

          override fun onError(title: String, message: String, isExpired: Boolean) {
            uptimeJob?.cancel()
            stopForegroundHostService()
            _uiState.update {
              it.copy(
                serverState = ServerState.Error(title = title, message = message, isExpired = isExpired),
                hasExpiredSession = isExpired,
              )
            }
          }
        },
    )
  }

  fun cancelStarting() {
    stopServer()
  }

  fun stopServer() {
    uptimeJob?.cancel()
    relayClient.stop(scope)
    stopForegroundHostService()
    _uiState.update { state ->
      val hadLiveSession =
        state.serverState is ServerState.Live || state.serverState is ServerState.Reconnecting
      state.copy(
        serverState = ServerState.Offline,
        uptimeSeconds = 0L,
        activeTransfersCount = 0,
        hasExpiredSession = hadLiveSession || state.hasExpiredSession,
      )
    }
  }

  fun dismissErrorToOffline() {
    _uiState.update { it.copy(serverState = ServerState.Offline) }
  }

  fun onLinkCopied() {
    copyJob?.cancel()
    _uiState.update { it.copy(copiedFeedback = true) }
    copyJob =
      scope.launch {
        delay(1800L)
        _uiState.update { it.copy(copiedFeedback = false) }
      }
  }

  fun onLinkShared() {
    shareJob?.cancel()
    _uiState.update { it.copy(shareFeedback = true) }
    shareJob =
      scope.launch {
        delay(1800L)
        _uiState.update { it.copy(shareFeedback = false) }
      }
  }

  fun openBrowserPreview(initialState: BrowserStreamState? = null) {
    val resolved =
      initialState
        ?: when (val s = _uiState.value.serverState) {
          is ServerState.Live -> BrowserStreamState.LIVE_STREAM
          is ServerState.Reconnecting -> BrowserStreamState.CONNECTION_LOST
          is ServerState.Error ->
            if (s.isExpired) BrowserStreamState.LINK_EXPIRED else BrowserStreamState.SERVER_OFFLINE
          is ServerState.Offline,
          is ServerState.Starting ->
            if (_uiState.value.hasExpiredSession) BrowserStreamState.LINK_EXPIRED
            else BrowserStreamState.SERVER_OFFLINE
        }
    _uiState.update { it.copy(currentScreen = AppScreen.BROWSER_PLAYER, browserState = resolved) }
  }

  fun closeBrowserPreview() {
    _uiState.update { it.copy(currentScreen = AppScreen.HOST, isFullscreen = false) }
  }

  fun setBrowserState(state: BrowserStreamState) {
    _uiState.update { it.copy(browserState = state) }
  }

  fun retryBrowserConnection() {
    openBrowserPreview(null)
  }

  fun togglePlayPause() {
    _uiState.update { it.copy(isPlaying = !it.isPlaying) }
  }

  fun toggleMute() {
    _uiState.update { it.copy(isMuted = !it.isMuted) }
  }

  fun setVolume(level: Float) {
    val clamped = level.coerceIn(0f, 1f)
    _uiState.update { it.copy(volumeLevel = clamped, isMuted = clamped == 0f) }
  }

  fun seekToFraction(fraction: Float) {
    val dur = _uiState.value.selectedMovie?.durationSeconds?.coerceAtLeast(1L) ?: 1L
    _uiState.update { it.copy(playbackPositionSeconds = (dur * fraction.coerceIn(0f, 1f)).toLong()) }
  }

  fun updatePlaybackPosition(seconds: Long) {
    val dur = _uiState.value.selectedMovie?.durationSeconds?.coerceAtLeast(1L) ?: Long.MAX_VALUE
    _uiState.update { it.copy(playbackPositionSeconds = seconds.coerceIn(0L, dur)) }
  }

  fun toggleFullscreen() {
    _uiState.update { it.copy(isFullscreen = !it.isFullscreen) }
  }

  private fun startUptimeTicker() {
    uptimeJob?.cancel()
    uptimeJob =
      scope.launch {
        while (isActive) {
          delay(1000L)
          _uiState.update { state ->
            if (state.serverState is ServerState.Live || state.serverState is ServerState.Reconnecting) {
              state.copy(uptimeSeconds = state.uptimeSeconds + 1L)
            } else {
              state
            }
          }
        }
      }
  }

  private fun startForegroundHostService(filename: String) {
    val intent =
      Intent(appContext, MovieLinkForegroundService::class.java).apply {
        action = MovieLinkForegroundService.ACTION_START
        putExtra(MovieLinkForegroundService.EXTRA_TITLE, "Starting MovieLink Host…")
        putExtra(MovieLinkForegroundService.EXTRA_SUBTITLE, filename)
      }
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        appContext.startForegroundService(intent)
      } else {
        appContext.startService(intent)
      }
    }
  }

  private fun updateForegroundNotification(title: String, subtitle: String) {
    MovieLinkForegroundService.updateNotificationIfRunning(appContext, title, subtitle)
  }

  private fun stopForegroundHostService() {
    runCatching {
      appContext.stopService(Intent(appContext, MovieLinkForegroundService::class.java))
    }
  }

  companion object {
    @Volatile private var instance: StreamingRepository? = null

    fun getInstance(context: Context): StreamingRepository {
      return instance
        ?: synchronized(this) {
          instance ?: StreamingRepository(context.applicationContext).also { instance = it }
        }
    }
  }
}
