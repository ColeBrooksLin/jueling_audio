package com.jueling.audio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF0F1115)
val CardDark = Color(0xFF181B22)
val CardBorder = Color(0xFF27272A)
val AmberGold = Color(0xFFF59E0B)
val TextPrimary = Color(0xFFF4F4F5)
val TextMuted = Color(0xFFA1A1AA)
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
