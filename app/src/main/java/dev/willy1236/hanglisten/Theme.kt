package dev.willy1236.hanglisten

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 夜市燈泡串的配色。琥珀只代表播放、紅只代表錯誤，所以 Material 的 primary 用暖白／墨色，
 * 讓 TextField、Slider、Switch 這些預設吃 primary 的元件不會把琥珀拿去當裝飾。
 * 刻意不接 Dynamic Color：桌布配色會蓋掉燈泡的語意色。
 */
@Immutable
internal data class LampColors(
    val lit: Color,
    val filament: Color,
    val glow: Color,
    val litText: Color,
    val off: Color,
    val fault: Color,
)

private val DarkLamps = LampColors(
    lit = Color(0xFFF2B544),
    filament = Color(0xFFFFF2C4),
    glow = Color(0x55F2B544),
    litText = Color(0xFFE9C77C),
    off = Color(0xFF6A6D76),
    fault = Color(0xFFE0483D),
)

private val LightLamps = LampColors(
    lit = Color(0xFFE59A12),
    filament = Color(0xFFFFE7A3),
    glow = Color(0x44E59A12),
    litText = Color(0xFF8A5600),
    off = Color(0xFF8A8274),
    fault = Color(0xFFC8372D),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFEDE6D6),
    onPrimary = Color(0xFF16181D),
    primaryContainer = Color(0xFF35383F),
    onPrimaryContainer = Color(0xFFEDE6D6),
    inversePrimary = Color(0xFF3A3830),
    secondary = Color(0xFFCFC6B2),
    onSecondary = Color(0xFF16181D),
    secondaryContainer = Color(0xFF2C2F37),
    onSecondaryContainer = Color(0xFFEDE6D6),
    tertiary = Color(0xFFF2B544),
    onTertiary = Color(0xFF16181D),
    tertiaryContainer = Color(0xFFF2B544),
    onTertiaryContainer = Color(0xFF16181D),
    background = Color(0xFF16181D),
    onBackground = Color(0xFFEDE6D6),
    surface = Color(0xFF16181D),
    onSurface = Color(0xFFEDE6D6),
    surfaceVariant = Color(0xFF252830),
    onSurfaceVariant = Color(0xFFB8B09E),
    surfaceTint = Color(0xFF16181D),
    inverseSurface = Color(0xFFEDE6D6),
    inverseOnSurface = Color(0xFF16181D),
    error = Color(0xFFF0877E),
    onError = Color(0xFF3B0A06),
    errorContainer = Color(0xFF4A1916),
    onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF6A6D76),
    outlineVariant = Color(0xFF2E3139),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2F37),
    surfaceDim = Color(0xFF111317),
    surfaceContainerLowest = Color(0xFF111317),
    surfaceContainerLow = Color(0xFF1A1C21),
    surfaceContainer = Color(0xFF1C1F25),
    surfaceContainerHigh = Color(0xFF252830),
    surfaceContainerHighest = Color(0xFF2C2F37),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF23252C),
    onPrimary = Color(0xFFF6F1E7),
    primaryContainer = Color(0xFFDFD6C5),
    onPrimaryContainer = Color(0xFF23252C),
    inversePrimary = Color(0xFFEDE6D6),
    secondary = Color(0xFF4A4539),
    onSecondary = Color(0xFFF6F1E7),
    secondaryContainer = Color(0xFFE6DECF),
    onSecondaryContainer = Color(0xFF23252C),
    tertiary = Color(0xFFE59A12),
    onTertiary = Color(0xFF23252C),
    tertiaryContainer = Color(0xFFF2B544),
    onTertiaryContainer = Color(0xFF23252C),
    background = Color(0xFFF6F1E7),
    onBackground = Color(0xFF1E1B16),
    surface = Color(0xFFF6F1E7),
    onSurface = Color(0xFF1E1B16),
    surfaceVariant = Color(0xFFE6DECF),
    onSurfaceVariant = Color(0xFF5B5447),
    surfaceTint = Color(0xFFF6F1E7),
    inverseSurface = Color(0xFF23252C),
    inverseOnSurface = Color(0xFFF6F1E7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF8A8274),
    outlineVariant = Color(0xFFD9D1C1),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFBF8F2),
    surfaceDim = Color(0xFFE2DACB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1EBDF),
    surfaceContainer = Color(0xFFECE5D7),
    surfaceContainerHigh = Color(0xFFE6DECF),
    surfaceContainerHighest = Color(0xFFDFD6C5),
)

/** 全 App 只有三級字：大（App 標題、對話框標題）、中（台名、內文）、小（狀態與說明）。 */
private val AppTypography = run {
    val large = TextStyle(fontFamily = FontFamily.Default, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
    val medium = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, lineHeight = 24.sp)
    val small = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp)
    val mediumBold = medium.copy(fontWeight = FontWeight.Bold)
    val smallLabel = small.copy(fontWeight = FontWeight.Medium)
    Typography(
        displayLarge = large, displayMedium = large, displaySmall = large,
        headlineLarge = large, headlineMedium = large, headlineSmall = large,
        titleLarge = large, titleMedium = mediumBold, titleSmall = smallLabel,
        bodyLarge = medium, bodyMedium = small, bodySmall = small,
        labelLarge = smallLabel, labelMedium = smallLabel, labelSmall = smallLabel,
    )
}

internal val LocalLampColors = staticCompositionLocalOf { DarkLamps }

@Composable
internal fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalLampColors provides if (dark) DarkLamps else LightLamps) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            content = content,
        )
    }
}

internal enum class Lamp { LIT, FLICKER, DIM, OFF, FAULT }

internal val PlaybackService.Status.lamp: Lamp
    get() = when (this) {
        PlaybackService.Status.PLAYING -> Lamp.LIT
        PlaybackService.Status.RESOLVING, PlaybackService.Status.BUFFERING -> Lamp.FLICKER
        PlaybackService.Status.AD_BREAK -> Lamp.DIM
        PlaybackService.Status.PAUSED, PlaybackService.Status.OFFLINE -> Lamp.OFF
        PlaybackService.Status.ERROR -> Lamp.FAULT
    }

/** 燈泡只是輔助，旁邊一定要有狀態文字，所以這裡不帶 semantics。 */
@Composable
internal fun Bulb(lamp: Lamp, size: Dp, modifier: Modifier = Modifier, glow: Boolean = true) {
    val colors = LocalLampColors.current
    val background = MaterialTheme.colorScheme.surface
    val flicker = if (lamp == Lamp.FLICKER) {
        val transition = rememberInfiniteTransition(label = "flicker")
        val alpha by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.7f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "flicker",
        )
        alpha
    } else 0f
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2
        when (lamp) {
            Lamp.LIT -> {
                if (glow) {
                    drawCircle(
                        Brush.radialGradient(listOf(colors.glow, Color.Transparent), center, r * 2.4f),
                        radius = r * 2.4f,
                    )
                }
                drawCircle(
                    Brush.radialGradient(
                        0f to colors.filament,
                        0.65f to colors.lit,
                        center = Offset(this.size.width * 0.4f, this.size.height * 0.35f),
                        radius = r * 1.1f,
                    ),
                    radius = r,
                )
            }
            Lamp.FLICKER -> drawCircle(colors.lit.copy(alpha = flicker), radius = r)
            Lamp.DIM -> drawCircle(colors.lit.copy(alpha = 0.45f), radius = r)
            Lamp.OFF -> {
                val stroke = 1.5.dp.toPx()
                drawCircle(colors.off, radius = r - stroke / 2, style = Stroke(stroke))
            }
            Lamp.FAULT -> {
                drawCircle(colors.fault, radius = r)
                val arm = r * 0.45f
                val width = (r * 0.28f).coerceAtLeast(1.5.dp.toPx())
                drawLine(background, center + Offset(-arm, -arm), center + Offset(arm, arm), width, StrokeCap.Round)
                drawLine(background, center + Offset(arm, -arm), center + Offset(-arm, arm), width, StrokeCap.Round)
            }
        }
    }
}

/** 每台的招牌色：只當 6dp 小色標，不做底色。String.hashCode 有規格保證，跨次啟動都穩定。 */
internal fun signboardColor(channel: String): Color =
    SIGNBOARD[(channel.hashCode() and Int.MAX_VALUE) % SIGNBOARD.size]

// 避開琥珀與紅：那兩個顏色留給播放與錯誤
private val SIGNBOARD = listOf(
    Color(0xFF7B5CB8),
    Color(0xFF4F9FB8),
    Color(0xFF2F8F86),
    Color(0xFF3F74C4),
    Color(0xFFC4508A),
    Color(0xFF5E9A3A),
    Color(0xFFA0789A),
    Color(0xFF6E7F99),
)

@Composable
internal fun SignboardTag(channel: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(6.dp)
            .background(signboardColor(channel), RoundedCornerShape(2.dp)),
    )
}
