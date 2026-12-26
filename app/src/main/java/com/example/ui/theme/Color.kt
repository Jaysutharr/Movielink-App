package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Core Stitch Color Palette
val Primary = Color(0xFFD2BBFF)
val OnPrimary = Color(0xFF3F008E)
val PrimaryContainer = Color(0xFF7C3AED)
val OnPrimaryContainer = Color(0xFFEDE0FF)

val Secondary = Color(0xFFD2BBFF)
val OnSecondary = Color(0xFF3B1E6F)
val SecondaryContainer = Color(0xFF523787)
val OnSecondaryContainer = Color(0xFFC3A6FF)

val Tertiary = Color(0xFFFFB784)
val OnTertiary = Color(0xFF4F2500)

val ErrorColor = Color(0xFFFFB4AB)
val OnErrorColor = Color(0xFF690005)
val ErrorContainerColor = Color(0xFF93000A)
val OnErrorContainerColor = Color(0xFFFFDAD6)

val Success = Color(0xFF4ADE80)
val OnSuccess = Color(0xFF052E16)
val SuccessContainer = Color(0xFF14532D)
val OnSuccessContainer = Color(0xFFBBF7D0)

val Background = Color(0xFF100D16)
val OnBackground = Color(0xFFE8DFEE)
val Surface = Color(0xFF15121B)
val SurfaceDim = Color(0xFF15121B)
val SurfaceBright = Color(0xFF3C3742)
val SurfaceContainerLowest = Color(0xFF100D16)
val SurfaceContainerLow = Color(0xFF1D1A24)
val SurfaceContainer = Color(0xFF221E28)
val SurfaceContainerHigh = Color(0xFF2C2833)
val SurfaceContainerHighest = Color(0xFF37333E)

val OnSurface = Color(0xFFE8DFEE)
val SurfaceVariant = Color(0xFF4A4455)
val OnSurfaceVariant = Color(0xFFCCC3D8)
val Outline = Color(0xFF958DA1)
val OutlineVariant = Color(0xFF4A4455)
val InverseSurface = Color(0xFFE8DFEE)
val InverseOnSurface = Color(0xFF332F39)
val InversePrimary = Color(0xFF732EE4)
val ScrimColor = Color(0xFF000000)

@Immutable
data class MovieLinkExtendedColors(
  val success: Color = Success,
  val onSuccess: Color = OnSuccess,
  val successContainer: Color = SuccessContainer,
  val onSuccessContainer: Color = OnSuccessContainer,
  val surfaceBright: Color = SurfaceBright,
  val surfaceContainerLowest: Color = SurfaceContainerLowest,
  val surfaceContainerLow: Color = SurfaceContainerLow,
  val surfaceContainer: Color = SurfaceContainer,
  val surfaceContainerHigh: Color = SurfaceContainerHigh,
  val surfaceContainerHighest: Color = SurfaceContainerHighest,
)
