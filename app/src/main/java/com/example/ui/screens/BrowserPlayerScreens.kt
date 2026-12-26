package com.example.ui.screens

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.model.BrowserStreamState
import com.example.model.MovieLinkUiState
import com.example.ui.components.MovieLinkBackdrop
import com.example.ui.components.MovieLinkLogoMark
import com.example.ui.components.MovieThumbnailImage
import com.example.ui.components.PrimaryGradientButton
import com.example.ui.components.StatusBadgePill
import com.example.ui.theme.MovieLinkTheme
import com.example.utils.Formatters
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun BrowserStreamingPlayerScreen(
  uiState: MovieLinkUiState,
  onBackToHost: () -> Unit,
  onSelectBrowserState: (BrowserStreamState) -> Unit,
  onRetryConnection: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onSeekFraction: (Float) -> Unit,
  onUpdatePlaybackPosition: (Long) -> Unit,
  onToggleFullscreen: () -> Unit,
) {
  BackHandler {
    if (uiState.isFullscreen) {
      onToggleFullscreen()
    } else {
      onBackToHost()
    }
  }

  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  var showStateMenu by remember { mutableStateOf(false) }

  if (uiState.isFullscreen && uiState.browserState == BrowserStreamState.LIVE_STREAM) {
    MovieLinkBackdrop {
      Box(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
        contentAlignment = Alignment.Center,
      ) {
        VideoPlayerStage(
          uiState = uiState,
          onTogglePlayPause = onTogglePlayPause,
          onToggleMute = onToggleMute,
          onVolumeChange = onVolumeChange,
          onSeekFraction = onSeekFraction,
          onUpdatePlaybackPosition = onUpdatePlaybackPosition,
          onToggleFullscreen = onToggleFullscreen,
          modifier = Modifier.fillMaxWidth().widthIn(max = 960.dp),
        )
      }
    }
    return
  }

  MovieLinkBackdrop {
    Column(
      modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        color = extended.surfaceContainerLowest.copy(alpha = 0.95f),
      ) {
        Column {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .widthIn(max = 960.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(
              onClick = onBackToHost,
              modifier = Modifier.size(48.dp).testTag("browser_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.cd_back_to_host),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            Surface(
              modifier = Modifier.weight(1f),
              shape = CircleShape,
              color = extended.surfaceContainer.copy(alpha = 0.80f),
              border =
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                val lockTint =
                  when (uiState.browserState) {
                    BrowserStreamState.LIVE_STREAM -> extended.success
                    BrowserStreamState.CONNECTION_LOST -> MaterialTheme.colorScheme.tertiary
                    BrowserStreamState.SERVER_OFFLINE,
                    BrowserStreamState.LINK_EXPIRED -> MaterialTheme.colorScheme.outline
                  }
                Icon(
                  imageVector = Icons.Outlined.Lock,
                  contentDescription = null,
                  tint = lockTint,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = uiState.lastSessionDisplayPath ?: "relay.movielink/s/preview",
                  style = mono.monoSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            Box {
              IconButton(
                onClick = { showStateMenu = true },
                modifier = Modifier.size(48.dp).testTag("browser_menu_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.MoreVert,
                  contentDescription = stringResource(R.string.cd_browser_menu),
                  tint = MaterialTheme.colorScheme.outline,
                )
              }
              DropdownMenu(
                expanded = showStateMenu,
                onDismissRequest = { showStateMenu = false },
                containerColor = extended.surfaceContainerHigh,
              ) {
                DropdownMenuItem(
                  text = { Text("Live Stream") },
                  onClick = {
                    showStateMenu = false
                    onSelectBrowserState(BrowserStreamState.LIVE_STREAM)
                  },
                )
                DropdownMenuItem(
                  text = { Text("Connection Lost") },
                  onClick = {
                    showStateMenu = false
                    onSelectBrowserState(BrowserStreamState.CONNECTION_LOST)
                  },
                )
                DropdownMenuItem(
                  text = { Text("Server Offline") },
                  onClick = {
                    showStateMenu = false
                    onSelectBrowserState(BrowserStreamState.SERVER_OFFLINE)
                  },
                )
                DropdownMenuItem(
                  text = { Text("Link Expired") },
                  onClick = {
                    showStateMenu = false
                    onSelectBrowserState(BrowserStreamState.LINK_EXPIRED)
                  },
                )
                DropdownMenuItem(
                  text = { Text("Back to Host") },
                  onClick = {
                    showStateMenu = false
                    onBackToHost()
                  },
                )
              }
            }
          }
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
          )
        }
      }

      Column(
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .widthIn(max = 960.dp)
            .align(Alignment.CenterHorizontally)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MovieLinkLogoMark(size = 36.dp, cornerRadius = 14.dp)
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }

          when (uiState.browserState) {
            BrowserStreamState.LIVE_STREAM ->
              StatusBadgePill(
                label = stringResource(R.string.status_live_stream),
                dotColor = extended.success,
                containerColor = extended.successContainer.copy(alpha = 0.45f),
                borderColor = extended.success.copy(alpha = 0.30f),
                textColor = extended.onSuccessContainer,
                pulsing = true,
              )
            BrowserStreamState.CONNECTION_LOST ->
              StatusBadgePill(
                label = stringResource(R.string.status_reconnecting),
                dotColor = MaterialTheme.colorScheme.tertiary,
                containerColor = extended.surfaceContainerHigh.copy(alpha = 0.90f),
                borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                textColor = MaterialTheme.colorScheme.tertiary,
                pulsing = true,
              )
            BrowserStreamState.SERVER_OFFLINE ->
              StatusBadgePill(
                label = stringResource(R.string.status_server_offline),
                dotColor = MaterialTheme.colorScheme.outline,
                containerColor = extended.surfaceContainerHigh.copy(alpha = 0.80f),
                borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            BrowserStreamState.LINK_EXPIRED ->
              StatusBadgePill(
                label = stringResource(R.string.status_expired),
                dotColor = MaterialTheme.colorScheme.error,
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.40f),
                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.30f),
                textColor = MaterialTheme.colorScheme.error,
              )
          }
        }

        Box(
          modifier = Modifier.weight(1f, fill = false).padding(vertical = 24.dp),
          contentAlignment = Alignment.Center,
        ) {
          when (uiState.browserState) {
            BrowserStreamState.LIVE_STREAM ->
              LiveBrowserStreamContent(
                uiState = uiState,
                onTogglePlayPause = onTogglePlayPause,
                onToggleMute = onToggleMute,
                onVolumeChange = onVolumeChange,
                onSeekFraction = onSeekFraction,
                onUpdatePlaybackPosition = onUpdatePlaybackPosition,
                onToggleFullscreen = onToggleFullscreen,
              )
            BrowserStreamState.CONNECTION_LOST ->
              ConnectionLostContent(
                uiState = uiState,
                onRetryClick = onRetryConnection,
              )
            BrowserStreamState.SERVER_OFFLINE ->
              ServerOfflineContent(onRetryClick = onRetryConnection)
            BrowserStreamState.LINK_EXPIRED -> LinkExpiredContent()
          }
        }

        Box(
          modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.powered_by_movielink),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
          )
        }
      }
    }
  }
}

@Composable
private fun LiveBrowserStreamContent(
  uiState: MovieLinkUiState,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onSeekFraction: (Float) -> Unit,
  onUpdatePlaybackPosition: (Long) -> Unit,
  onToggleFullscreen: () -> Unit,
) {
  val extended = MovieLinkTheme.extendedColors
  val movie = uiState.selectedMovie

  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    VideoPlayerStage(
      uiState = uiState,
      onTogglePlayPause = onTogglePlayPause,
      onToggleMute = onToggleMute,
      onVolumeChange = onVolumeChange,
      onSeekFraction = onSeekFraction,
      onUpdatePlaybackPosition = onUpdatePlaybackPosition,
      onToggleFullscreen = onToggleFullscreen,
    )

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(24.dp),
      color = extended.surfaceContainer.copy(alpha = 0.75f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = movie?.filename ?: "MovieLink Stream",
          style =
            MaterialTheme.typography.titleMedium.copy(
              fontFamily = MaterialTheme.typography.titleLarge.fontFamily
            ),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = stringResource(R.string.direct_browser_stream),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "•",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
          )
          Text(
            text = "${movie?.resolution ?: "HD"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Surface(
          shape = CircleShape,
          color = extended.surfaceContainerLowest.copy(alpha = 0.80f),
          border =
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.Lock,
              contentDescription = null,
              tint = extended.success,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = stringResource(R.string.encrypted_https),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun VideoPlayerStage(
  uiState: MovieLinkUiState,
  onTogglePlayPause: () -> Unit,
  onToggleMute: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  onSeekFraction: (Float) -> Unit,
  onUpdatePlaybackPosition: (Long) -> Unit,
  onToggleFullscreen: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val movie = uiState.selectedMovie
  val duration = movie?.durationSeconds?.coerceAtLeast(1L) ?: 1L
  val progress = (uiState.playbackPositionSeconds.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

  Surface(
    modifier = modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(24.dp)),
    shape = RoundedCornerShape(24.dp),
    color = extended.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
  ) {
    Column {
      Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        contentAlignment = Alignment.Center,
      ) {
        var previewError by remember(movie?.contentUri) { mutableStateOf<String?>(null) }
        if (movie != null && previewError == null) {
          RealVideoView(
            uri = movie.contentUri,
            isPlaying = uiState.isPlaying,
            isMuted = uiState.isMuted,
            volumeLevel = uiState.volumeLevel,
            seekRequestSeconds = uiState.playbackPositionSeconds,
            onPositionTick = onUpdatePlaybackPosition,
            onPreviewError = { message -> previewError = message },
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          MovieThumbnailImage(movie = movie, modifier = Modifier.fillMaxSize())
          previewError?.let { errText ->
            Box(
              modifier =
                Modifier.align(Alignment.TopCenter)
                  .padding(12.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(extended.surfaceContainerHigh.copy(alpha = 0.90f))
                  .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
              Text(
                text = errText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(
                Brush.verticalGradient(
                  colors =
                    listOf(
                      extended.surfaceContainerLowest.copy(alpha = 0.20f),
                      Color.Transparent,
                      extended.surfaceContainerLowest.copy(alpha = 0.90f),
                    )
                )
              )
        )

        Box(
          modifier =
            Modifier.size(64.dp)
              .clip(CircleShape)
              .background(extended.surfaceContainer.copy(alpha = 0.78f))
              .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f), CircleShape)
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(),
                onClick = onTogglePlayPause,
              )
              .testTag("center_play_pause_button"),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(R.string.cd_play_pause),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
          )
        }
      }

      Column(
        modifier =
          Modifier.fillMaxWidth()
            .background(extended.surfaceContainer.copy(alpha = 0.92f))
            .border(
              width = 0.5.dp,
              color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        SeekTrackBar(
          progress = progress,
          onSeekFraction = onSeekFraction,
          modifier = Modifier.fillMaxWidth().testTag("player_seek_bar"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = Formatters.formatDuration(uiState.playbackPositionSeconds),
            style = mono.monoSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = movie?.durationFormatted ?: "00:00:00",
            style = mono.monoSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .size(44.dp)
                  .clip(CircleShape)
                  .background(
                    Brush.verticalGradient(
                      colors =
                        listOf(
                          MaterialTheme.colorScheme.primaryContainer,
                          MaterialTheme.colorScheme.secondaryContainer,
                        )
                    )
                  )
                  .border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    CircleShape,
                  )
                  .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onTogglePlayPause,
                  )
                  .testTag("bar_play_pause_button"),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.cd_play_pause),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(22.dp),
              )
            }

            Text(
              text = stringResource(R.string.streaming_at_prefix, movie?.resolution ?: "HD"),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .size(44.dp)
                  .clip(CircleShape)
                  .background(extended.surfaceContainerHigh.copy(alpha = 0.85f))
                  .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                    CircleShape,
                  )
                  .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onToggleMute,
                  )
                  .testTag("volume_mute_button"),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector =
                  if (uiState.isMuted) Icons.AutoMirrored.Outlined.VolumeOff
                  else Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = stringResource(R.string.cd_toggle_mute),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
            }

            VolumeMiniTrack(
              level = if (uiState.isMuted) 0f else uiState.volumeLevel,
              onVolumeChange = onVolumeChange,
            )

            Box(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .size(44.dp)
                  .clip(CircleShape)
                  .background(extended.surfaceContainerHigh.copy(alpha = 0.85f))
                  .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                    CircleShape,
                  )
                  .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = onToggleFullscreen,
                  )
                  .testTag("fullscreen_button"),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector =
                  if (uiState.isFullscreen) Icons.Outlined.FullscreenExit
                  else Icons.Outlined.Fullscreen,
                contentDescription = stringResource(R.string.cd_toggle_fullscreen),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RealVideoView(
  uri: Uri,
  isPlaying: Boolean,
  isMuted: Boolean,
  volumeLevel: Float,
  seekRequestSeconds: Long,
  onPositionTick: (Long) -> Unit,
  onPreviewError: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var mediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
  var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
  var lastTickReportedSec by remember(uri) { mutableStateOf(-1L) }

  LaunchedEffect(isPlaying) {
    val vv = videoViewRef ?: return@LaunchedEffect
    if (isPlaying && !vv.isPlaying) {
      vv.start()
    } else if (!isPlaying && vv.isPlaying) {
      vv.pause()
    }
  }

  LaunchedEffect(isMuted, volumeLevel) {
    val vol = if (isMuted) 0f else volumeLevel
    mediaPlayerRef?.setVolume(vol, vol)
  }

  LaunchedEffect(seekRequestSeconds) {
    val vv = videoViewRef ?: return@LaunchedEffect
    // Avoid feedback loop with 1s playback ticks while honoring intentional 1s+ seeks
    if (seekRequestSeconds != lastTickReportedSec) {
      val targetMs = (seekRequestSeconds * 1000L).toInt().coerceAtLeast(0)
      if (kotlin.math.abs(vv.currentPosition - targetMs) >= 900) {
        vv.seekTo(targetMs)
      }
    }
  }

  LaunchedEffect(isPlaying, videoViewRef) {
    while (isPlaying && videoViewRef != null) {
      delay(1000L)
      videoViewRef?.let { vv ->
        if (vv.isPlaying) {
          val sec = vv.currentPosition / 1000L
          lastTickReportedSec = sec
          onPositionTick(sec)
        }
      }
    }
  }

  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      VideoView(ctx).apply {
        setVideoURI(uri)
        setOnPreparedListener { mp ->
          mediaPlayerRef = mp
          val vol = if (isMuted) 0f else volumeLevel
          mp.setVolume(vol, vol)
          mp.isLooping = true
          if (isPlaying) start()
        }
        setOnErrorListener { _, _, _ ->
          onPreviewError("Local device preview unavailable for this codec; remote streaming still works.")
          true
        }
        videoViewRef = this
      }
    },
    update = { view -> videoViewRef = view },
  )
}

@Composable
private fun SeekTrackBar(
  progress: Float,
  onSeekFraction: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val extended = MovieLinkTheme.extendedColors
  val density = LocalDensity.current
  val thumbSizeDp = 16.dp
  val thumbRadiusPx = with(density) { (thumbSizeDp / 2).toPx() }

  BoxWithConstraints(
    modifier =
      modifier
        .height(28.dp)
        .pointerInput(Unit) {
          detectTapGestures { offset ->
            val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
            onSeekFraction(fraction)
          }
        }
        .pointerInput(Unit) {
          detectHorizontalDragGestures { change, _ ->
            change.consume()
            val fraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
            onSeekFraction(fraction)
          }
        },
    contentAlignment = Alignment.CenterStart,
  ) {
    val widthPx = with(density) { maxWidth.toPx() }
    val clampedProgress = progress.coerceIn(0f, 1f)
    val thumbOffsetPx = (widthPx * clampedProgress - thumbRadiusPx).roundToInt().coerceAtLeast(0)

    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(8.dp)
          .clip(CircleShape)
          .background(extended.surfaceContainerHighest)
    ) {
      Box(
        modifier =
          Modifier.fillMaxWidth(clampedProgress)
            .fillMaxHeight()
            .clip(CircleShape)
            .background(
              Brush.horizontalGradient(
                colors =
                  listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.primary,
                  )
              )
            )
      )
    }

    Box(
      modifier =
        Modifier.offset { IntOffset(x = thumbOffsetPx, y = 0) }
          .size(thumbSizeDp)
          .shadow(4.dp, CircleShape)
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.onSurface)
          .border(2.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape)
    )
  }
}

@Composable
private fun VolumeMiniTrack(
  level: Float,
  onVolumeChange: (Float) -> Unit,
) {
  val extended = MovieLinkTheme.extendedColors
  Box(
    modifier =
      Modifier.width(56.dp)
        .height(24.dp)
        .pointerInput(Unit) {
          detectTapGestures { offset ->
            onVolumeChange((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
          }
        },
    contentAlignment = Alignment.CenterStart,
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(6.dp)
          .clip(CircleShape)
          .background(extended.surfaceContainerHighest)
    ) {
      Box(
        modifier =
          Modifier.fillMaxWidth(level.coerceIn(0f, 1f))
            .fillMaxHeight()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
      )
    }
  }
}

@Composable
private fun ConnectionLostContent(
  uiState: MovieLinkUiState,
  onRetryClick: () -> Unit,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val movie = uiState.selectedMovie

  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Surface(
      modifier = Modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(24.dp)),
      shape = RoundedCornerShape(24.dp),
      color = extended.surfaceContainerLowest,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
    ) {
      Column {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 228.dp)
              .aspectRatio(16f / 9f, matchHeightConstraintsFirst = false),
          contentAlignment = Alignment.Center,
        ) {
          MovieThumbnailImage(
            movie = movie,
            alpha = 0.25f,
            modifier = Modifier.matchParentSize(),
          )
          Box(
            modifier =
              Modifier.matchParentSize().background(extended.surfaceContainerLowest.copy(alpha = 0.78f))
          )
          Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(
              modifier =
                Modifier.size(44.dp)
                  .clip(CircleShape)
                  .background(extended.surfaceContainerHigh.copy(alpha = 0.90f))
                  .border(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f), CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Outlined.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(22.dp),
              )
            }
            Text(
              text = stringResource(R.string.connection_lost_title),
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.connection_lost_body),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            Box(modifier = Modifier.widthIn(max = 172.dp)) {
              PrimaryGradientButton(
                text = stringResource(R.string.retry_now),
                icon = Icons.Outlined.Refresh,
                onClick = onRetryClick,
                cornerRadius = 14.dp,
                verticalPadding = 10.dp,
                modifier = Modifier.testTag("retry_now_button"),
              )
            }
          }
        }

        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(extended.surfaceContainer.copy(alpha = 0.90f))
              .padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              "${Formatters.formatDuration(uiState.playbackPositionSeconds)} / ${movie?.durationFormatted ?: "00:00:00"}",
            style = mono.monoSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = stringResource(R.string.stream_paused),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
    }

    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(24.dp),
      color = extended.surfaceContainer.copy(alpha = 0.75f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = movie?.filename ?: "MovieLink Stream",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "${stringResource(R.string.direct_browser_stream)} • ${movie?.resolution ?: "HD"}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun ServerOfflineContent(onRetryClick: () -> Unit) {
  val extended = MovieLinkTheme.extendedColors

  Surface(
    modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).shadow(18.dp, RoundedCornerShape(24.dp)),
    shape = RoundedCornerShape(24.dp),
    color = extended.surfaceContainer.copy(alpha = 0.75f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
  ) {
    Column(
      modifier = Modifier.padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Box(
        modifier =
          Modifier.size(64.dp)
            .clip(CircleShape)
            .background(extended.surfaceContainerHigh.copy(alpha = 0.90f))
            .border(
              1.dp,
              MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
              CircleShape,
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.CloudOff,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.outline,
          modifier = Modifier.size(28.dp),
        )
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = stringResource(R.string.server_offline_title),
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = stringResource(R.string.server_offline_body),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
      }

      PrimaryGradientButton(
        text = stringResource(R.string.retry_connection),
        icon = Icons.Outlined.Refresh,
        onClick = onRetryClick,
        modifier = Modifier.testTag("retry_connection_button"),
      )
    }
  }
}

@Composable
private fun LinkExpiredContent() {
  val extended = MovieLinkTheme.extendedColors

  Surface(
    modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).shadow(18.dp, RoundedCornerShape(24.dp)),
    shape = RoundedCornerShape(24.dp),
    color = extended.surfaceContainer.copy(alpha = 0.75f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
  ) {
    Column(
      modifier = Modifier.padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Box(
        modifier =
          Modifier.size(64.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f))
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.30f), CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.LinkOff,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(28.dp),
        )
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = stringResource(R.string.link_expired_title),
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = stringResource(R.string.link_expired_body),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
      }

      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extended.surfaceContainerLowest.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = stringResource(R.string.link_expired_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
