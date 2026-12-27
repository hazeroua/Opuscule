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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import fr.opuscule.android.R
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
    val backdrop: Color,
    val learn: Color,
    val plan: Color,
    val connect: Color,
    val share: Color,
    val amber: Color,
)

private val LightPalette = OpusculePalette(
    canvas = Color(0xFFFFFFFF),
    surface = Color(0xFFF5F3FA),
    surfacePressed = Color(0xFFEBE8F3),
    readingPaper = Color(0xFFFFFFFF),
    ink = Color(0xFF1A1625),
    muted = Color(0xFF686179),
    divider = Color(0xFFE6E3EE),
    accent = Color(0xFF5231C9),
    accentSoft = Color(0xFFEFEBFB),
    danger = Color(0xFFC62F3B),
    dangerSoft = Color(0xFFFCE9EA),
    success = Color(0xFF1B7A50),
    successSoft = Color(0xFFE3F3EA),
    warning = Color(0xFF9A5C08),
    backdrop = Color(0xFFEAE8F2),
    learn = Color(0xFFC4482A),
    plan = Color(0xFF1B7A50),
    connect = Color(0xFF1F66C7),
    share = Color(0xFFB43474),
    amber = Color(0xFF9A5C08),
)

private val DarkPalette = OpusculePalette(
    canvas = Color(0xFF131219),
    surface = Color(0xFF1B1924),
    surfacePressed = Color(0xFF282535),
    readingPaper = Color(0xFF131219),
    ink = Color(0xFFEEECF6),
    muted = Color(0xFFA29DB5),
    divider = Color(0xFF2B2838),
    accent = Color(0xFFA594FF),
    accentSoft = Color(0xFF28233F),
    danger = Color(0xFFFF7D7D),
    dangerSoft = Color(0xFF371A20),
    success = Color(0xFF63CD98),
    successSoft = Color(0xFF14291F),
    warning = Color(0xFFE5A94F),
    backdrop = Color(0xFF0A090E),
    learn = Color(0xFFFF9A76),
    plan = Color(0xFF63CD98),
    connect = Color(0xFF7CB4F8),
    share = Color(0xFFF190BD),
    amber = Color(0xFFE5A94F),
)

private val LocalOpusculePalette = compositionLocalOf { LightPalette }
val LocalCompactInterface = compositionLocalOf { true }
val LocalReadingFontSize = compositionLocalOf { 17.5f }
val LocalIsDarkTheme = compositionLocalOf { false }
val LocalInterfaceZoom = compositionLocalOf { 1f }
val LocalAppFont = compositionLocalOf { "opuscule" }

val Canvas: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.canvas
val Surface: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.surface
val SurfacePressed: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.surfacePressed
val ReadingPaper: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.readingPaper
val Ink: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.ink
val Muted: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.muted
val Divider: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.divider
val Opuscule: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.accent
val OpusculeSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.accentSoft
val KnowledgeBlue: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.connect
val KnowledgeBlueSoft: Color @Composable @ReadOnlyComposable get() = softOf(KnowledgeBlue)
val Sage: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.plan
val SageSoft: Color @Composable @ReadOnlyComposable get() = softOf(Sage)
val Amber: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.amber
val AmberSoft: Color @Composable @ReadOnlyComposable get() = softOf(Amber)
val Coral: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.learn
val CoralSoft: Color @Composable @ReadOnlyComposable get() = softOf(Coral)
val Danger: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.danger
val DangerSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.dangerSoft
val Success: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.success
val SuccessSoft: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.successSoft
val Warning: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.warning

// One hue per kind of use, the same as --hue-* on the web.
val Backdrop: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.backdrop
val HueShare: Color @Composable @ReadOnlyComposable get() = LocalOpusculePalette.current.share

/** The quiet tile behind something drawn in [color]. */
@Composable
@ReadOnlyComposable
fun softOf(color: Color): Color = color.copy(alpha = if (LocalIsDarkTheme.current) .15f else .1f).compositeOver(Canvas)

@OptIn(ExperimentalTextApi::class)
private fun variable(file: Int, weight: Int, style: FontStyle = FontStyle.Normal) =
    Font(file, FontWeight(weight), style, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
internal val InstrumentSans = FontFamily(listOf(400, 500, 600, 700).map { variable(R.font.instrument_sans, it) })
internal val Literata = FontFamily(
    listOf(400, 500, 600, 700).flatMap { listOf(variable(R.font.literata, it), variable(R.font.literata_italic, it, FontStyle.Italic)) },
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(26.dp),
)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 39.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.45).sp),
    headlineMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp),
)

@Composable
fun OpusculeTheme(
    themeMode: String = "dark",
    compactInterface: Boolean = true,
    readingFontSize: Float = 17.5f,
    interfaceZoom: Float = 1f,
    interfaceTextScale: Float = 1f,
    fontFamily: String = "opuscule",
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
            "serif" -> Literata
            "mono" -> FontFamily.Monospace
            else -> InstrumentSans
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
            onPrimary = Color(0xFF160D38),
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.ink,
            secondary = palette.accent,
            onSecondary = if (dark) Color(0xFF160D38) else Color.White,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.ink,
            tertiary = palette.accent,
            onTertiary = if (dark) Color(0xFF160D38) else Color.White,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.readingPaper,
            onSurface = palette.ink,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.muted,
            outline = palette.divider,
            outlineVariant = palette.divider,
            surfaceContainerLowest = palette.canvas,
            surfaceContainerLow = palette.canvas,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surface,
            surfaceContainerHighest = palette.surfacePressed,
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
            onSecondary = if (dark) Color(0xFF160D38) else Color.White,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.ink,
            tertiary = palette.accent,
            onTertiary = if (dark) Color(0xFF160D38) else Color.White,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.readingPaper,
            onSurface = palette.ink,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.muted,
            outline = palette.divider,
            outlineVariant = palette.divider,
            surfaceContainerLowest = palette.canvas,
            surfaceContainerLow = palette.canvas,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surface,
            surfaceContainerHighest = palette.surfacePressed,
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
            window.navigationBarColor = Color.Transparent.toArgb()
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
        LocalContentColor provides palette.ink,
    ) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = AppShapes, content = content)
    }
}
