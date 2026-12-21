package com.lulu.pair.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** 暖白底、杏橙操作色和可可色文字，所有页面共用明暗两套颜色。 */
object LuluColors {
    val pink = Color(0xFFE65376)
    val ok = Color(0xFF32AD7B)
}

private val Light = lightColorScheme(
    primary = Color(0xFFAE4815),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0C5),
    onPrimaryContainer = Color(0xFF52250B),
    secondaryContainer = Color(0xFFFFE0C5),
    onSecondaryContainer = Color(0xFF52250B),
    background = Color(0xFFFAF5EF),
    onBackground = Color(0xFF36261F),
    surface = Color(0xFFFFFDFB),
    onSurface = Color(0xFF36261F),
    surfaceVariant = Color(0xFFF5EDE5),
    onSurfaceVariant = Color(0xFF79665A),
    outline = Color(0xFFAA9384),
    outlineVariant = Color(0xFFEADFD6),
    error = Color(0xFFB73931),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB980),
    onPrimary = Color(0xFF402006),
    primaryContainer = Color(0xFF643619),
    onPrimaryContainer = Color(0xFFFFE8D5),
    secondaryContainer = Color(0xFF643619),
    onSecondaryContainer = Color(0xFFFFE8D5),
    background = Color(0xFF191614),
    onBackground = Color(0xFFF7EDE4),
    surface = Color(0xFF282320),
    onSurface = Color(0xFFF7EDE4),
    surfaceVariant = Color(0xFF372F2A),
    onSurfaceVariant = Color(0xFFCBB6A9),
    outline = Color(0xFF9B877B),
    outlineVariant = Color(0xFF493D35),
    error = Color(0xFFFFA59A),
)

private val LuluTypography = Typography(
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
)

@Composable
fun LuluTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(dark) {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
            }
            onDispose { }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = LuluTypography,
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp)),
    ) {
        Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}
