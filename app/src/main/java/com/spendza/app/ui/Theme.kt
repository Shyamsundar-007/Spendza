package com.spendza.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Spendza palette: warm off-white, charcoal, deep forest, muted sage, terracotta and ochre accents. */
@Immutable
data class SpendzaColors(
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val ink: Color,
    val inkMuted: Color,
    val brand: Color,
    val onBrand: Color,
    val brandSoft: Color,
    val income: Color,
    val expense: Color,
    val warning: Color,
    val isDark: Boolean,
)

val LightColors = SpendzaColors(
    bg = Color(0xFFF6F3EC), surface = Color(0xFFFCFBF7), surfaceAlt = Color(0xFFEEEADF),
    border = Color(0xFFE1DCCE), ink = Color(0xFF1C1F1D), inkMuted = Color(0xFF6C716C),
    brand = Color(0xFF1F4D3A), onBrand = Color(0xFFF6F3EC), brandSoft = Color(0xFFDDE6DD),
    income = Color(0xFF2F7D58), expense = Color(0xFFB5523A), warning = Color(0xFFB8892E), isDark = false,
)

val DarkColors = SpendzaColors(
    bg = Color(0xFF121513), surface = Color(0xFF1A1F1C), surfaceAlt = Color(0xFF242A26),
    border = Color(0xFF2B332E), ink = Color(0xFFECEAE3), inkMuted = Color(0xFF9AA19B),
    brand = Color(0xFF86BE9F), onBrand = Color(0xFF10231A), brandSoft = Color(0xFF243A2F),
    income = Color(0xFF7FC49C), expense = Color(0xFFE2896E), warning = Color(0xFFD9B05A), isDark = true,
)

val LocalSpendza = staticCompositionLocalOf { LightColors }

object Sp {
    val c: SpendzaColors
        @Composable @ReadOnlyComposable get() = LocalSpendza.current
}

private val Serif = FontFamily.Serif
private val Sans = FontFamily.SansSerif

val SpendzaTypography = Typography(
    headlineLarge = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.3.sp),
)

/** Serif numerals give amounts their editorial, premium feel. */
fun numStyle(size: Int, weight: FontWeight = FontWeight.Medium) = TextStyle(
    fontFamily = Serif, fontWeight = weight, fontSize = size.sp, letterSpacing = (-0.5).sp,
)

private fun scheme(c: SpendzaColors): ColorScheme {
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.brand, onPrimary = c.onBrand, secondary = c.brand, onSecondary = c.onBrand,
        background = c.bg, onBackground = c.ink, surface = c.surface, onSurface = c.ink,
        surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.inkMuted, outline = c.border, outlineVariant = c.border,
        error = c.expense, primaryContainer = c.brandSoft, onPrimaryContainer = c.ink,
        secondaryContainer = c.brandSoft, onSecondaryContainer = c.ink, surfaceTint = c.brand,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surfaceAlt,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
    )
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun SpendzaTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalSpendza provides c) {
        MaterialTheme(colorScheme = scheme(c), typography = SpendzaTypography, content = content)
    }
}
