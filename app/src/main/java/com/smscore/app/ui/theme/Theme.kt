package com.smscore.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.smscore.app.data.ThemeMode

// SMS Core's own palette: deep teal with warm neutrals.
private val Teal = Color(0xFF1F6F5C)
private val TealLight = Color(0xFF8FD6C0)
private val Amber = Color(0xFFB4690E)

private val Light = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFE3),
    onPrimaryContainer = Color(0xFF00382C),
    secondary = Color(0xFF4B635A),
    secondaryContainer = Color(0xFFDDE8E2),
    tertiary = Amber,
    tertiaryContainer = Color(0xFFFFDDB8),
    background = Color(0xFFF7F8F6),
    surface = Color(0xFFF7F8F6),
    surfaceVariant = Color(0xFFE6ECE8),
    surfaceContainer = Color(0xFFEEF2EF),
    surfaceContainerHigh = Color(0xFFE8EDEA),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = TealLight,
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF0F5142),
    onPrimaryContainer = Color(0xFFCDEFE3),
    secondary = Color(0xFFB2CCC1),
    secondaryContainer = Color(0xFF344C43),
    tertiary = Color(0xFFFFB960),
    tertiaryContainer = Color(0xFF6B3D00),
    background = Color(0xFF101413),
    surface = Color(0xFF101413),
    surfaceVariant = Color(0xFF3F4945),
    surfaceContainer = Color(0xFF1B201E),
    surfaceContainerHigh = Color(0xFF252B28),
)

@Composable
fun SmsCoreTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
