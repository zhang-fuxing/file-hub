package cn.com.zhangfuxing.filehub.client.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F66F5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FF),
    onPrimaryContainer = Color(0xFF122F6B),
    secondary = Color(0xFF0E9F8E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8F5EE),
    onSecondaryContainer = Color(0xFF003731),
    tertiary = Color(0xFF7B61FF),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEAE2FF),
    onTertiaryContainer = Color(0xFF2B1B6B),
    surface = Color(0xFFFAFCFF),
    onSurface = Color(0xFF172033),
    background = Color(0xFFEEF4FF),
    onBackground = Color(0xFF172033),
    surfaceVariant = Color(0xFFE8EEF9),
    onSurfaceVariant = Color(0xFF4A5873),
    outline = Color(0xFFBCC8DE),
    error = Color(0xFFC62828)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAEC6FF),
    onPrimary = Color(0xFF12306C),
    primaryContainer = Color(0xFF23488F),
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondary = Color(0xFF7EE0D1),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF005047),
    onSecondaryContainer = Color(0xFFC8F5EE),
    tertiary = Color(0xFFC6B8FF),
    onTertiary = Color(0xFF2B1B6B),
    tertiaryContainer = Color(0xFF43318F),
    onTertiaryContainer = Color(0xFFEAE2FF),
    surface = Color(0xFF121722),
    onSurface = Color(0xFFE6ECF7),
    background = Color(0xFF0B0F17),
    onBackground = Color(0xFFE6ECF7),
    surfaceVariant = Color(0xFF252D3C),
    onSurfaceVariant = Color(0xFFBAC6D8),
    outline = Color(0xFF55627A),
    error = Color(0xFFFFB4AB)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val AppTypography = Typography().copy(
    titleLarge = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun FileHubClientTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content
    )
}