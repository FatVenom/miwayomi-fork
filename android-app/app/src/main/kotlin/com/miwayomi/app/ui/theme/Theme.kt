package com.miwayomi.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object MiwayomiColors {
    val Bg = Color(0xFF0B0B0F)
    val Bg2 = Color(0xFF101016)
    val Panel = Color(0xFF16161D)
    val Panel2 = Color(0xFF1D1D26)
    val Panel3 = Color(0xFF262631)
    val Border = Color(0xFF2B2B36)
    val Text = Color(0xFFF2F2F7)
    val Muted = Color(0xFF9A9AA8)
    val Accent = Color(0xFFF47521)
    val AccentHi = Color(0xFFFF8C3B)
    val AccentDim = Color(0x29F47521)
    val Danger = Color(0xFFFF4D5E)
    val Fav = Color(0xFFFFD23F)
    val Success = Color(0xFF34D399)
}

private val MiwayomiDarkScheme = darkColorScheme(
    primary = MiwayomiColors.Accent,
    onPrimary = Color(0xFF140900),
    primaryContainer = Color(0xFF3B1F0A),
    onPrimaryContainer = MiwayomiColors.AccentHi,
    secondary = MiwayomiColors.AccentHi,
    onSecondary = Color(0xFF140900),
    secondaryContainer = MiwayomiColors.Panel2,
    onSecondaryContainer = MiwayomiColors.Text,
    tertiary = MiwayomiColors.Fav,
    background = MiwayomiColors.Bg,
    onBackground = MiwayomiColors.Text,
    surface = MiwayomiColors.Panel,
    onSurface = MiwayomiColors.Text,
    surfaceVariant = MiwayomiColors.Panel2,
    onSurfaceVariant = MiwayomiColors.Muted,
    outline = MiwayomiColors.Border,
    outlineVariant = Color(0xFF23232D),
    error = MiwayomiColors.Danger,
    onError = Color.White,
)

private val MiwayomiTypography = Typography(
    headlineLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = MiwayomiColors.Text, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MiwayomiColors.Text),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MiwayomiColors.Text),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MiwayomiColors.Text),
    bodyLarge = TextStyle(fontSize = 14.5.sp, color = MiwayomiColors.Text, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, color = MiwayomiColors.Muted, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MiwayomiColors.Text),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = MiwayomiColors.Muted),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = MiwayomiColors.Muted),
)

@Composable
fun MiwayomiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MiwayomiDarkScheme,
        typography = MiwayomiTypography,
        content = content,
    )
}
