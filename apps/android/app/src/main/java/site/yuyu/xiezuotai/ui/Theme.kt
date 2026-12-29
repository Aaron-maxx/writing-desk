package site.yuyu.xiezuotai.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * 应用内 fallback palette（关闭「跟随系统配色」或 Android 12 以下使用）。
 * 全部是 Material 3 的 color role，不直接按颜色名在界面上取色。
 *
 * 日间：墨蓝主色 + 微冷纸面；夜间：低饱和蓝灰深色面；护眼：鼠尾草绿纸面。
 * 每个角色成对给出 on* / container / 表面层级，保证 M3 对比度。
 */
private val DayColors = lightColorScheme(
    primary = Color(0xFF2E4D6B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCFE5FF),
    onPrimaryContainer = Color(0xFF0B1F33),
    secondary = Color(0xFF52606F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E3F2),
    onSecondaryContainer = Color(0xFF141C24),
    tertiary = Color(0xFF74582B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDDAD),
    onTertiaryContainer = Color(0xFF271900),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF191C1E),
    surface = Color(0xFFF8F9FC),
    onSurface = Color(0xFF191C1E),
    surfaceVariant = Color(0xFFDEE3EA),
    onSurfaceVariant = Color(0xFF42474E),
    outline = Color(0xFF72777F),
    outlineVariant = Color(0xFFC2C7CF),
    inverseSurface = Color(0xFF2D3133),
    inverseOnSurface = Color(0xFFEFF1F4),
    inversePrimary = Color(0xFFA6C9EE),
    surfaceDim = Color(0xFFD9DCE0),
    surfaceBright = Color(0xFFF8F9FC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F4F8),
    surfaceContainer = Color(0xFFECEEF2),
    surfaceContainerHigh = Color(0xFFE6E9ED),
    surfaceContainerHighest = Color(0xFFE0E3E8),
)

private val NightColors = darkColorScheme(
    primary = Color(0xFFA6C9EE),
    onPrimary = Color(0xFF0A1F33),
    primaryContainer = Color(0xFF27455F),
    onPrimaryContainer = Color(0xFFCFE5FF),
    secondary = Color(0xFFB8C8D8),
    onSecondary = Color(0xFF24313D),
    secondaryContainer = Color(0xFF3A4753),
    onSecondaryContainer = Color(0xFFD7E3F2),
    tertiary = Color(0xFFE9C176),
    onTertiary = Color(0xFF3E2E08),
    tertiaryContainer = Color(0xFF57431A),
    onTertiaryContainer = Color(0xFFFFDDAD),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111418),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF111418),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF42474E),
    onSurfaceVariant = Color(0xFFC2C7CF),
    outline = Color(0xFF8C9199),
    outlineVariant = Color(0xFF42474E),
    inverseSurface = Color(0xFFE2E2E6),
    inverseOnSurface = Color(0xFF2D3133),
    inversePrimary = Color(0xFF2E4D6B),
    surfaceDim = Color(0xFF111418),
    surfaceBright = Color(0xFF373A3E),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF191C1F),
    surfaceContainer = Color(0xFF1D2023),
    surfaceContainerHigh = Color(0xFF272A2E),
    surfaceContainerHighest = Color(0xFF32363A),
)

private val EyeColors = lightColorScheme(
    primary = Color(0xFF3F6650),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC1EBD0),
    onPrimaryContainer = Color(0xFF0A2015),
    secondary = Color(0xFF52634F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E8D0),
    onSecondaryContainer = Color(0xFF182118),
    tertiary = Color(0xFF3A6467),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBDE9EC),
    onTertiaryContainer = Color(0xFF002022),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FAF2),
    onBackground = Color(0xFF181D17),
    surface = Color(0xFFF5FAF2),
    onSurface = Color(0xFF181D17),
    surfaceVariant = Color(0xFFDCE5D9),
    onSurfaceVariant = Color(0xFF414941),
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFFC0C9BE),
    inverseSurface = Color(0xFF2D322D),
    inverseOnSurface = Color(0xFFEFF2EB),
    inversePrimary = Color(0xFFA5CFB3),
    surfaceDim = Color(0xFFD6DBD4),
    surfaceBright = Color(0xFFF5FAF2),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5EC),
    surfaceContainer = Color(0xFFE9EFE5),
    surfaceContainerHigh = Color(0xFFE4EAE0),
    surfaceContainerHighest = Color(0xFFDEE4DA),
)

/** M3 typography 层级；中文走系统默认字体，不内嵌第三方字体。 */
private val WritingTypography = Typography()

/** M3 shape tokens（默认 extraSmall/small/medium/large/extraLarge 与 Expressive 扩展档）。 */
private val WritingShapes = Shapes()

/**
 * 写作台主题：
 * - theme = "day" / "night" / "eye"
 * - dynamicColor 且 Android 12+ 时，日间/夜间使用系统壁纸动态取色；护眼保留绿色纸面
 * - 动效统一使用 M3 Expressive MotionScheme（spring 参数来自 material3 官方 token）
 */
@Composable
fun WritingTheme(
    theme: String,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val dark = theme == "night"
    val context = LocalContext.current
    val colorScheme = when {
        theme == "eye" -> EyeColors
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> NightColors
        else -> DayColors
    }
    val motionScheme = remember { MotionScheme.expressive() }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = motionScheme,
        shapes = WritingShapes,
        typography = WritingTypography,
        content = content,
    )
}

/** 供预览/截图测试使用：强制关闭动态取色的明暗主题。 */
@Composable
fun WritingStaticTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    WritingTheme(theme = if (dark) "night" else "day", dynamicColor = false, content = content)
}
