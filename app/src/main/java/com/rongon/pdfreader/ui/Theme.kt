package com.rongon.pdfreader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val PdfRed = Color(0xFFD32F2F)
val PdfRedSoft = Color(0xFFFDE7E7)
val StarGold = Color(0xFFFFB300)

val FolderColors: List<Long> = listOf(
    0xFF1E88E5, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA,
    0xFFE53935, 0xFF00897B, 0xFF6D4C41, 0xFF546E7A,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD6),
    onPrimaryContainer = Color(0xFF410002),
    secondary = Color(0xFF775652),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE4E1),
    onSecondaryContainer = Color(0xFF2C1512),
    tertiary = Color(0xFF1565C0),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6E3FF),
    onTertiaryContainer = Color(0xFF001B3E),
    background = Color(0xFFFFFBFF),
    surface = Color(0xFFFFFBFF),
    surfaceVariant = Color(0xFFF3E7E6),
    onSurfaceVariant = Color(0xFF5A4F4E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB4AB),
    onPrimary = Color(0xFF690005),
    primaryContainer = Color(0xFF93000A),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFE7BDB7),
    secondaryContainer = Color(0xFF5D3F3B),
    onSecondaryContainer = Color(0xFFFFDAD6),
    tertiary = Color(0xFF90CAF9),
    tertiaryContainer = Color(0xFF0D47A1),
    onTertiaryContainer = Color(0xFFD6E3FF),
)

@Composable
fun RongonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
