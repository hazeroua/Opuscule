package fr.opuscule.android.ui

import android.view.inputmethod.EditorInfo
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NotebookMarkdownTest {
    // Shared with the web client, so both apps convert a note identically.
    private val cases = JSONArray(File("../../client/src/utils/notebookMarkdown.fixture.json").readText()).let { all ->
        (0 until all.length()).map { all.getJSONObject(it) }.map { it.getString("markdown") to it.getString("html") }
    }
    private fun editor(html: String = "") = NotebookTextEditor(RuntimeEnvironment.getApplication()).apply { load(html); setSelection(length()) }

    @Test fun convertsLikeTheWeb() = cases.forEach { (markdown, html) -> assertEquals(html, markdownToZoneHtml(markdown)) }

    @Test fun keepsTheColoursOfThePreviewLikeTheWeb() {
        val colored = JSONArray(File("../../client/src/utils/notebookColors.fixture.json").readText())
        for (index in 0 until colored.length()) colored.getJSONObject(index).let {
            assertEquals(it.getString("html"), paragraphsToHtml(markdownItems(it.getString("markdown"), colors = true).filterIsInstance<MarkdownLine>()))
        }
    }

    @Test fun formattedNotesSurviveTheEditor() = cases.forEach { (_, html) ->
        val saved = editor(html).html()
        assertEquals(saved, editor(saved).html())
        fun simple(value: String) = value.replace("&nbsp;", " ").replace('\u00a0', ' ').replace(Regex("</?(b|i|u|s|span)\\b[^>]*>"), "")
        assertEquals(simple(html), simple(saved))
    }

    @Test fun markdownTypedByHandTakesEffect() {
        val editor = editor()
        val keyboard = editor.onCreateInputConnection(EditorInfo())!!
        "# Titre\nun **gras** puis *ital* et `code`\n- a\nb\n\n1. x\ny\n\n> cité\n\n[] tâche 3 * 4".forEach { keyboard.commitText(it.toString(), 1) }
        assertEquals("<h1>Titre</h1><p>un <b>gras</b> puis <i>ital</i> et <span style=\"font-family:monospace\">code</span></p>" +
            "<ul><li>a</li><li>b</li></ul><ol><li>x</li><li>y</li></ol><blockquote>cité</blockquote><p>☐ tâche 3 * 4</p>", editor.html())
    }

    @Test fun pastedMarkdownIsFormattedAndRawTextCanBeConverted() {
        val pasted = editor("<p>avant</p><p><br></p>")
        pasted.text.insert(pasted.length(), "## Idées\n\n- **a**\n- b")
        assertEquals("<p>avant</p><h2>Idées</h2><ul><li><b>a</b></li><li>b</li></ul>", pasted.html())
        val raw = editor("<p>**fort** et # rien</p>")
        raw.convertMarkdown()
        assertEquals("<p><b>fort</b> et # rien</p>", raw.html())
        val plain = editor()
        plain.text.insert(0, "Prix : 3\ntotal 4")
        assertEquals("<p>Prix : 3</p><p>total 4</p>", plain.html())
    }
}
