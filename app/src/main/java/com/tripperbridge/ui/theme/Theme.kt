package com.tripperbridge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    secondary = DarkOnSurfaceVariant,
    onSecondary = DarkBackground,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkBackground,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    error = StatusErrorDark,
    onError = DarkBackground
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    secondary = LightOnSurfaceVariant,
    onSecondary = LightBackground,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightBackground,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    outline = LightOutline,
    error = StatusErrorLight,
    onError = LightOnPrimary
)

@Immutable
data class TripperStatusColors(
    val connected: Color,
    val warning: Color,
    val error: Color
)

val LocalTripperStatusColors = staticCompositionLocalOf {
    TripperStatusColors(
        connected = StatusConnectedDark,
        warning = StatusWarningDark,
        error = StatusErrorDark
    )
}

@Composable
fun TripperBridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val statusColors = if (darkTheme) {
        TripperStatusColors(
            connected = StatusConnectedDark,
            warning = StatusWarningDark,
            error = StatusErrorDark
        )
    } else {
        TripperStatusColors(
            connected = StatusConnectedLight,
            warning = StatusWarningLight,
            error = StatusErrorLight
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalTripperStatusColors provides statusColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TripperTypography,
            content = content
        )
    }
}
