package com.efree.algertv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

val Accent = Color(0xFF31C48D)
val AccentDim = Color(0xFF1F8F68)
val Bg = Color(0xFF0B1220)
val SurfaceBg = Color(0xFF141C2B)
val SurfaceHi = Color(0xFF1E293B)
val TextMain = Color(0xFFEDF2F7)
val TextDim = Color(0xFF9AA8BC)

private val AlgerColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04170F),
    background = Bg,
    onBackground = TextMain,
    surface = SurfaceBg,
    onSurface = TextMain,
    surfaceVariant = SurfaceHi,
    onSurfaceVariant = TextDim,
)

@Composable
fun AlgerTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AlgerColors,
        typography = Typography(
            bodyMedium = TextStyle(fontSize = 16.sp, color = TextMain),
        ),
        content = content,
    )
}
