package com.kpcc.signage.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val Brand = Color(0xFF4F5DFF)

private val Dark = darkColorScheme(
    primary = Color(0xFF9AA4FF), onPrimary = Color(0xFF0B1170), primaryContainer = Color(0xFF2C36B8), onPrimaryContainer = Color(0xFFE0E0FF),
    secondary = Color(0xFF7DD3FC), background = Color(0xFF0F1115), surface = Color(0xFF0F1115),
    surfaceContainer = Color(0xFF181B22), surfaceContainerHigh = Color(0xFF1F232C), surfaceContainerLow = Color(0xFF14171D),
    surfaceVariant = Color(0xFF262A33), outlineVariant = Color(0xFF2E333D),
)
private val Light = lightColorScheme(
    primary = Brand, onPrimary = Color.White, primaryContainer = Color(0xFFE0E2FF), onPrimaryContainer = Color(0xFF0B1170),
    secondary = Color(0xFF0E7490), background = Color(0xFFF6F7FB), surface = Color(0xFFF6F7FB),
)

@Immutable
data class StatusColors(val ok: Color, val warn: Color, val danger: Color, val info: Color, val neutral: Color, val accent: Color)

val LocalStatus = staticCompositionLocalOf { StatusColors(Color.Green, Color.Yellow, Color.Red, Color.Cyan, Color.Gray, Brand) }

@Composable
fun KpccTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val status = if (dark) StatusColors(Color(0xFF34D399), Color(0xFFFBBF24), Color(0xFFF87171), Color(0xFF60A5FA), Color(0xFF9CA3AF), scheme.primary)
    else StatusColors(Color(0xFF0E9F6E), Color(0xFFB7791F), Color(0xFFDC2626), Color(0xFF2563EB), Color(0xFF6B7280), scheme.primary)
    androidx.compose.runtime.CompositionLocalProvider(LocalStatus provides status) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
