package com.example.myapplication.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.example.myapplication.DarkAppPalette
import com.example.myapplication.LightAppPalette
import com.example.myapplication.LocalAppPalette

private val LightColorScheme = lightColorScheme(
    primary = ForestGreen,
    onPrimary = Color.White,
    primaryContainer = MintPill,
    onPrimaryContainer = ForestGreenDark,
    secondary = AccentGreen,
    onSecondary = Color.White,
    secondaryContainer = SoftSage,
    onSecondaryContainer = InkDark,
    background = PureWhite,
    onBackground = InkDark,
    surface = PureWhite,
    onSurface = InkDark,
    surfaceVariant = SoftSage,
    onSurfaceVariant = SlateMuted,
    outline = Color(0xFFD5E0D9),
    error = Color(0xFFC62828),
    onError = Color.White,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimaryGreen,
    onPrimary = Color.White,
    primaryContainer = DarkSageContainer,
    onPrimaryContainer = DarkAccentMint,
    secondary = DarkAccentMint,
    onSecondary = Color(0xFF062111),
    secondaryContainer = Color(0xFF18251E),
    onSecondaryContainer = DarkTextPrimary,
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = Color(0xFF18251E),
    onSurfaceVariant = DarkTextMuted,
    outline = Color(0xFF2B3D32),
    error = Color(0xFFF87171),
    onError = Color(0xFF2A0909),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val appPalette = if (darkTheme) DarkAppPalette else LightAppPalette

    CompositionLocalProvider(LocalAppPalette provides appPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
