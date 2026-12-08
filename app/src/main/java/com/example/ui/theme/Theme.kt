package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CameraProDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = OnAmberGold,
    primaryContainer = AmberGoldContainer,
    onPrimaryContainer = AmberGold,
    secondary = OpticalCyan,
    onSecondary = ObsidianBlack,
    secondaryContainer = OpticalCyanContainer,
    onSecondaryContainer = OpticalCyan,
    tertiary = CinemaRed,
    onTertiary = CrispWhite,
    tertiaryContainer = CinemaRedContainer,
    onTertiaryContainer = CinemaRed,
    background = ObsidianBlack,
    onBackground = CrispWhite,
    surface = DarkroomSurface,
    onSurface = CrispWhite,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = MutedSilver,
    outline = SubtleBorder,
    outlineVariant = DimSteel,
    error = CinemaRed,
    onError = CrispWhite,
)

@Composable
fun AndroidCameraProTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = CameraProDarkColorScheme,
        typography = Typography,
        content = content,
    )
}
