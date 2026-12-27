package fr.opuscule.android.ui

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NotebookTextTest {
    private fun editor(html: String = "") = NotebookTextEditor(RuntimeEnvironment.getApplication()).apply {
        load(html)
        setSelection(length())
    }
    private fun NotebookTextEditor.type(value: String) = text.replace(selectionStart, selectionEnd, value)

    @Test fun boldChosenBeforeTypingAppliesToNextCharactersOnly() {
        val editor = editor("<p>avant </p>".replace(" <", "&nbsp;<"))
        editor.toggleBold()
        assertTrue(editor.state().style.bold)
        editor.type("gr"); editor.type("as")
        editor.toggleBold()
        editor.type(" fin")
        assertEquals("<p>avant <b>gras</b> fin</p>", editor.html().replace("&nbsp;", " "))
    }

    @Test fun ctrlShortcutsSetTypingStyle() {
        val editor = editor()
        fun ctrl(code: Int) = editor.onKeyShortcut(code, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, KeyEvent.META_CTRL_ON))
        assertTrue(ctrl(KeyEvent.KEYCODE_B)); editor.type("a")
        assertTrue(ctrl(KeyEvent.KEYCODE_I)); editor.type("b")
        assertTrue(ctrl(KeyEvent.KEYCODE_B)); editor.type("c")
        assertEquals("<p><b>a</b><b><i>b</i></b><i>c</i></p>", editor.html())
    }

    @Test fun boldInsideTheWordBeingComposedKeepsItsFirstLetters() {
        val editor = editor()
        val keyboard = editor.onCreateInputConnection(EditorInfo())!!
        keyboard.setComposingText("bon", 1)
        editor.toggleBold()
        keyboard.setComposingText("bonj", 1)
        keyboard.setComposingText("bonjour", 1)
        keyboard.commitText("bonjour ", 1)
        assertEquals("<p>bon<b>jour&nbsp;</b></p>", editor.html())
    }

    @Test fun familySizeAndColorApplyToTyping() {
        val editor = editor()
        editor.applyStyle { it.copy(family = "serif", size = 32, color = 0xffbd3651.toInt()) }
        editor.type("Titre\nsuite")
        val html = editor.html()
        assertEquals("<p><span style=\"font-family:serif;font-size:32px;color:#bd3651\">Titre</span></p>" +
            "<p><span style=\"font-family:serif;font-size:32px;color:#bd3651\">suite</span></p>", html)
        assertEquals(html, editor(html).html())
    }

    @Test fun selectionTogglesBothWaysAndMovingTheCaretAdoptsItsStyle() {
        val editor = editor("<p>un <b>deux</b> trois</p>")
        editor.setSelection(5)
        assertTrue(editor.state().style.bold)
        editor.setSelection(1)
        assertFalse(editor.state().style.bold)
        editor.setSelection(0, editor.length())
        assertFalse(editor.state().style.bold)
        editor.toggleBold()
        assertEquals("<p><b>un deux trois</b></p>", editor.html())
        editor.toggleBold()
        assertEquals("<p>un deux trois</p>", editor.html())
    }

    @Test fun listsContinueAndEndOnAnEmptyItem() {
        val editor = editor()
        editor.toggleBullets()
        editor.type("a"); editor.type("\n"); editor.type("b"); editor.type("\n"); editor.type("\n"); editor.type("c")
        assertEquals("<ul><li>a</li><li>b</li></ul><p>c</p>", editor.html())
        assertEquals(editor.html(), editor(editor.html()).html())
    }

    @Test fun readsWhatTheWebEditorWrites() {
        val html = "bonjour<div><b>gras</b> &amp; <font face=\"monospace\" size=\"5\">code</font></div><div><br></div><div style=\"text-align: center;\">fin</div>"
        assertEquals("<p>bonjour</p><p><b>gras</b> &amp; <span style=\"font-family:monospace;font-size:24px\">code</span></p>" +
            "<p><br></p><p style=\"text-align:center\">fin</p>", editor(html).html())
    }
}
