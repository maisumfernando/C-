package com.fernandogodinho.teclado.ime.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.fernandogodinho.teclado.ui.theme.FgTheme
import com.fernandogodinho.teclado.ui.theme.Tones
import com.fernandogodinho.teclado.ui.theme.mix

@Immutable
data class KeyboardColors(
    val background: Color,
    val key: Color,
    val keyPressed: Color,
    val functionKey: Color,
    val functionKeyPressed: Color,
    val keyShadow: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color,
    val popup: Color,
    val divider: Color,
    val chip: Color,
    /** Text of errors and of "listening". */
    val danger: Color,
    /** Fill of the button that stops the recording, under a white icon. */
    val recording: Color,
    val ok: Color,
    val surface: Color,
    /** Behind the voice wave. */
    val swirl: Color,
    val isDark: Boolean,
)

/** Keyboard colours worked out from a theme. Checked by ThemeContrastTest on every theme. */
object KeyboardPalette {
    fun of(theme: FgTheme, dark: Boolean): KeyboardColors = of(theme.tones(dark))

    fun of(t: Tones): KeyboardColors = KeyboardColors(
        background = t.base,
        key = if (t.dark) t.raised else t.surface,
        keyPressed = if (t.dark) mix(t.raised, t.text, 0.16f) else mix(t.surface, t.text, 0.14f),
        functionKey = if (t.dark) t.surface else t.raised,
        functionKeyPressed = if (t.dark) mix(t.surface, t.text, 0.18f) else mix(t.raised, t.text, 0.14f),
        keyShadow = if (t.dark) t.deep.copy(alpha = 0.55f) else mix(t.line, t.text, 0.25f).copy(alpha = 0.55f),
        text = t.text,
        textMuted = t.muted,
        accent = t.accent,
        accentPressed = mix(t.accent, t.base, 0.22f),
        onAccent = t.onAccent,
        popup = if (t.dark) mix(t.raised, t.text, 0.08f) else t.surface,
        divider = t.line.copy(alpha = 0.6f),
        chip = mix(t.base, t.raised, if (t.dark) 0.6f else 0.75f),
        danger = t.danger,
        recording = if (t.dark) Color(0xFFE5484D) else Color(0xFFC42B2F),
        ok = t.ok,
        surface = t.surface,
        swirl = t.swirl,
        isDark = t.dark,
    )

    /** Every palette (used by tests). */
    val all: List<Pair<String, KeyboardColors>>
        get() = FgTheme.entries.flatMap { listOf("${it.label} escuro" to of(it, true), "${it.label} claro" to of(it, false)) }
}

val LocalKeyboardColors = staticCompositionLocalOf { KeyboardPalette.of(FgTheme.CAFE, true) }
