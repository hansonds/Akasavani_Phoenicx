package org.phoenicx.akasavani.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF0B1020)
    val Surface = Color(0xFF141A2E)
    val Surface2 = Color(0xFF1C2340)
    val Stroke = Color(0xFF263056)
    val Gold = Color(0xFFFFB020)
    val GoldLight = Color(0xFFFFC54D)
    val Orange = Color(0xFFFF8A00)
    val OnGold = Color(0xFF1A1206)
    val Text = Color(0xFFF4F6FB)
    val Sub = Color(0xFF8E97B5)
    val Live = Color(0xFFFF4D5E)
    val PlayingBg = Color(0xFF2A2412)
    val Track = Color(0xFF3A4470)

    private val avatars = listOf(
        0xFF3B5BDB, 0xFF0CA678, 0xFFE8590C, 0xFFAE3EC9, 0xFF1098AD,
        0xFFD6336C, 0xFF5C940D, 0xFF7048E8, 0xFFF08C00, 0xFF2F9E44,
    ).map { Color(it) }

    fun avatar(seed: String): Color = avatars[Math.floorMod(seed.hashCode(), avatars.size)]
}

private val scheme = darkColorScheme(
    primary = Palette.Gold,
    onPrimary = Palette.OnGold,
    secondary = Palette.Orange,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.Sub,
    outline = Palette.Stroke,
)

@Composable
fun AkasavaniTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
