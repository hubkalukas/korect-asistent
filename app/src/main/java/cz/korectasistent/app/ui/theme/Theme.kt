package cz.korectasistent.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val IndigoPrimary = Color(0xFF4F46E5)
val IndigoLight = Color(0xFF6366F1)
val IndigoContainer = Color(0xFF312E81)
val EmeraldSuccess = Color(0xFF10B981)
val AmberAccent = Color(0xFFF59E0B)
val CoralRed = Color(0xFFEF4444)
val CyanAvatar = Color(0xFF22D3EE)

val SlateBackground = Color(0xFF0F172A)
val SlateSurface = Color(0xFF1E293B)
val SlateSurfaceElevated = Color(0xFF273449)
val SlateBorder = Color(0xFF334155)
val SlateTextPrimary = Color(0xFFF8FAFC)
val SlateTextSecondary = Color(0xFF94A3B8)

private val KorectDarkScheme = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color.White,
    primaryContainer = IndigoContainer,
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = EmeraldSuccess,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = Color(0xFF064E3B),
    onSecondaryContainer = Color(0xFFD1FAE5),
    tertiary = AmberAccent,
    onTertiary = Color(0xFF451A03),
    error = CoralRed,
    onError = Color.White,
    background = SlateBackground,
    onBackground = SlateTextPrimary,
    surface = SlateSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = SlateTextSecondary,
    outline = SlateBorder
)

private val KorectTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun KorectAsistentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KorectDarkScheme,
        typography = KorectTypography,
        content = content
    )
}
