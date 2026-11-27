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
    // One UI-like neutrals: light grey screen, near-white cards.
    background = Color(0xFFF2F2F5),
    surface = Color(0xFFF2F2F5),
    surfaceVariant = Color(0xFFE3E3E8),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainerLowest = Color(0xFFFCFCFE),
    surfaceContainer = Color(0xFFEDEDF0),
    surfaceContainerHigh = Color(0xFFE8E8EC),
    outlineVariant = Color(0xFFDADADF),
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
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceVariant = Color(0xFF2E2E32),
    onSurfaceVariant = Color(0xFFA0A0A6),
    surfaceContainerLowest = Color(0xFF1A1A1D),
    surfaceContainer = Color(0xFF141416),
    surfaceContainerHigh = Color(0xFF26262A),
    outlineVariant = Color(0xFF333338),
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
