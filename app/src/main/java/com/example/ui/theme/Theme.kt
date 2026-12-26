package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

private val MovieLinkDarkColorScheme =
  darkColorScheme(
    primary = Primary,
    onPrimary = OnPrimary,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Secondary,
    onSecondary = OnSecondary,
    secondaryContainer = SecondaryContainer,
    onSecondaryContainer = OnSecondaryContainer,
    tertiary = Tertiary,
    onTertiary = OnTertiary,
    error = ErrorColor,
    onError = OnErrorColor,
    errorContainer = ErrorContainerColor,
    onErrorContainer = OnErrorContainerColor,
    background = Background,
    onBackground = OnBackground,
    surface = Surface,
    onSurface = OnSurface,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = OnSurfaceVariant,
    surfaceDim = SurfaceDim,
    surfaceBright = SurfaceBright,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    outline = Outline,
    outlineVariant = OutlineVariant,
    inverseSurface = InverseSurface,
    inverseOnSurface = InverseOnSurface,
    inversePrimary = InversePrimary,
    scrim = ScrimColor,
  )

val MovieLinkShapes =
  Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
  )

val LocalExtendedColors = staticCompositionLocalOf { MovieLinkExtendedColors() }
val LocalMonoTypography = staticCompositionLocalOf { MovieLinkMonoTypography() }

object MovieLinkTheme {
  val extendedColors: MovieLinkExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalExtendedColors.current

  val monoTypography: MovieLinkMonoTypography
    @Composable
    @ReadOnlyComposable
    get() = LocalMonoTypography.current
}

@Composable
fun MovieLinkTheme(content: @Composable () -> Unit) {
  CompositionLocalProvider(
    LocalExtendedColors provides MovieLinkExtendedColors(),
    LocalMonoTypography provides MovieLinkMonoTypography(),
  ) {
    MaterialTheme(
      colorScheme = MovieLinkDarkColorScheme,
      typography = MovieLinkTypography,
      shapes = MovieLinkShapes,
      content = content,
    )
  }
}
