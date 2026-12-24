package com.jueling.audio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF0D0F14)
val CardDark = Color(0xFF161922)
val CardBorder = Color(0xFF252B39)
val AmberGold = Color(0xFFF59E0B)
val TextPrimary = Color(0xFFF3F4F6)
val TextMuted = Color(0xFF8E96A4)
val RoseFav = Color(0xFFFB7185)
val EmeraldLive = Color(0xFF34D399)

private val JuelingDarkScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = Color(0xFF09090B),
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = CardDark,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFF1D212A),
    onSurfaceVariant = TextMuted,
    outline = CardBorder,
    error = RoseFav
)

@Composable
fun JuelingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JuelingDarkScheme,
        content = content
    )
}
