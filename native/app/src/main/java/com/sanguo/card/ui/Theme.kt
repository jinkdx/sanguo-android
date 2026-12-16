package com.sanguo.card.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF14181C)
val Panel = Color(0xFF1E252B)
val Panel2 = Color(0xFF262F36)
val Line = Color(0xFF33404A)
val TextMain = Color(0xFFE6E9EC)
val Dim = Color(0xFF8B98A3)
val Gold = Color(0xFFD9B26A)
val Red = Color(0xFFE05B4C)
val Green = Color(0xFF4CAF7D)

private val SanguoColors = darkColorScheme(
    primary = Gold,
    onPrimary = Color(0xFF10151A),
    background = Bg,
    onBackground = TextMain,
    surface = Panel,
    onSurface = TextMain,
)

@Composable
fun SanguoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SanguoColors, content = content)
}