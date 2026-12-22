package com.fernandogodinho.teclado.ime

import android.os.SystemClock
import android.view.inputmethod.InputConnection

/**
 * The text field being edited, with a local copy of the text just before the cursor.
 *
 * Every question asked to an [InputConnection] stops the keyboard until the app answers, and slow
 * apps take tens of milliseconds. Asking on each key is what makes a keyboard feel heavy, so the
 * keyboard remembers what it wrote and only asks again when the app changes something by itself.
 *
 * The copy is limited to a few hundred characters, lives in memory only and is not kept at all in
 * private fields.
 */
class Field(private val clock: () -> Long = SystemClock::uptimeMillis, private val connection: () -> InputConnection?) {

    private val text = StringBuilder()
    /** True when [text] is known to match the field. */
    private var known = false
    /** True when [text] goes back to the very start of the field. */
    private var fromStart = false
    /** Cursor positions our own edits will produce; the app confirms them one by one, later. */
    private val expected = ArrayDeque<Int>()
    private var lastEditAt = 0L

    /** Where the cursor is, or -1 when the app does not say. */
    var cursor = -1
        private set
    var hasSelection = false
        private set
    /** Set in private fields: nothing is remembered. */
    var remember = true
        set(value) { field = value; if (!value) forget() }

    val connected: Boolean get() = connection() != null

    fun start(selStart: Int, selEnd: Int, initial: CharSequence?) {
        forget()
        cursor = minOf(selStart, selEnd)
        hasSelection = selStart != selEnd && selStart >= 0 && selEnd >= 0
        if (remember && initial != null && cursor >= 0) {
            text.append(initial.takeLast(KEEP))
            fromStart = initial.length >= cursor
            known = true
        }
    }

    /** Drops the copy: the next question goes to the app. */
    fun forget() {
        text.setLength(0)
        known = false
        fromStart = false
        expected.clear()
    }

    /**
     * The app reported a cursor position. Returns true when it was not caused by our own edits,
     * i.e. the user tapped somewhere or the app changed the text. Fast typing gets here late and
     * in bursts: the confirmations of older keys are recognised and ignored.
     */
    fun onSelection(start: Int, end: Int): Boolean {
        val at = minOf(start, end)
        if (start == end) {
            val i = expected.indexOf(at)
            if (i >= 0) {
                repeat(i + 1) { expected.removeFirst() }
                hasSelection = false
                return false
            }
            if (at == cursor && !hasSelection && expected.isEmpty()) return false
        }
        forget()
        cursor = at
        hasSelection = start != end
        return true
    }

    /**
     * True when the app never confirmed an edit: it refused or altered the text (length limits,
     * masks for phone numbers…). The copy is then dropped.
     */
    fun checkUnconfirmed(now: Long = clock()): Boolean {
        if (expected.isEmpty() || now - lastEditAt < CONFIRM_MS) return false
        forget()
        return true
    }

    /** Up to [n] characters before the cursor. Null only when there is no field. */
    fun before(n: Int): String? {
        if (known && (text.length >= n || fromStart)) return text.takeLast(n).toString()
        val ic = connection() ?: return null
        if (!remember || n > KEEP || cursor < 0) return ic.getTextBeforeCursor(n, 0)?.toString()
        val real = ic.getTextBeforeCursor(KEEP, 0)?.toString() ?: return null
        text.setLength(0)
        text.append(real)
        fromStart = real.length < KEEP
        known = true
        return real.takeLast(n)
    }

    fun after(n: Int): String = connection()?.getTextAfterCursor(n, 0)?.toString().orEmpty()

    fun selected(): String = connection()?.getSelectedText(0)?.toString().orEmpty()

    /** Writes [s] at the cursor, replacing the selection if there is one. */
    fun commit(s: String): Boolean = edit(0, s)

    fun delete(n: Int): Boolean = edit(n, "")

    /** Replaces the [n] characters before the cursor with [s], as a single change for the app. */
    fun edit(n: Int, s: String): Boolean {
        val ic = connection() ?: return false
        val both = n > 0 && s.isNotEmpty()
        if (both) ic.beginBatchEdit()
        if (n > 0) ic.deleteSurroundingText(n, 0)
        if (s.isNotEmpty() || n == 0) ic.commitText(s, 1)
        if (both) ic.endBatchEdit()
        written(n, s)
        return true
    }

    private fun written(removed: Int, added: String) {
        lastEditAt = clock()
        if (known) {
            text.setLength((text.length - removed).coerceAtLeast(0))
            text.append(added)
            if (text.length > KEEP * 2) {
                text.delete(0, text.length - KEEP)
                fromStart = false
            }
            if (text.isEmpty() && !fromStart) known = false
        }
        hasSelection = false
        if (cursor >= 0) {
            val before = cursor
            cursor = (cursor - removed).coerceAtLeast(0) + added.length
            // An edit that leaves the cursor in place is not reported by the app.
            if (cursor != before) expected.addLast(cursor)
            if (expected.size > 64) expected.removeFirst()
        }
    }

    /** The app changes the text or the cursor on its own (arrow keys, editor actions…). */
    fun <T> outside(block: (InputConnection) -> T): T? {
        val ic = connection() ?: return null
        val r = block(ic)
        forget()
        return r
    }

    private companion object {
        const val KEEP = 256
        const val CONFIRM_MS = 250L
    }
}
