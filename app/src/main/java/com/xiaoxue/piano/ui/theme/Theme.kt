package com.xiaoxue.piano.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val XiaoXueLightColors = lightColorScheme(
    primary = Color(0xFFE05A84),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCE6),
    onPrimaryContainer = Color(0xFF4A1025),
    secondary = Color(0xFF6B5B95),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE7F6),
    onSecondaryContainer = Color(0xFF261A42),
    background = Color(0xFFFFF9FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF9EFF3),
    onSurface = Color(0xFF231920),
    onSurfaceVariant = Color(0xFF5D4C56)
)

@Composable
fun XiaoXuePianoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XiaoXueLightColors,
        content = content
    )
}
