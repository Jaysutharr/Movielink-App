package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppScreen
import com.example.model.ServerState
import com.example.ui.components.RelayConfigDialog
import com.example.ui.screens.ActiveServerScreen
import com.example.ui.screens.BrowserStreamingPlayerScreen
import com.example.ui.screens.HomeHostScreen
import com.example.ui.screens.HostErrorScreen
import com.example.ui.screens.ServerStartingScreen
import com.example.ui.theme.MovieLinkTheme
import com.example.viewmodel.MovieLinkViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    com.example.embedded.EmbeddedServer.start(this)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )
    setContent { MovieLinkTheme { MovieLinkApp() } }
  }
}

@Composable
fun MovieLinkApp(viewModel: MovieLinkViewModel = viewModel()) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.refreshBatteryOptimizationStatus()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val safMoviePicker =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument(),
      onResult = { uri ->
        if (uri != null) {
          viewModel.onMovieSelected(uri)
        }
      },
    )

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
      onResult = {
        // Start server regardless of whether notification permission was granted;
        // ForegroundService operates cleanly with or without visible notification on API 33+.
        viewModel.startServer()
      },
    )

  val launchStartServer = {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      viewModel.startServer()
    }
  }

  AnimatedContent(
    targetState =
      when (uiState.currentScreen) {
        AppScreen.BROWSER_PLAYER -> "browser"
        AppScreen.HOST ->
          when (uiState.serverState) {
            is ServerState.Offline -> "host_offline"
            is ServerState.Starting -> "host_starting"
            is ServerState.Live -> "host_live"
            is ServerState.Reconnecting -> "host_reconnecting"
            is ServerState.Error -> "host_error"
          }
      },
    transitionSpec = {
      fadeIn(animationSpec = tween(durationMillis = 220)) togetherWith
        fadeOut(animationSpec = tween(durationMillis = 150))
    },
    label = "movielink_screen_transition",
  ) { targetKey ->
    when (targetKey) {
      "browser" ->
        BrowserStreamingPlayerScreen(
          uiState = uiState,
          onBackToHost = viewModel::closeBrowserPreview,
          onSelectBrowserState = viewModel::setBrowserState,
          onRetryConnection = viewModel::retryBrowserConnection,
          onTogglePlayPause = viewModel::togglePlayPause,
          onToggleMute = viewModel::toggleMute,
          onVolumeChange = viewModel::setVolume,
          onSeekFraction = viewModel::seekToFraction,
          onUpdatePlaybackPosition = viewModel::updatePlaybackPosition,
          onToggleFullscreen = viewModel::toggleFullscreen,
        )
      "host_starting" -> {
        val starting = uiState.serverState as? ServerState.Starting
        if (starting != null) {
          ServerStartingScreen(
            movie = uiState.selectedMovie,
            startingState = starting,
            onCancelClick = viewModel::cancelStarting,
          )
        }
      }
      "host_live" -> {
        val live = uiState.serverState as? ServerState.Live
        if (live != null) {
          ActiveServerScreen(
            uiState = uiState,
            session = live.session,
            onCopyLinkClick = { url ->
              val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              clipboard?.setPrimaryClip(ClipData.newPlainText("MovieLink URL", url))
              viewModel.onLinkCopied()
            },
            onShareLinkClick = { session ->
              viewModel.onLinkShared()
              val movieName = uiState.selectedMovie?.filename ?: "Movie"
              val sendIntent =
                Intent(Intent.ACTION_SEND).apply {
                  putExtra(
                    Intent.EXTRA_TEXT,
                    "Watch $movieName on MovieLink:\n${session.publicUrl}",
                  )
                  type = "text/plain"
                }
              context.startActivity(Intent.createChooser(sendIntent, "Share MovieLink"))
            },
            onOpenInBrowserClick = { url ->
              runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
              }
            },
            onPreviewPlayerClick = { viewModel.openBrowserPreview() },
            onStopServerClick = viewModel::stopServer,
          )
        }
      }
      "host_reconnecting" -> {
        val reconnecting = uiState.serverState as? ServerState.Reconnecting
        if (reconnecting != null) {
          ActiveServerScreen(
            uiState = uiState,
            session = reconnecting.session,
            reconnectingState = reconnecting,
            onCopyLinkClick = { url ->
              val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              clipboard?.setPrimaryClip(ClipData.newPlainText("MovieLink URL", url))
              viewModel.onLinkCopied()
            },
            onShareLinkClick = { session ->
              viewModel.onLinkShared()
              val sendIntent =
                Intent(Intent.ACTION_SEND).apply {
                  putExtra(Intent.EXTRA_TEXT, session.publicUrl)
                  type = "text/plain"
                }
              context.startActivity(Intent.createChooser(sendIntent, "Share MovieLink"))
            },
            onOpenInBrowserClick = { url ->
              runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
              }
            },
            onPreviewPlayerClick = { viewModel.openBrowserPreview() },
            onStopServerClick = viewModel::stopServer,
          )
        }
      }
      "host_error" -> {
        val error = uiState.serverState as? ServerState.Error
        if (error != null) {
          HostErrorScreen(
            errorState = error,
            onRetryClick = launchStartServer,
            onConfigureRelayClick = viewModel::openRelayConfigDialog,
            onBackHomeClick = viewModel::dismissErrorToOffline,
          )
        }
      }
      else ->
        HomeHostScreen(
          uiState = uiState,
          onSelectMovieClick = { safMoviePicker.launch(arrayOf("video/*")) },
          onRemoveMovieClick = viewModel::removeSelectedMovie,
          onConfigureRelayClick = viewModel::openRelayConfigDialog,
          onStartServerClick = launchStartServer,
          onOpenBatterySettingsClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
              runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
              }
            }
          },
        )
    }
  }

  if (uiState.showRelayConfigDialog) {
    RelayConfigDialog(
      currentConfig = uiState.relayConfig,
      onDismiss = viewModel::dismissRelayConfigDialog,
      onSave = viewModel::saveRelayConfig,
    )
  }
}
