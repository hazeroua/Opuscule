package fr.opuscule.android.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat

data class OpusculePalette(
    val canvas: Color,
    val surface: Color,
    val surfacePressed: Color,
    val readingPaper: Color,
    val ink: Color,
    val muted: Color,
    val divider: Color,
    val accent: Color,
    val accentSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
)

private val LightPalette = OpusculePalette(
    canvas = Color(0xFFFFFFFF),
    surface = Color(0xFFF7F7F8),
    surfacePressed = Color(0xFFEAEAEA),
    readingPaper = Color(0xFFFFFFFF),
    ink = Color(0xFF111113),
    muted = Color(0xFF6F6F75),
    divider = Color(0xFFE8E8EC),
    accent = Color(0xFF171719),
    accentSoft = Color(0xFFECECEE),
    danger = Color(0xFFD92D3A),
    dangerSoft = Color(0xFFFFE7E9),
    success = Color(0xFF1E7A4D),
    successSoft = Color(0xFFE2F4E9),
    warning = Color(0xFFB56A00),
)

private val DarkPalette = OpusculePalette(
    canvas = Color(0xFF0E0E10),
    surface = Color(0xFF131315),
    surfacePressed = Color(0xFF222226),
    readingPaper = Color(0xFF0E0E10),
    ink = Color(0xFFE8E8EA),
    muted = Color(0xFF9B9B9F),
    divider = Color(0xFF29292C),
    accent = Color(0xFFEEEEEF),
    accentSoft = Color(0xFF29292D),
    danger = Color(0xFFFF716B),
    dangerSoft = Color(0xFF351615),
    success = Color(0xFF78C59A),
    successSoft = Color(0xFF112A1C),
    warning = Color(0xFFE7A95D),
)

private val LocalOpusculePalette = compositionLocalOf { LightPalette }
val LocalCompactInterface = compositionLocalOf { true }
val LocalReadingFontSize = compositionLocalOf { 17.5f }
val LocalIsDarkTheme = compositionLocalOf { false }
val LocalInterfaceZoom = compositionLocalOf { 1f }
val LocalAppFont = compositionLocalOf { "sans" }

val Canvas: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.canvas
val Surface: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.surface
val SurfacePressed: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.surfacePressed
val ReadingPaper: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.readingPaper
val Ink: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.ink
val Muted: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.muted
val Divider: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.divider
val Opuscule: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.accent
val OpusculeSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.accentSoft
val KnowledgeBlue: Color @Composable @ReadOnlyComposable get() = Opuscule
val KnowledgeBlueSoft: Color @Composable @ReadOnlyComposable get() = OpusculeSoft
val Sage: Color @Composable @ReadOnlyComposable get() = Opuscule
val SageSoft: Color @Composable @ReadOnlyComposable get() = OpusculeSoft
val Amber: Color @Composable @ReadOnlyComposable get() = Opuscule
val AmberSoft: Color @Composable @ReadOnlyComposable get() = OpusculeSoft
val Coral: Color @Composable @ReadOnlyComposable get() = Opuscule
val CoralSoft: Color @Composable @ReadOnlyComposable get() = OpusculeSoft
val Danger: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.danger
val DangerSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.dangerSoft
val Success: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.success
val SuccessSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.successSoft
val Warning: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.warning

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 39.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.45).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun OpusculeTheme(
    themeMode: String = "dark",
    compactInterface: Boolean = true,
    readingFontSize: Float = 17.5f,
    interfaceZoom: Float = 1f,
    interfaceTextScale: Float = 1f,
    fontFamily: String = "sans",
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val palette = if (dark) DarkPalette else LightPalette
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, interfaceZoom, interfaceTextScale) {
        Density(baseDensity.density * interfaceZoom, baseDensity.fontScale * interfaceTextScale)
    }
    val typography = remember(fontFamily) {
        val family = when (fontFamily) {
            "serif" -> FontFamily.Serif
            "mono" -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        }
        fun TextStyle.withFont() = copy(fontFamily = family)
        AppTypography.copy(
            displayLarge = AppTypography.displayLarge.withFont(), displayMedium = AppTypography.displayMedium.withFont(),
            displaySmall = AppTypography.displaySmall.withFont(), headlineLarge = AppTypography.headlineLarge.withFont(),
            headlineMedium = AppTypography.headlineMedium.withFont(), headlineSmall = AppTypography.headlineSmall.withFont(),
            titleLarge = AppTypography.titleLarge.withFont(), titleMedium = AppTypography.titleMedium.withFont(),
            titleSmall = AppTypography.titleSmall.withFont(), bodyLarge = AppTypography.bodyLarge.withFont(),
            bodyMedium = AppTypography.bodyMedium.withFont(), bodySmall = AppTypography.bodySmall.withFont(),
            labelLarge = AppTypography.labelLarge.withFont(), labelMedium = AppTypography.labelMedium.withFont(),
            labelSmall = AppTypography.labelSmall.withFont(),
        )
    }
    val colors = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.canvas,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.ink,
            secondary = palette.accent,
            onSecondary = palette.canvas,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.ink,
            tertiary = palette.accent,
            onTertiary = palette.canvas,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.readingPaper,
            onSurface = palette.ink,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.muted,
            outline = palette.divider,
            surfaceTint = palette.surfacePressed,
            error = palette.danger,
            errorContainer = palette.dangerSoft,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            secondary = palette.accent,
            onSecondary = palette.canvas,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.ink,
            tertiary = palette.accent,
            onTertiary = palette.canvas,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.readingPaper,
            onSurface = palette.ink,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.muted,
            outline = palette.divider,
            surfaceTint = palette.surfacePressed,
            error = palette.danger,
            errorContainer = palette.dangerSoft,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = palette.canvas.toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(
        LocalOpusculePalette provides palette,
        LocalCompactInterface provides compactInterface,
        LocalReadingFontSize provides readingFontSize,
        LocalIsDarkTheme provides dark,
        LocalInterfaceZoom provides interfaceZoom,
        LocalAppFont provides fontFamily,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(colorScheme = colors, typography = typography, content = content)
    }
}
