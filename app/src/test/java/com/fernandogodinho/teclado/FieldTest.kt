package com.fernandogodinho.teclado

import android.view.inputmethod.InputConnection
import com.fernandogodinho.teclado.ime.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** The keyboard's local copy of the text must always agree with what the app holds. */
class FieldTest {
    /** A text field that counts how many times the keyboard had to stop and ask. */
    private class App(var text: String = "", var limit: Int = 1000) {
        var cursor = text.length
        var questions = 0
        val updates = ArrayDeque<Int>()
        val ic: InputConnection = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, m, a ->
            when (m.name) {
                "getTextBeforeCursor" -> { questions++; text.substring((cursor - a[0] as Int).coerceAtLeast(0), cursor) }
                "commitText" -> {
                    val s = a[0].toString()
                    if (text.length + s.length <= limit) { text = text.substring(0, cursor) + s + text.substring(cursor); cursor += s.length; updates += cursor }
                    true
                }
                "deleteSurroundingText" -> {
                    val n = a[0] as Int
                    text = text.removeRange(cursor - n, cursor); cursor -= n; updates += cursor
                    true
                }
                else -> if (m.returnType == Boolean::class.javaPrimitiveType) true else null
            }
        } as InputConnection
    }

    /** The first question, when the field gets the focus, is the only one. */
    private fun open(app: App) = Field(clock = { 0 }) { app.ic }.apply { start(app.cursor, app.cursor); before(1); app.questions = 0 }

    @Test fun hidingAndShowingTheKeyboardKeepsTheRealPosition() {
        val app = App("Doutor Simão")
        val f = open(app)
        f.forget() // keyboard hidden
        app.cursor = 6
        assertTrue(f.onSelection(6, 6)) // the tap that brings it back
        assertEquals("Doutor", f.before(20))
        assertEquals(6, f.cursor)
    }

    @Test fun typingNeverAsksTheApp() {
        val app = App("Olá")
        val f = open(app)
        for (c in " mundo") { f.commit(c.toString()); f.before(16) }
        f.edit(5, "Brasil")
        assertEquals("Olá Brasil", app.text)
        assertEquals("Olá Brasil", f.before(200))
        assertEquals(0, app.questions)
    }

    @Test fun lateConfirmationsAreNotMistakenForTaps() {
        val app = App()
        val f = open(app)
        for (c in "rapidez") f.commit(c.toString())
        while (app.updates.isNotEmpty()) app.updates.removeFirst().let { assertFalse(f.onSelection(it, it)) }
        assertEquals("rapidez", f.before(20))
        assertEquals(0, app.questions)
    }

    @Test fun batchEditsConfirmOnlyTheLastPosition() {
        val app = App("nao")
        val f = open(app)
        f.edit(3, "não ")
        assertFalse(f.onSelection(app.cursor, app.cursor))
        assertFalse(f.checkUnconfirmed(Long.MAX_VALUE))
    }

    @Test fun tapElsewhereReadsTheRealText() {
        val app = App("uma frase inteira")
        val f = open(app)
        f.commit("!")
        app.cursor = 3
        assertTrue(f.onSelection(3, 3))
        assertEquals("uma", f.before(20))
        assertEquals(1, app.questions)
    }

    @Test fun refusedTextIsNoticed() {
        val app = App("1234", limit = 4)
        val f = open(app)
        f.commit("5")
        assertTrue(f.checkUnconfirmed(Long.MAX_VALUE))
        assertEquals("1234", f.before(10))
    }

    @Test fun privateFieldsAreNotRemembered() {
        val app = App("segredo")
        val f = Field(clock = { 0 }) { app.ic }.apply { remember = false; start(7, 7) }
        f.commit("1")
        assertEquals("o1", f.before(2))
        assertEquals(1, app.questions)
    }
}
