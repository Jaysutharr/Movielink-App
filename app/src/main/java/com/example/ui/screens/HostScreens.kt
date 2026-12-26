package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.MovieInfo
import com.example.model.MovieLinkUiState
import com.example.model.ServerState
import com.example.model.StreamSession
import com.example.model.VideoCompatibility
import com.example.ui.components.DestructiveActionButton
import com.example.ui.components.MovieInfoStripCard
import com.example.ui.components.MovieLinkBackdrop
import com.example.ui.components.MovieLinkHeader
import com.example.ui.components.MovieThumbnailImage
import com.example.ui.components.PrimaryGradientButton
import com.example.ui.components.SecondaryGlassButton
import com.example.ui.components.StatusBadgePill
import com.example.ui.theme.MovieLinkTheme
import com.example.utils.Formatters

@Composable
fun HomeHostScreen(
  uiState: MovieLinkUiState,
  onSelectMovieClick: () -> Unit,
  onRemoveMovieClick: () -> Unit,
  onConfigureRelayClick: () -> Unit,
  onStartServerClick: () -> Unit,
  onOpenBatterySettingsClick: () -> Unit = {},
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val movie = uiState.selectedMovie

  MovieLinkBackdrop {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(top = 20.dp, bottom = 12.dp)
          .widthIn(max = 520.dp)
          .align(Alignment.Center),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      MovieLinkHeader(
        subtitle = stringResource(R.string.tagline_home),
        badge = {
          StatusBadgePill(
            label = stringResource(R.string.status_server_offline),
            dotColor = MaterialTheme.colorScheme.outline,
            containerColor = extended.surfaceContainerHigh.copy(alpha = 0.80f),
            borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
            textColor = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        },
      )

      Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Surface(
          modifier = Modifier.fillMaxWidth().shadow(16.dp, RoundedCornerShape(24.dp)),
          shape = RoundedCornerShape(24.dp),
          color = extended.surfaceContainer.copy(alpha = 0.78f),
          border =
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
                Icon(
                  imageVector = Icons.Outlined.Movie,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.selected_movie),
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }

              Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                if (movie != null) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
                    border =
                      BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                  ) {
                    Text(
                      text = movie.formatBadge,
                      style = mono.monoSmall,
                      color = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                  }
                  IconButton(
                    onClick = onRemoveMovieClick,
                    modifier = Modifier.size(32.dp).testTag("remove_movie_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.DeleteOutline,
                      contentDescription = "Remove selected movie",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
              }
            }

            if (movie != null) {
              Box(
                modifier =
                  Modifier.fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(extended.surfaceContainerLowest)
                    .border(
                      1.dp,
                      MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                      RoundedCornerShape(16.dp),
                    )
              ) {
                MovieThumbnailImage(movie = movie, modifier = Modifier.fillMaxSize())
                Box(
                  modifier =
                    Modifier.fillMaxSize()
                      .background(
                        Brush.verticalGradient(
                          colors =
                            listOf(
                              Color.Transparent,
                              extended.surfaceContainerLowest.copy(alpha = 0.90f),
                            )
                        )
                      )
                )
                Row(
                  modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  PreviewChip(
                    icon = Icons.Outlined.Schedule,
                    text = movie.durationFormatted,
                    textColor = MaterialTheme.colorScheme.onSurface,
                  )
                  PreviewChip(
                    icon = null,
                    text = movie.resolution,
                    textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                  text = movie.filename,
                  style =
                    MaterialTheme.typography.titleMedium.copy(
                      fontFamily = MaterialTheme.typography.titleLarge.fontFamily
                    ),
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  MetadataPillBox(
                    icon = Icons.Outlined.Storage,
                    text = movie.sizeFormatted,
                    modifier = Modifier.weight(1f),
                  )
                  MetadataPillBox(
                    icon = Icons.Outlined.VideoFile,
                    text = movie.codecLabel,
                    modifier = Modifier.weight(1f),
                  )
                }
              }

              movie.compatibilityNote?.let { note ->
                val isUnsupported = movie.compatibility == VideoCompatibility.LIMITED_OR_UNSUPPORTED
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color =
                    if (isUnsupported) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    else extended.surfaceContainerLowest.copy(alpha = 0.75f),
                  border =
                    BorderStroke(
                      1.dp,
                      if (isUnsupported) MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                      else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                    ),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.WarningAmber,
                      contentDescription = null,
                      tint =
                        if (isUnsupported) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.tertiary,
                      modifier = Modifier.size(16.dp),
                    )
                    Text(
                      text = note,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            } else {
              // Empty state before user selects a movie via SAF
              Box(
                modifier =
                  Modifier.fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(extended.surfaceContainerLowest.copy(alpha = 0.90f))
                    .border(
                      1.dp,
                      MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
                      RoundedCornerShape(16.dp),
                    ),
                contentAlignment = Alignment.Center,
              ) {
                Column(
                  modifier = Modifier.padding(20.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Box(
                    modifier =
                      Modifier.size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f))
                        .border(
                          1.dp,
                          MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                          CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.Movie,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(24.dp),
                    )
                  }
                  Text(
                    text = stringResource(R.string.no_movie_selected),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = stringResource(R.string.no_movie_selected_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                  )
                }
              }
            }

            if (uiState.isLoadingMovie) {
              LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = extended.surfaceContainerHighest,
              )
            }

            uiState.fileErrorMessage?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }

            SecondaryGlassButton(
              text =
                stringResource(
                  if (movie == null) R.string.select_movie else R.string.change_movie
                ),
              icon = Icons.Outlined.FolderOpen,
              onClick = onSelectMovieClick,
              modifier = Modifier.testTag("select_movie_button"),
            )
          }
        }

        // Relay Endpoint Status Strip (configurable public HTTPS relay)
        Surface(
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .clickable(onClick = onConfigureRelayClick)
              .testTag("relay_config_strip"),
          shape = RoundedCornerShape(16.dp),
          color = extended.surfaceContainer.copy(alpha = 0.60f),
          border =
            BorderStroke(
              1.dp,
              if (uiState.relayConfig.isConfigured) {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
              } else {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
              },
            ),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "Built-in Server",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text =
                  if (uiState.relayConfig.isConfigured) uiState.relayConfig.relayBaseUrl
                  else "Tap to set deployed HTTPS relay URL",
                style = mono.monoSmall,
                color =
                  if (uiState.relayConfig.isConfigured) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = "Configure relay server URL",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        if (!uiState.isBatteryOptimizationIgnored) {
          Surface(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenBatterySettingsClick)
                .testTag("battery_optimization_strip"),
            shape = RoundedCornerShape(16.dp),
            color = extended.surfaceContainer.copy(alpha = 0.60f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
              )
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "Battery Optimization Active",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Tap to allow Unrestricted battery use so streams stay live in background.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        PrimaryGradientButton(
          text = stringResource(R.string.start_server),
          icon = Icons.Outlined.Podcasts,
          enabled = movie != null,
          onClick = onStartServerClick,
          modifier = Modifier.testTag("start_server_button"),
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(vertical = 2.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Public,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = stringResource(R.string.home_footer_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
fun ServerStartingScreen(
  movie: MovieInfo?,
  startingState: ServerState.Starting,
  onCancelClick: () -> Unit,
) {
  BackHandler(onBack = onCancelClick)

  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val animatedProgress by
    animateFloatAsState(
      targetValue = startingState.progress,
      animationSpec = tween(durationMillis = 350),
      label = "startup_progress",
    )
  val infiniteTransition = rememberInfiniteTransition(label = "spinner_transition")
  val rotationAngle by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec =
        infiniteRepeatable(animation = tween(durationMillis = 1000, easing = LinearEasing)),
      label = "spinner_rotation",
    )

  MovieLinkBackdrop {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(top = 20.dp, bottom = 12.dp)
          .widthIn(max = 520.dp)
          .align(Alignment.Center),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      MovieLinkHeader(
        subtitle = stringResource(R.string.tagline_home),
        badge = {
          StatusBadgePill(
            label = stringResource(R.string.status_starting),
            dotColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            textColor = MaterialTheme.colorScheme.primary,
            pulsing = true,
          )
        },
      )

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
      ) {
        Surface(
          modifier = Modifier.fillMaxWidth().shadow(18.dp, RoundedCornerShape(24.dp)),
          shape = RoundedCornerShape(24.dp),
          color = extended.surfaceContainer.copy(alpha = 0.78f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
        ) {
          Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            Box(modifier = Modifier.size(80.dp), contentAlignment = Alignment.Center) {
              val ringTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
              val ringActiveColor = MaterialTheme.colorScheme.primary
              Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(color = ringTrackColor, style = Stroke(width = 2.5.dp.toPx()))
                rotate(degrees = rotationAngle) {
                  drawArc(
                    color = ringActiveColor,
                    startAngle = -90f,
                    sweepAngle = 115f,
                    useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                  )
                }
              }
              Box(
                modifier =
                  Modifier.size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
                    .border(
                      1.dp,
                      MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                      CircleShape,
                    ),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Outlined.Podcasts,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(26.dp),
                )
              }
            }

            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = stringResource(R.string.starting_server_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
              )
              Text(
                text = stringResource(R.string.starting_server_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
            }

            Column(
              modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    Modifier.fillMaxWidth(animatedProgress)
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
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = startingState.stepLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = stringResource(R.string.tls_version),
                  style = mono.monoSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }

        if (movie != null) {
          MovieInfoStripCard(movie = movie)
        }
      }

      SecondaryGlassButton(
        text = stringResource(R.string.cancel),
        icon = Icons.Outlined.Close,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = onCancelClick,
        modifier = Modifier.padding(top = 12.dp).testTag("cancel_starting_button"),
      )
    }
  }
}

@Composable
fun ActiveServerScreen(
  uiState: MovieLinkUiState,
  session: StreamSession,
  reconnectingState: ServerState.Reconnecting? = null,
  onCopyLinkClick: (String) -> Unit,
  onShareLinkClick: (StreamSession) -> Unit,
  onOpenInBrowserClick: (String) -> Unit,
  onPreviewPlayerClick: () -> Unit,
  onStopServerClick: () -> Unit,
) {
  BackHandler(onBack = onStopServerClick)

  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val isReconnecting = reconnectingState != null

  MovieLinkBackdrop {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(top = 20.dp, bottom = 12.dp)
          .widthIn(max = 520.dp)
          .align(Alignment.Center),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      MovieLinkHeader(
        subtitle = stringResource(R.string.tagline_live),
        badge = {
          if (isReconnecting) {
            StatusBadgePill(
              label = stringResource(R.string.status_reconnecting),
              dotColor = MaterialTheme.colorScheme.tertiary,
              containerColor = extended.surfaceContainerHigh.copy(alpha = 0.90f),
              borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
              textColor = MaterialTheme.colorScheme.tertiary,
              pulsing = true,
            )
          } else {
            StatusBadgePill(
              label = stringResource(R.string.status_server_live),
              dotColor = extended.success,
              containerColor = extended.successContainer.copy(alpha = 0.55f),
              borderColor = extended.success.copy(alpha = 0.35f),
              textColor = extended.onSuccessContainer,
              pulsing = true,
            )
          }
        },
      )

      Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        if (reconnectingState != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = extended.surfaceContainerHigh.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Outlined.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
              )
              Column {
                Text(
                  text =
                    "Connection Lost (Attempt ${reconnectingState.attempt}/${reconnectingState.maxAttempts})",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = reconnectingState.reason,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          StatusMetricCard(
            icon = Icons.Outlined.Schedule,
            label = stringResource(R.string.uptime_label),
            value = Formatters.formatDuration(uiState.uptimeSeconds),
            valueColor = MaterialTheme.colorScheme.onSurface,
            iconColor = extended.success,
            modifier = Modifier.weight(1f),
          )
          StatusMetricCard(
            icon = Icons.Outlined.VerifiedUser,
            label = stringResource(R.string.connection_label),
            value =
              if (isReconnecting) "Reconnecting"
              else if (session.publicUrl.startsWith("https://")) "Secure Link"
              else "WS Relay Active",
            valueColor =
              if (isReconnecting) MaterialTheme.colorScheme.tertiary else extended.onSuccessContainer,
            iconColor = if (isReconnecting) MaterialTheme.colorScheme.tertiary else extended.success,
            modifier = Modifier.weight(1f),
          )
        }

        Surface(
          modifier = Modifier.fillMaxWidth().shadow(20.dp, RoundedCornerShape(24.dp)),
          shape = RoundedCornerShape(24.dp),
          color = extended.surfaceContainer.copy(alpha = 0.85f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
                Icon(
                  imageVector = Icons.Outlined.Link,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text = stringResource(R.string.public_streaming_url),
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }

              Surface(
                shape = CircleShape,
                color = extended.successContainer.copy(alpha = 0.40f),
                border = BorderStroke(1.dp, extended.success.copy(alpha = 0.30f)),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = extended.success,
                    modifier = Modifier.size(12.dp),
                  )
                  Text(
                    text = stringResource(R.string.https_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = extended.onSuccessContainer,
                  )
                }
              }
            }

            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .clip(RoundedCornerShape(20.dp))
                  .background(extended.surfaceContainerLowest)
                  .border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                    RoundedCornerShape(20.dp),
                  )
                  .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(),
                    onClick = { onOpenInBrowserClick(session.publicUrl) },
                  )
                  .padding(horizontal = 16.dp, vertical = 20.dp)
                  .testTag("public_url_box"),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = session.publicUrl,
                style = mono.monoMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              SecondaryGlassButton(
                text =
                  stringResource(
                    if (uiState.copiedFeedback) R.string.copied else R.string.copy_link
                  ),
                icon =
                  if (uiState.copiedFeedback) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                onClick = { onCopyLinkClick(session.publicUrl) },
                modifier = Modifier.weight(1f).testTag("copy_link_button"),
              )
              PrimaryGradientButton(
                text =
                  stringResource(
                    if (uiState.shareFeedback) R.string.ready_to_share else R.string.share_link
                  ),
                icon = Icons.Outlined.Share,
                onClick = { onShareLinkClick(session) },
                cornerRadius = 16.dp,
                verticalPadding = 15.dp,
                modifier = Modifier.weight(1f).testTag("share_link_button"),
              )
            }
          }
        }

        uiState.selectedMovie?.let { movie ->
          MovieInfoStripCard(movie = movie)
        }

        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text =
              if (uiState.bytesStreamedTotal > 0L) {
                "Streamed ${Formatters.formatBytes(uiState.bytesStreamedTotal)} via relay • ${uiState.activeTransfersCount} active request(s)"
              } else {
                stringResource(R.string.active_server_helper)
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
          )
          TextButton(
            onClick = onPreviewPlayerClick,
            modifier = Modifier.testTag("open_browser_preview_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.OpenInBrowser,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = stringResource(R.string.preview_browser_player),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }

      DestructiveActionButton(
        text = stringResource(R.string.stop_server),
        icon = Icons.Outlined.StopCircle,
        onClick = onStopServerClick,
        modifier = Modifier.padding(top = 12.dp).testTag("stop_server_button"),
      )
    }
  }
}

@Composable
fun HostErrorScreen(
  errorState: ServerState.Error,
  onRetryClick: () -> Unit,
  onConfigureRelayClick: () -> Unit,
  onBackHomeClick: () -> Unit,
) {
  BackHandler(onBack = onBackHomeClick)
  val extended = MovieLinkTheme.extendedColors

  MovieLinkBackdrop {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(top = 20.dp, bottom = 12.dp)
          .widthIn(max = 520.dp)
          .align(Alignment.Center),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      MovieLinkHeader(
        subtitle = stringResource(R.string.tagline_home),
        badge = {
          StatusBadgePill(
            label =
              stringResource(
                if (errorState.isExpired) R.string.status_expired else R.string.status_server_offline
              ),
            dotColor =
              if (errorState.isExpired) MaterialTheme.colorScheme.error
              else MaterialTheme.colorScheme.outline,
            containerColor =
              if (errorState.isExpired) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.40f)
              else extended.surfaceContainerHigh.copy(alpha = 0.80f),
            borderColor =
              if (errorState.isExpired) MaterialTheme.colorScheme.error.copy(alpha = 0.30f)
              else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
            textColor =
              if (errorState.isExpired) MaterialTheme.colorScheme.error
              else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        },
      )

      Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
        Surface(
          modifier = Modifier.fillMaxWidth().shadow(18.dp, RoundedCornerShape(24.dp)),
          shape = RoundedCornerShape(24.dp),
          color = extended.surfaceContainer.copy(alpha = 0.78f),
          border =
            BorderStroke(
              1.dp,
              if (errorState.isExpired) MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
              else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
            ),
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
                  .background(
                    if (errorState.isExpired) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
                    else extended.surfaceContainerHigh.copy(alpha = 0.90f)
                  )
                  .border(
                    1.dp,
                    if (errorState.isExpired) MaterialTheme.colorScheme.error.copy(alpha = 0.30f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    CircleShape,
                  ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector =
                  if (errorState.isExpired) Icons.Outlined.LinkOff else Icons.Outlined.CloudOff,
                contentDescription = null,
                tint =
                  if (errorState.isExpired) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(28.dp),
              )
            }

            Text(
              text = errorState.title,
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
            )
            Text(
              text = errorState.message,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )

            if (errorState.isExpired) {
              Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = extended.surfaceContainerLowest.copy(alpha = 0.80f),
                border =
                  BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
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
                    text = "Tap Start Server again to create a fresh streaming link.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            PrimaryGradientButton(
              text = stringResource(R.string.retry_connection),
              icon = Icons.Outlined.Refresh,
              onClick = onRetryClick,
              modifier = Modifier.testTag("host_retry_button"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              SecondaryGlassButton(
                text = "Relay URL",
                icon = Icons.Outlined.Settings,
                onClick = onConfigureRelayClick,
                modifier = Modifier.weight(1f),
              )
              SecondaryGlassButton(
                text = "Home",
                icon = Icons.Outlined.Close,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onBackHomeClick,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))
    }
  }
}

@Composable
private fun PreviewChip(
  icon: ImageVector?,
  text: String,
  textColor: Color,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  Surface(
    shape = RoundedCornerShape(8.dp),
    color = extended.surfaceContainerLowest.copy(alpha = 0.85f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(14.dp),
        )
      }
      Text(
        text = text,
        style = mono.monoSmall,
        color = textColor,
      )
    }
  }
}

@Composable
private fun MetadataPillBox(
  icon: ImageVector,
  text: String,
  modifier: Modifier = Modifier,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = extended.surfaceContainerLowest.copy(alpha = 0.75f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = text,
        style = mono.monoSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun StatusMetricCard(
  icon: ImageVector,
  label: String,
  value: String,
  valueColor: Color,
  iconColor: Color,
  modifier: Modifier = Modifier,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = extended.surfaceContainer.copy(alpha = 0.70f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = iconColor,
        modifier = Modifier.size(18.dp),
      )
      Column {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = value,
          style = mono.monoSmall,
          color = valueColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
