package com.lulu.pair.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** 暖纸水豚风：和 LuluPet 网页版同一套令牌（web/css/app.css）。 */
object LuluColors {
    val paper = Color(0xFFFBF3EA)
    val paper2 = Color(0xFFF6E7D7)
    val card = Color(0xFFFFFDFA)
    val card2 = Color(0xFFFFF8F1)
    val ink = Color(0xFF3A2A20)
    val ink2 = Color(0xFF806A5A)
    val ink3 = Color(0xFFB19D8F)
    val line = Color(0x1F6E3E18)
    val accent = Color(0xFFE88A4A)
    val accentDeep = Color(0xFFCF6F2E)
    val accentSoft = Color(0xFFFDE3CD)
    val pink = Color(0xFFEF6A88)
    val ok = Color(0xFF3C9F66)
    val bad = Color(0xFFCF4A3C)

    // 深色：同样的暖调，只是压暗
    val dPaper = Color(0xFF201914)
    val dCard = Color(0xFF2B221C)
    val dCard2 = Color(0xFF332920)
    val dInk = Color(0xFFF2E6DA)
    val dInk2 = Color(0xFFBCA797)
    val dInk3 = Color(0xFF8C7868)
}

private val Light = lightColorScheme(
    primary = LuluColors.accent,
    onPrimary = Color.White,
    primaryContainer = LuluColors.accentSoft,
    onPrimaryContainer = LuluColors.accentDeep,
    background = LuluColors.paper,
    onBackground = LuluColors.ink,
    surface = LuluColors.card,
    onSurface = LuluColors.ink,
    surfaceVariant = LuluColors.paper2,
    onSurfaceVariant = LuluColors.ink2,
    outline = LuluColors.ink3,
    error = LuluColors.bad,
)

private val Dark = darkColorScheme(
    primary = LuluColors.accent,
    onPrimary = Color(0xFF2B1A0C),
    primaryContainer = Color(0xFF4A2F1A),
    onPrimaryContainer = LuluColors.accentSoft,
    background = LuluColors.dPaper,
    onBackground = LuluColors.dInk,
    surface = LuluColors.dCard,
    onSurface = LuluColors.dInk,
    surfaceVariant = LuluColors.dCard2,
    onSurfaceVariant = LuluColors.dInk2,
    outline = LuluColors.dInk3,
    error = Color(0xFFE8877C),
)

private val LuluTypography = Typography(
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 21.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, fontWeight = FontWeight.Bold),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 11.sp),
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
        content = content,
    )
}
