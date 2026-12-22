package com.fernandogodinho.teclado.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.R
import com.fernandogodinho.teclado.core.ThemeMode

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg weights: Int) = FontFamily(
    weights.map { w -> Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
)

/** Red Hat, the same typeface as FG Launcher. */
object Fonts {
    val display = family(R.font.red_hat_display, 400, 500, 600, 700)
    val text = family(R.font.red_hat_text, 400, 500, 600, 700)
}

val LocalTones = staticCompositionLocalOf { FgTheme.CAFE.night }

fun colorScheme(t: Tones): ColorScheme {
    val box = mix(t.base, t.accent, if (t.dark) 0.16f else 0.14f)
    val scheme = if (t.dark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = t.accent, onPrimary = t.onAccent,
        primaryContainer = box, onPrimaryContainer = t.text,
        secondary = t.muted, onSecondary = t.base,
        secondaryContainer = t.raised, onSecondaryContainer = t.text,
        tertiary = t.ok, onTertiary = t.base,
        background = t.base, onBackground = t.text,
        surface = t.base, onSurface = t.text,
        surfaceVariant = t.raised, onSurfaceVariant = t.muted,
        surfaceTint = t.accent,
        surfaceContainerLowest = t.deep, surfaceContainerLow = t.surface, surfaceContainer = t.surface,
        surfaceContainerHigh = if (t.dark) t.raised else t.surface, surfaceContainerHighest = t.raised,
        outline = mix(t.line, t.muted, 0.35f), outlineVariant = t.line,
        error = t.danger, onError = if (t.dark) t.deep else Color.White,
    )
}

private val AppTypography = Typography().let { t ->
    fun TextStyle.display(size: Int, line: Int, weight: Int = 600, spacing: Double = -0.02) =
        copy(fontFamily = Fonts.display, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.em)
    fun TextStyle.body(size: Int, line: Int, weight: Int = 400) =
        copy(fontFamily = Fonts.text, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp)
    t.copy(
        displayLarge = t.displayLarge.display(56, 58, spacing = -0.04), displayMedium = t.displayMedium.display(46, 48, spacing = -0.035),
        displaySmall = t.displaySmall.display(38, 41, spacing = -0.03),
        headlineLarge = t.headlineLarge.display(32, 36), headlineMedium = t.headlineMedium.display(28, 32), headlineSmall = t.headlineSmall.display(23, 28),
        titleLarge = t.titleLarge.display(21, 26, spacing = -0.01), titleMedium = t.titleMedium.display(17, 23, spacing = -0.006), titleSmall = t.titleSmall.body(14, 20, 600),
        bodyLarge = t.bodyLarge.body(17, 25), bodyMedium = t.bodyMedium.body(15, 22), bodySmall = t.bodySmall.body(13, 18),
        labelLarge = t.labelLarge.body(15, 20, 600), labelMedium = t.labelMedium.body(13, 17, 500), labelSmall = t.labelSmall.body(12, 16, 500),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp), extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun TecladoTheme(mode: ThemeMode = ThemeMode.SYSTEM, theme: FgTheme = FgTheme.CAFE, content: @Composable () -> Unit) {
    val tones = theme.tones(isDark(mode))
    val scheme = remember(tones) { colorScheme(tones) }
    CompositionLocalProvider(LocalTones provides tones) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
            // Without a Surface, Text with no explicit colour falls back to black. It also paints
            // the background behind route transitions.
            Surface(Modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onBackground, content = content)
        }
    }
}
