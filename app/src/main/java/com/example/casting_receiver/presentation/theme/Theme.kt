package com.example.casting_receiver.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object ReceiverColors {
    val Background = Color(0xFF07070C)
    val Surface = Color(0xFF111119)
    val SurfaceRaised = Color(0xFF191924)
    val SurfaceFocused = Color(0xFF262636)
    val Outline = Color(0x22FFFFFF)

    val Violet = Color(0xFF8B5CF6)
    val VioletLight = Color(0xFFC4B5FD)
    val Blue = Color(0xFF3B82F6)
    val Cyan = Color(0xFF22D3EE)

    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)

    val TextPrimary = Color(0xFFF5F5FA)
    val TextSecondary = Color(0xFFA3A3B8)
    val TextTertiary = Color(0xFF6E6E85)

    val AccentGradient = Brush.linearGradient(listOf(Violet, Blue))
}

object TvDimens {
    val OverscanHorizontal = 48.dp
    val OverscanVertical = 27.dp
    val CardRadius = 20.dp
    val ButtonRadius = 14.dp
    val Gap = 16.dp
    val GapLarge = 28.dp
    val FocusBorder = 2.dp
    const val FOCUS_SCALE = 1.06f
}

private val ReceiverTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 46.sp, lineHeight = 54.sp, letterSpacing = (-0.5).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 42.sp, lineHeight = 50.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 42.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 19.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.4.sp),
)

private val ReceiverColorScheme = darkColorScheme(
    primary = ReceiverColors.Violet,
    onPrimary = Color.White,
    secondary = ReceiverColors.Blue,
    onSecondary = Color.White,
    tertiary = ReceiverColors.Cyan,
    background = ReceiverColors.Background,
    onBackground = ReceiverColors.TextPrimary,
    surface = ReceiverColors.Surface,
    onSurface = ReceiverColors.TextPrimary,
    surfaceVariant = ReceiverColors.SurfaceRaised,
    onSurfaceVariant = ReceiverColors.TextSecondary,
    error = ReceiverColors.Error,
    outline = ReceiverColors.Outline,
)

@Composable
fun ReceiverTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ReceiverColorScheme, typography = ReceiverTypography, content = content)
}
