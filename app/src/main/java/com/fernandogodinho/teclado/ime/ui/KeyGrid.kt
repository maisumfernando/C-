package com.fernandogodinho.teclado.ime.ui

import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.BuildConfig
import com.fernandogodinho.teclado.core.AppSettings
import com.fernandogodinho.teclado.ime.EnterKind
import com.fernandogodinho.teclado.ime.Feedback
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ime.ShiftState
import com.fernandogodinho.teclado.ime.layout.KeyAction
import com.fernandogodinho.teclado.ime.layout.KeySpec
import com.fernandogodinho.teclado.ime.layout.KeyStyle
import com.fernandogodinho.teclado.ime.layout.KeyboardLayout
import com.fernandogodinho.teclado.ui.theme.Fonts
import com.fernandogodinho.teclado.ui.theme.Ic
import com.fernandogodinho.teclado.ui.theme.mix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** A key with its on-screen rectangle (visual) and its touch rectangle (gapless). */
class KeyGeo(val key: KeySpec, val rect: Rect, val hit: Rect, val row: Int) {
    /** How far down the key is (0..1). Read only while drawing, so a key press recomposes nothing. */
    var depth by mutableFloatStateOf(0f)
    internal var rising: Job? = null
}

private fun computeGeometry(layout: KeyboardLayout, width: Float, rowHeight: Float, gapX: Float, gapY: Float): List<KeyGeo> {
    val unit = width / layout.units
    val out = ArrayList<KeyGeo>()
    layout.rows.forEachIndexed { r, row ->
        val total = row.keys.sumOf { it.width.toDouble() }.toFloat() + row.padding * 2
        var x = (layout.units - total) / 2f * unit + row.padding * unit
        val top = r * rowHeight
        row.keys.forEachIndexed { i, key ->
            val w = key.width * unit
            val hitLeft = if (i == 0) 0f else x
            val hitRight = if (i == row.keys.lastIndex) width else x + w
            out += KeyGeo(
                key = key,
                rect = Rect(x + gapX / 2, top + gapY / 2, x + w - gapX / 2, top + rowHeight - gapY / 2),
                hit = Rect(hitLeft, top, hitRight, top + rowHeight),
                row = r,
            )
            x += w
        }
    }
    return out
}

/** Finds the key under a finger. Rows are prepared once: this runs on every movement. */
private class HitMap(geometry: List<KeyGeo>, private val rowHeight: Float, private val bias: Float) {
    private val rows: List<List<KeyGeo>> = geometry.groupBy { it.row }.toSortedMap().values.toList()

    fun at(pos: Offset): KeyGeo? {
        if (rows.isEmpty()) return null
        // Fingers land slightly below where people aim.
        val row = rows[((pos.y - bias) / rowHeight).toInt().coerceIn(0, rows.lastIndex)]
        for (k in row) if (pos.x >= k.hit.left && pos.x < k.hit.right) return k
        return row.minByOrNull { abs(it.hit.center.x - pos.x) }
    }
}

/** Long-press alternatives popup. */
class AlternatesPopup(val anchor: KeyGeo, val options: List<String>, val rect: Rect, val cell: Float) {
    var selected by mutableIntStateOf(0)
    fun indexAt(x: Float): Int = ((x - rect.left) / cell).toInt().coerceIn(0, options.lastIndex)
}

/**
 * Multi-touch key tracking: press feedback, previews, long-press alternatives, backspace repeat,
 * space-bar cursor control and fast-typing rollover.
 */
class KeyTouchTracker(
    private val controller: KeyboardController,
    private val feedback: Feedback,
    private val view: View,
    private val scope: CoroutineScope,
    private val settings: () -> AppSettings,
    private val density: Float,
) {
    private var hits = HitMap(emptyList(), 1f, 0f)
    var rowHeight = 1f
        private set
    private var gridWidth = 1f

    fun update(geometry: List<KeyGeo>, rowHeight: Float, width: Float) {
        hits = HitMap(geometry, rowHeight, 2 * density)
        this.rowHeight = rowHeight
        gridWidth = width
    }
    /** Centre of each letter key and the width of a letter key, for swipe typing. */
    var letterCenters: Map<Char, FloatArray> = emptyMap()
    var letterWidth = 1f
    /** The finger's trail while swiping, drawn over the keys. */
    val trail = mutableStateListOf<Offset>()

    private val held = LinkedHashSet<KeyGeo>()

    private fun press(geo: KeyGeo) {
        geo.rising?.cancel()
        geo.depth = 1f
        held += geo
    }

    private fun release(geo: KeyGeo) {
        held -= geo
        geo.rising?.cancel()
        geo.rising = scope.launch { animate(geo.depth, 0f, animationSpec = tween(180, easing = LinearOutSlowInEasing)) { v, _ -> geo.depth = v } }
    }

    private fun releaseAll() = held.toList().forEach(::release)

    var preview by mutableStateOf<KeyGeo?>(null)
    var popup by mutableStateOf<AlternatesPopup?>(null)

    private enum class Mode { NORMAL, POPUP, CURSOR, TRACKPAD, DELETE_SWIPE, SWIPE }

    private inner class Track(var geo: KeyGeo, val down: Offset) {
        var mode = Mode.NORMAL
        var consumed = false
        var timer: Job? = null
        var cursorX = down.x
        var cursorY = down.y
        /** Latest finger position (the trackpad starts from where the finger is now). */
        var last = down
        /** Points of a swipe over the letters. */
        val path = ArrayList<Offset>()
        var wordsDeleted = 0
        fun cancel() {
            timer?.cancel()
            timer = null
        }
    }

    private val tracks = HashMap<PointerId, Track>()

    suspend fun PointerInputScope.track() {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    for (change in event.changes) {
                        when {
                            change.pressed && !change.previousPressed -> onDown(change.id, change.position)
                            !change.pressed && change.previousPressed -> onUp(change.id)
                            change.pressed -> {
                                // The screen reads the finger more often than it draws: a swipe needs every point.
                                if (tracks[change.id]?.mode == Mode.SWIPE) change.historical.forEach { onMove(change.id, it.position) }
                                onMove(change.id, change.position)
                            }
                        }
                        change.consume()
                    }
                }
            }
        } finally {
            reset()
        }
    }

    fun reset() {
        trail.clear()
        if (tracks.values.any { it.mode == Mode.TRACKPAD }) controller.onTrackpad(false)
        tracks.values.forEach { it.cancel() }
        tracks.clear()
        releaseAll()
        preview = null
        popup = null
    }

    private fun onDown(id: PointerId, pos: Offset) {
        // Trackpad active: a second finger toggles text selection instead of pressing a key.
        if (tracks.values.any { it.mode == Mode.TRACKPAD }) {
            controller.toggleTrackpadSelection()
            feedback.longPress(view, settings().haptics)
            return
        }
        // Rollover: a new finger commits keys still held by other fingers. The space bar too: with
        // two thumbs the next letter often lands before the space is released.
        for (t in tracks.values) {
            if (t.mode == Mode.NORMAL && !t.consumed && (t.geo.key.isCharacter || t.geo.key.action == KeyAction.Space)) {
                t.cancel()
                t.consumed = true
                controller.onKey(t.geo.key)
                release(t.geo)
                if (preview === t.geo) preview = null
            }
        }
        val geo = hits.at(pos) ?: return
        val track = Track(geo, pos)
        tracks[id] = track
        press(geo)
        val s = settings()
        feedback.keyDown(view, geo.key.action, s.haptics, s.sound)
        // No enlarged previews in password/incognito fields (they are visible to onlookers).
        preview = if (geo.key.isCharacter && s.keyPopup && !controller.privateField) geo else null

        when (geo.key.action) {
            KeyAction.Backspace -> {
                track.consumed = true
                controller.onBackspace(repeat = false)
                track.timer = scope.launch {
                    delay(380)
                    var interval = 70L
                    while (isActive) {
                        controller.onBackspace(repeat = true)
                        delay(interval)
                        interval = (interval - 4).coerceAtLeast(35)
                    }
                }
            }
            KeyAction.Shift -> {
                track.consumed = true
                controller.onAction(KeyAction.Shift)
            }
            else -> scheduleLongPress(track)
        }
    }

    private fun scheduleLongPress(track: Track) {
        track.cancel()
        val key = track.geo.key
        val hasAlternates = key.alternates.isNotEmpty()
        if (!hasAlternates && key.action != KeyAction.Space && key.action != KeyAction.Emoji) return
        val spaceTrackpad = key.action == KeyAction.Space && settings().spaceTrackpad
        track.timer = scope.launch {
            delay(settings().longPressDelayMs.toLong())
            if (track.mode != Mode.NORMAL || track.consumed) return@launch
            when {
                spaceTrackpad -> {
                    // Like the iPhone: the whole keyboard becomes a trackpad for the cursor.
                    track.consumed = true
                    track.mode = Mode.TRACKPAD
                    track.cursorX = track.last.x
                    track.cursorY = track.last.y
                    preview = null
                    releaseAll()
                    feedback.longPress(view, settings().haptics)
                    controller.onTrackpad(true)
                }
                key.action == KeyAction.Space || key.action == KeyAction.Emoji -> {
                    track.consumed = true
                    feedback.longPress(view, settings().haptics)
                    controller.showInputMethodPicker()
                }
                else -> openPopup(track)
            }
        }
    }

    private fun openPopup(track: Track) {
        val geo = track.geo
        val options = geo.key.alternates
        val cell = minOf(geo.rect.width.coerceAtLeast(36 * density), (gridWidth - 16 * density) / options.size)
        val width = cell * options.size
        val left = (geo.rect.center.x - cell / 2).coerceIn(8 * density, gridWidth - width - 8 * density)
        val height = geo.rect.height * 1.05f
        val rect = Rect(left, geo.rect.top - height - 6 * density, left + width, geo.rect.top - 6 * density)
        val popup = AlternatesPopup(geo, options, rect, cell)
        popup.selected = popup.indexAt(track.down.x).let { if (abs(track.down.x - geo.rect.center.x) < cell / 2) 0 else it }
        this.popup = popup
        preview = null
        track.mode = Mode.POPUP
        feedback.longPress(view, settings().haptics)
    }

    private fun onMove(id: PointerId, pos: Offset) {
        val track = tracks[id] ?: return
        track.last = pos
        when (track.mode) {
            Mode.POPUP -> popup?.let { p ->
                val i = p.indexAt(pos.x)
                if (i != p.selected) {
                    p.selected = i
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            Mode.CURSOR -> {
                val step = 11 * density
                val steps = ((pos.x - track.cursorX) / step).toInt()
                if (steps != 0) {
                    controller.moveCursor(steps)
                    track.cursorX += steps * step
                    if (settings().haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            Mode.SWIPE -> {
                val lastPoint = track.path.last()
                if ((pos - lastPoint).getDistance() >= 2 * density) {
                    track.path.add(pos)
                    trail.add(pos)
                    if (trail.size > 160) trail.removeAt(0)
                }
            }
            Mode.TRACKPAD -> {
                // Horizontal: one character per step. Vertical: one line per ~half key row.
                val stepX = 9 * density
                val stepY = rowHeight * 0.55f
                val dx = ((pos.x - track.cursorX) / stepX).toInt()
                if (dx != 0) {
                    controller.moveCursor(dx)
                    track.cursorX += dx * stepX
                    if (settings().haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                val dy = ((pos.y - track.cursorY) / stepY).toInt()
                if (dy != 0) {
                    controller.moveCursorLines(dy)
                    track.cursorY += dy * stepY
                    if (settings().haptics && controller.multiLineField) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            Mode.DELETE_SWIPE -> deleteSwipe(track, pos)
            Mode.NORMAL -> {
                val key = track.geo.key
                if (key.action == KeyAction.Backspace && track.down.x - pos.x > 28 * density) {
                    // Swipe left from backspace: erase whole words, one per step.
                    track.cancel()
                    track.mode = Mode.DELETE_SWIPE
                    deleteSwipe(track, pos)
                    return
                }
                if (track.consumed) return
                // Sliding from a letter across the keyboard: swipe typing.
                if (key.isCharacter && key.label.length == 1 && controller.swipeAllowed && tracks.size == 1 &&
                    (pos - track.down).getDistance() > letterWidth * 0.85f
                ) {
                    track.cancel()
                    track.mode = Mode.SWIPE
                    track.consumed = true
                    preview = null
                    releaseAll()
                    track.path.add(track.down)
                    track.path.add(pos)
                    trail.clear()
                    trail.add(track.down)
                    trail.add(pos)
                    return
                }
                if (key.action == KeyAction.Space && abs(pos.x - track.down.x) > 16 * density) {
                    track.cancel()
                    track.mode = Mode.CURSOR
                    track.cursorX = pos.x
                    return
                }
                val geo = hits.at(pos) ?: return
                if (geo !== track.geo && key.isCharacter && geo.key.isCharacter) {
                    release(track.geo)
                    track.geo = geo
                    press(geo)
                    if (preview != null) preview = geo
                    scheduleLongPress(track)
                }
            }
        }
    }

    private fun onUp(id: PointerId) {
        val track = tracks.remove(id) ?: return
        track.cancel()
        release(track.geo)
        if (preview === track.geo) preview = null
        when (track.mode) {
            Mode.POPUP -> {
                popup?.let { p -> controller.commitText(p.options[p.selected], fromPopup = true) }
                popup = null
            }
            Mode.CURSOR, Mode.DELETE_SWIPE -> Unit
            Mode.TRACKPAD -> controller.onTrackpad(false)
            Mode.SWIPE -> {
                trail.clear()
                val xs = FloatArray(track.path.size) { track.path[it].x }
                val ys = FloatArray(track.path.size) { track.path[it].y }
                controller.onSwipe(xs, ys, letterCenters, letterWidth)
            }
            Mode.NORMAL -> if (!track.consumed) controller.onKey(track.geo.key)
        }
    }

    private fun deleteSwipe(track: Track, pos: Offset) {
        val steps = ((track.down.x - pos.x - 28 * density) / (34 * density)).toInt() + 1
        while (track.wordsDeleted < steps) {
            controller.deleteWordBefore()
            track.wordsDeleted++
            if (settings().haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
}

/** What is written on a key, measured once and drawn many times. */
private class KeyFace(val text: TextLayoutResult?, val hint: TextLayoutResult?, val icon: VectorPainter?, val iconSize: Dp)

@Composable
fun KeyGrid(
    layout: KeyboardLayout,
    controller: KeyboardController,
    settings: AppSettings,
    rowHeight: Dp,
    feedback: Feedback,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKeyboardColors.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val currentSettings by rememberUpdatedState(settings)
    val tracker = remember(controller) {
        KeyTouchTracker(controller, feedback, view, scope, { currentSettings }, density.density)
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(rowHeight * layout.rows.size),
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val rowPx = with(density) { rowHeight.toPx() }
        val geometry = remember(layout, widthPx, rowPx) {
            with(density) { computeGeometry(layout, widthPx, rowPx, 5.dp.toPx(), 7.dp.toPx()) }.also { tracker.update(it, rowPx, widthPx) }
        }
        remember(geometry) {
            val letters = geometry.filter { it.key.isCharacter && it.key.label.length == 1 && (it.key.label[0] in 'a'..'z' || it.key.label[0] == 'ç') }
            tracker.letterCenters = letters.associate { it.key.label[0] to floatArrayOf(it.rect.center.x, it.rect.center.y) }
            tracker.letterWidth = letters.firstOrNull()?.hit?.width ?: (widthPx / 10f)
        }
        val faces = keyFaces(geometry, controller, rowHeight)

        Canvas(Modifier.fillMaxSize().then(if (BuildConfig.DEBUG) Modifier.onGloballyPositioned { tellTests(geometry, it) } else Modifier).pointerInput(geometry) { with(tracker) { track() } }) {
            val blank = controller.trackpadActive
            for (i in geometry.indices) drawKey(geometry[i], faces[i], geometry[i].depth, colors, blank, controller)
            drawTrail(tracker.trail, colors)
        }
        if (touchExploration(view)) SpokenKeys(geometry, controller)
        Balloon(tracker, controller, colors, rowHeight)
        tracker.popup?.let { AlternatesView(it, controller, colors) }
    }
}

/** Test builds say where each key is, so that the emulator script can press them (tools/emulador.py). */
private fun tellTests(geometry: List<KeyGeo>, at: LayoutCoordinates) {
    val o = at.positionOnScreen()
    android.util.Log.w("TECLAS", geometry.joinToString(" ") { "${it.key.label.replace(" ", "espaço")}=${(o.x + it.rect.center.x).roundToInt()},${(o.y + it.rect.center.y).roundToInt()}" })
}

private fun touchExploration(view: View): Boolean =
    view.context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** The keys as TalkBack sees them: a name and an action each. Exists only while TalkBack is on. */
@Composable
private fun SpokenKeys(geometry: List<KeyGeo>, controller: KeyboardController) {
    val density = LocalDensity.current
    for (geo in geometry) {
        val name = when (geo.key.action) {
            KeyAction.Backspace -> "Apagar"
            KeyAction.Shift -> when (controller.shift) { ShiftState.OFF -> "Maiúsculas"; ShiftState.ON -> "Maiúsculas, ligado"; ShiftState.LOCKED -> "Maiúsculas, travado" }
            KeyAction.Enter -> enterName(controller.enterKind)
            KeyAction.Space -> "Espaço"
            KeyAction.Emoji -> "Emojis"
            KeyAction.ToSymbols -> "Números e símbolos"
            KeyAction.ToMoreSymbols -> "Mais símbolos"
            KeyAction.ToLetters -> "Letras"
            else -> controller.displayLabel(geo.key)
        }
        Box(
            Modifier
                .offset { IntOffset(geo.hit.left.roundToInt(), geo.hit.top.roundToInt()) }
                .size(with(density) { geo.hit.width.toDp() }, with(density) { geo.hit.height.toDp() })
                .semantics {
                    contentDescription = name
                    role = Role.Button
                    onClick { if (geo.key.action == KeyAction.Backspace) controller.onBackspace(false) else controller.onKey(geo.key); true }
                },
        )
    }
}

private fun enterName(kind: EnterKind) = when (kind) {
    EnterKind.SEARCH -> "Pesquisar"
    EnterKind.SEND -> "Enviar"
    EnterKind.GO -> "Ir"
    EnterKind.NEXT -> "Próximo"
    EnterKind.PREVIOUS -> "Anterior"
    EnterKind.DONE -> "Concluir"
    EnterKind.NEWLINE -> "Nova linha"
}

@Composable
private fun keyFaces(geometry: List<KeyGeo>, controller: KeyboardController, rowHeight: Dp): List<KeyFace> {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val shift = controller.shift
    val upper = shift != ShiftState.OFF
    val icons = listOf(
        rememberVectorPainter(Ic.backspace),
        rememberVectorPainter(when (shift) { ShiftState.OFF -> Ic.shift; ShiftState.ON -> Ic.shiftOn; ShiftState.LOCKED -> Ic.shiftLock }),
        rememberVectorPainter(enterIcon(controller.enterKind)),
        rememberVectorPainter(Ic.smiley),
    )
    // Letters grow with the keys, within what is comfortable to read.
    val scale = (rowHeight.value / 58f).coerceIn(0.78f, 1.12f)
    return remember(geometry, upper, shift, controller.enterKind, measurer, density, scale) {
        fun text(s: String, size: TextUnit, weight: Int) =
            measurer.measure(s, TextStyle(fontFamily = Fonts.text, fontWeight = FontWeight(weight), fontSize = size * scale), softWrap = false, maxLines = 1)
        geometry.map { geo ->
            val key = geo.key
            when (key.action) {
                KeyAction.Backspace -> KeyFace(null, null, icons[0], 24.dp)
                KeyAction.Shift -> KeyFace(null, null, icons[1], 24.dp)
                KeyAction.Enter -> KeyFace(null, null, icons[2], 23.dp)
                KeyAction.Emoji -> KeyFace(null, null, icons[3], 24.dp)
                KeyAction.Space -> KeyFace(text(if (key.label == " ") "português" else key.label, 13.sp, 500), null, null, 0.dp)
                else -> {
                    val label = controller.displayLabel(key)
                    val size = when {
                        key.style == KeyStyle.FUNCTION && label.length > 1 -> 15.sp
                        label.length > 2 -> 16.sp
                        label.length == 1 && label[0].isLetter() -> if (upper) 22.sp else 24.sp
                        else -> 21.sp
                    }
                    KeyFace(text(label, size, if (key.style == KeyStyle.FUNCTION) 600 else 500), key.hint?.let { text(it, 10.5.sp, 500) }, null, 0.dp)
                }
            }
        }
    }
}

private fun DrawScope.drawKey(geo: KeyGeo, face: KeyFace, depth: Float, colors: KeyboardColors, blank: Boolean, controller: KeyboardController) {
    val style = geo.key.style
    val (rest, down) = when (style) {
        KeyStyle.ENTER -> colors.accent to colors.accentPressed
        KeyStyle.FUNCTION -> colors.functionKey to colors.functionKeyPressed
        else -> colors.key to colors.keyPressed
    }
    val fill = if (blank) colors.functionKey else if (depth > 0f) mix(rest, down, depth) else rest
    val radius = CornerRadius(if (style == KeyStyle.ENTER) 16.dp.toPx() else 11.dp.toPx())
    // Pressed keys sink a little instead of only changing colour.
    val inset = depth * 1.3.dp.toPx()
    val rect = Rect(geo.rect.left + inset, geo.rect.top + inset, geo.rect.right - inset, geo.rect.bottom - inset)
    if (!blank && depth < 1f && style != KeyStyle.ENTER) {
        drawRoundRect(colors.keyShadow, Offset(rect.left, rect.top + 1.3.dp.toPx() * (1f - depth)), rect.size, radius)
    }
    drawRoundRect(fill, rect.topLeft, rect.size, radius)
    if (blank) return
    val ink = when {
        style == KeyStyle.ENTER -> colors.onAccent
        style == KeyStyle.SPACE -> colors.textMuted
        geo.key.action == KeyAction.Shift && controller.shift != ShiftState.OFF -> colors.accent
        else -> colors.text
    }
    face.text?.let { t ->
        drawText(t, ink, Offset(rect.center.x - t.size.width / 2f, rect.center.y - t.size.height / 2f))
    }
    face.hint?.let { h ->
        drawText(h, colors.textMuted, Offset(rect.right - h.size.width - 5.dp.toPx(), rect.top + 1.5.dp.toPx()))
    }
    face.icon?.let { icon ->
        val s = face.iconSize.toPx()
        translate(rect.center.x - s / 2, rect.center.y - s / 2) { with(icon) { draw(Size(s, s), colorFilter = ColorFilter.tint(ink)) } }
    }
}

/** The finger's path while swiping: thin and faint at the start, thick at the finger. */
private fun DrawScope.drawTrail(points: List<Offset>, colors: KeyboardColors) {
    if (points.size < 2) return
    val from = (points.size - 46).coerceAtLeast(0)
    val n = (points.size - 1 - from).toFloat()
    for (i in from until points.size - 1) {
        val t = (i - from + 1) / n
        drawLine(colors.accent.copy(alpha = 0.12f + 0.68f * t), points[i], points[i + 1], strokeWidth = (2f + 7f * t).dp.toPx(), cap = StrokeCap.Round)
    }
}

private fun enterIcon(kind: EnterKind): ImageVector = when (kind) {
    EnterKind.SEARCH -> Ic.search
    EnterKind.SEND -> Ic.send
    EnterKind.GO, EnterKind.NEXT -> Ic.next
    EnterKind.DONE -> Ic.check
    else -> Ic.`return`
}

/** The enlarged letter over the finger. Drawn on its own small canvas: only it redraws. */
@Composable
private fun Balloon(tracker: KeyTouchTracker, controller: KeyboardController, colors: KeyboardColors, rowHeight: Dp) {
    val measurer: TextMeasurer = rememberTextMeasurer(cacheSize = 80)
    val grow = remember { Animatable(0f) }
    val geo = tracker.preview
    val shown = remember { mutableStateOf<KeyGeo?>(null) }
    if (geo != null) shown.value = geo
    LaunchedEffect(geo) {
        if (geo != null) grow.animateTo(1f, tween(70)) else { delay(45); grow.animateTo(0f, tween(90)); shown.value = null }
    }
    val g = shown.value ?: return
    val label = controller.displayLabel(g.key)
    val style = TextStyle(fontFamily = Fonts.text, fontWeight = FontWeight.Medium, fontSize = if (label.length > 2) 20.sp else 32.sp)
    Canvas(Modifier.fillMaxSize()) {
        val p = grow.value
        if (p <= 0f) return@Canvas
        val w = maxOf(g.rect.width * 1.32f, 46.dp.toPx())
        val h = rowHeight.toPx() * 1.02f
        val left = (g.rect.center.x - w / 2).coerceIn(2.dp.toPx(), size.width - w - 2.dp.toPx())
        val top = g.rect.top - h - 5.dp.toPx()
        val r = CornerRadius(15.dp.toPx())
        scale(0.82f + 0.18f * p, pivot = Offset(g.rect.center.x, g.rect.top)) {
            drawRoundRect(colors.keyShadow.copy(alpha = colors.keyShadow.alpha * 0.45f * p), Offset(left - 1.dp.toPx(), top + 3.dp.toPx()), Size(w + 2.dp.toPx(), h), r)
            drawRoundRect(colors.popup.copy(alpha = p), Offset(left, top), Size(w, h), r)
            val t = measurer.measure(label, style)
            drawText(t, colors.text.copy(alpha = p), Offset(left + w / 2 - t.size.width / 2f, top + h / 2 - t.size.height / 2f))
        }
    }
}

@Composable
private fun AlternatesView(popup: AlternatesPopup, controller: KeyboardController, colors: KeyboardColors) {
    val density = LocalDensity.current
    val rect = popup.rect
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .shadow(10.dp, shape)
            .background(colors.popup, shape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        popup.options.forEachIndexed { i, option ->
            val selected = i == popup.selected
            Box(
                Modifier
                    .weight(1f)
                    .height(with(density) { rect.height.toDp() - 8.dp })
                    .background(if (selected) colors.accent else Color.Transparent, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    controller.displayAlternate(option),
                    color = if (selected) colors.onAccent else colors.text,
                    fontFamily = Fonts.text,
                    fontWeight = FontWeight.Medium,
                    fontSize = if (option.length > 2) 15.sp else 23.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
