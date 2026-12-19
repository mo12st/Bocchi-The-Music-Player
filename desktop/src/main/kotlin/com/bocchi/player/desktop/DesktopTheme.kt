package com.bocchi.player.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The desktop's colours, taken from the phone's own palette so the two apps
 * look like one product.
 *
 * The phone's Theme.kt lives in the Android module and reaches for Android
 * APIs (the status-bar icons), so it cannot be depended on from here yet. This
 * is the Bocchi scheme and nothing else: the same near-black surface, the same
 * coral accent. Moving the whole theme into :sharedUi is the follow-up, and it
 * is the reason this file exists at all rather than importing the real one.
 */
object BocchiColors {
    val Accent = Color(0xFFF07A8E)
    val AccentSoft = Color(0xFFF2A0AE)
    val Surface = Color(0xFF0E0E11)
    val SurfaceHigh = Color(0xFF17171C)
    val SurfaceHigher = Color(0xFF202027)
    val OnSurface = Color(0xFFF3F1F4)
    val OnSurfaceMuted = Color(0xFF9C9AA3)
    val Outline = Color(0xFF2C2C34)
}

private val DesktopScheme = darkColorScheme(
    primary = BocchiColors.Accent,
    onPrimary = Color(0xFF1A0A0E),
    secondary = BocchiColors.AccentSoft,
    background = BocchiColors.Surface,
    onBackground = BocchiColors.OnSurface,
    surface = BocchiColors.Surface,
    onSurface = BocchiColors.OnSurface,
    surfaceVariant = BocchiColors.SurfaceHigh,
    onSurfaceVariant = BocchiColors.OnSurfaceMuted,
    surfaceContainer = BocchiColors.SurfaceHigh,
    surfaceContainerHigh = BocchiColors.SurfaceHigher,
    outline = BocchiColors.Outline,
)

@Composable
fun BocchiDesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DesktopScheme, typography = Typography(), content = content)
}
