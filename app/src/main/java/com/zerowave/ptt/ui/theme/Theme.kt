package com.zerowave.ptt.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0B0F17)
val SurfaceDark = Color(0xFF131B2A)
val SurfaceElevated = Color(0xFF1B263B)
val CyanPulse = Color(0xFF00E5FF)
val EmeraldSecure = Color(0xFF00E676)
val CoralTransmit = Color(0xFFFF4D5A)
val AmberWarn = Color(0xFFFFB300)
val TextPrimary = Color(0xFFF1F5F9)
val TextMuted = Color(0xFF8B9BB4)

private val ZeroWaveColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = ObsidianBg,
    secondary = EmeraldSecure,
    onSecondary = ObsidianBg,
    tertiary = CoralTransmit,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted
)

@Composable
fun ZeroWaveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZeroWaveColorScheme,
        content = content
    )
}
