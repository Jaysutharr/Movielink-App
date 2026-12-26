package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.MovieInfo
import com.example.model.RelayConfig
import com.example.ui.theme.MovieLinkTheme

@Composable
fun MovieLinkBackdrop(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val extended = MovieLinkTheme.extendedColors
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(
          brush =
            Brush.verticalGradient(
              colors =
                listOf(
                  MaterialTheme.colorScheme.surface,
                  MaterialTheme.colorScheme.background,
                  extended.surfaceContainerLowest,
                )
            )
        ),
    content = content,
  )
}

@Composable
fun MovieLinkLogoMark(
  modifier: Modifier = Modifier,
  size: Dp = 40.dp,
  cornerRadius: Dp = 16.dp,
) {
  val iconColor = MaterialTheme.colorScheme.onPrimaryContainer
  val shape = RoundedCornerShape(cornerRadius)
  Box(
    modifier =
      modifier
        .size(size)
        .shadow(elevation = 8.dp, shape = shape)
        .clip(shape)
        .background(
          brush =
            Brush.linearGradient(
              colors =
                listOf(
                  MaterialTheme.colorScheme.primaryContainer,
                  MaterialTheme.colorScheme.secondaryContainer,
                )
            )
        )
        .border(
          width = 1.dp,
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
          shape = shape,
        ),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(size * 0.55f)) {
      val pad = this.size.width * 0.12f
      val frameW = this.size.width - pad * 2f
      drawRoundRect(
        color = iconColor,
        topLeft = Offset(pad, pad * 0.8f),
        size = Size(frameW, this.size.height - pad * 1.6f),
        cornerRadius = CornerRadius(this.size.width * 0.1f, this.size.width * 0.1f),
        style = Stroke(width = this.size.width * 0.08f),
      )
      val playPath =
        Path().apply {
          val left = this@Canvas.size.width * 0.42f
          val right = this@Canvas.size.width * 0.68f
          val top = this@Canvas.size.height * 0.36f
          val bottom = this@Canvas.size.height * 0.64f
          val midY = this@Canvas.size.height * 0.5f
          moveTo(left, top)
          lineTo(right, midY)
          lineTo(left, bottom)
          close()
        }
      drawPath(path = playPath, color = iconColor)
    }
  }
}

@Composable
fun MovieLinkHeader(
  subtitle: String,
  badge: @Composable () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(bottom = 16.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.weight(1f),
    ) {
      MovieLinkLogoMark(size = 40.dp, cornerRadius = 16.dp)
      Column {
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    badge()
  }
}

@Composable
fun StatusBadgePill(
  label: String,
  dotColor: Color,
  containerColor: Color,
  borderColor: Color,
  textColor: Color,
  pulsing: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val dotAlpha =
    if (pulsing) {
      val transition = rememberInfiniteTransition(label = "status_pulse")
      val animated by
        transition.animateFloat(
          initialValue = 1f,
          targetValue = 0.3f,
          animationSpec =
            infiniteRepeatable(
              animation = tween(durationMillis = 900, easing = LinearEasing),
              repeatMode = RepeatMode.Reverse,
            ),
          label = "dot_alpha",
        )
      animated
    } else {
      1f
    }

  Surface(
    modifier = modifier,
    shape = CircleShape,
    color = containerColor,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.size(8.dp).alpha(dotAlpha).clip(CircleShape).background(dotColor)
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = textColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun MovieThumbnailImage(
  movie: MovieInfo?,
  modifier: Modifier = Modifier,
  alpha: Float = 1f,
) {
  val fallbackPainter = painterResource(id = R.drawable.img_movie_still_1796751212579)
  val desc = stringResource(R.string.cd_movie_preview)

  if (movie?.thumbnailBitmap != null) {
    Image(
      bitmap = movie.thumbnailBitmap.asImageBitmap(),
      contentDescription = desc,
      contentScale = ContentScale.Crop,
      alpha = alpha,
      modifier = modifier,
    )
  } else {
    Image(
      painter = fallbackPainter,
      contentDescription = desc,
      contentScale = ContentScale.Crop,
      alpha = alpha,
      modifier = modifier,
    )
  }
}

@Composable
fun MovieInfoStripCard(
  movie: MovieInfo,
  modifier: Modifier = Modifier,
) {
  val extended = MovieLinkTheme.extendedColors
  val mono = MovieLinkTheme.monoTypography
  val shape = RoundedCornerShape(24.dp)

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = shape,
    color = extended.surfaceContainer.copy(alpha = 0.75f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
  ) {
    Row(
      modifier = Modifier.padding(16.dp),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.width(80.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(8.dp))
            .background(extended.surfaceContainerLowest)
            .border(
              1.dp,
              MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
              RoundedCornerShape(8.dp),
            )
      ) {
        MovieThumbnailImage(movie = movie, modifier = Modifier.fillMaxSize())
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = movie.filename,
          style = mono.monoSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${movie.sizeFormatted} • ${movie.codecLabel}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
fun PrimaryGradientButton(
  text: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  cornerRadius: Dp = 20.dp,
  verticalPadding: Dp = 16.dp,
) {
  val shape = RoundedCornerShape(cornerRadius)
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .alpha(if (enabled) 1f else 0.45f)
        .shadow(elevation = if (enabled) 10.dp else 0.dp, shape = shape)
        .clip(shape)
        .background(
          brush =
            Brush.verticalGradient(
              colors =
                listOf(
                  MaterialTheme.colorScheme.primaryContainer,
                  MaterialTheme.colorScheme.secondaryContainer,
                )
            )
        )
        .border(
          width = 1.dp,
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
          shape = shape,
        )
        .clickable(
          enabled = enabled,
          interactionSource = remember { MutableInteractionSource() },
          indication = androidx.compose.material3.ripple(),
          onClick = onClick,
        )
        .padding(horizontal = 24.dp, vertical = verticalPadding),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun SecondaryGlassButton(
  text: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  iconTint: Color = MaterialTheme.colorScheme.primary,
  cornerRadius: Dp = 16.dp,
) {
  val extended = MovieLinkTheme.extendedColors
  val shape = RoundedCornerShape(cornerRadius)
  Button(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().minimumInteractiveComponentSize().height(54.dp),
    shape = shape,
    colors =
      ButtonDefaults.buttonColors(
        containerColor = extended.surfaceContainerHigh.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onSurface,
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = iconTint,
      modifier = Modifier.size(20.dp),
    )
    Spacer(modifier = Modifier.width(8.dp))
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
fun DestructiveActionButton(
  text: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(20.dp)
  Button(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().minimumInteractiveComponentSize().height(56.dp),
    shape = shape,
    colors =
      ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.90f),
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onErrorContainer,
      modifier = Modifier.size(20.dp),
    )
    Spacer(modifier = Modifier.width(10.dp))
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onErrorContainer,
      maxLines = 1,
    )
  }
}

@Composable
fun RelayConfigDialog(
  currentConfig: RelayConfig,
  onDismiss: () -> Unit,
  onSave: (String, String) -> Unit,
) {
  val extended = MovieLinkTheme.extendedColors
  var urlInput by remember(currentConfig) { mutableStateOf(currentConfig.relayBaseUrl) }
  var keyInput by remember(currentConfig) { mutableStateOf(currentConfig.hostRegistrationKey) }
  val validation = remember(urlInput) { com.example.model.RelayUrlValidator.validate(urlInput) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = extended.surfaceContainerHigh,
    title = {
      Text(
        text = "Relay Server URL",
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text =
            "Enter the public HTTPS URL of your deployed MovieLink relay server (debug builds also permit http://10.0.2.2:8080 or http://localhost:8080).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = urlInput,
          onValueChange = { urlInput = it },
          label = { Text("Public Relay URL") },
          placeholder = { Text("https://relay.yourdomain.com") },
          isError = urlInput.isNotBlank() && !validation.isValid,
          supportingText =
            if (urlInput.isNotBlank() && !validation.isValid && validation.error != null) {
              { Text(validation.error, color = MaterialTheme.colorScheme.error) }
            } else {
              null
            },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = keyInput,
          onValueChange = { keyInput = it },
          label = { Text("Registration Key (optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onSave(validation.normalizedUrl, keyInput) },
        enabled = validation.isValid,
      ) {
        Text("Save", color = MaterialTheme.colorScheme.primary)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    },
  )
}
