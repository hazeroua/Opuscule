package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.Editable
import android.text.style.LeadingMarginSpan
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.parseNotebook
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class NotebookHugeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val navigation = NotebookNavigation()
    private var t = System.nanoTime()
    private fun lap(name: String) { println("LAP $name ${(System.nanoTime() - t) / 1_000_000} ms"); t = System.nanoTime() }
    private fun note(sections: Int) = (1..sections).joinToString("\n\n") { "## Partie $it\n\n" + "Lorem **ipsum** dolor sit amet, `code` et suite. ".repeat(14) + "\n\n- a\n- b" }

    private fun editor(html: String, stock: Boolean = false) = NotebookTextEditor(compose.activity).apply {
        if (stock) setEditableFactory(Editable.Factory())
        load(html)
        layoutParams = ViewGroup.LayoutParams(-1, -2)
        measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY), 0)
        layout(0, 0, measuredWidth, measuredHeight)
    }
    private fun html(sections: Int) = notebookFromMarkdown("Grand", note(sections) + "\n\n> cité\n\n1. un\n2. deux\n\nfin", continuous = true)
        .getJSONArray("pages").getJSONObject(0).getJSONArray("textBoxes").getJSONObject(0).getString("html")

    /** Shortcuts taken for long texts give what Android's own text and a full rewrite give. */
    @Test fun shortcutsForLongTextsChangeNothing() {
        val source = html(12)
        val editor = editor(source)
        assertEquals(source, editor.html())
        val stock = editor(source, stock = true)
        val random = java.util.Random(4)
        repeat(150) { step ->
            val at = random.nextInt(editor.length() - 40)
            val kind = random.nextInt(6)
            val length = 1 + random.nextInt(30)
            listOf(editor, stock).forEach {
                it.setSelection(at)
                when (kind) {
                    0 -> it.text.insert(at, "\n")
                    1 -> it.text.delete(at, at + length)
                    2 -> { it.setSelection(at, at + 30); it.toggleBold() }
                    3 -> { it.setSelection(at, at + 30); it.toggleBullets() }
                    4 -> it.text.replace(at, at + 5, "a\nb")
                    else -> it.text.insert(at, "x")
                }
            }
            val written = editor.html()
            assertEquals(notebookToHtml(editor.text, notebookFromHtml(written).paragraphs), written)
            fun lines(view: NotebookTextEditor) = (0..view.layout.lineCount).map { line -> view.layout.getLineStart(line) to view.layout.getLineTop(line) }
            if (lines(stock) != lines(editor)) { val i = lines(stock).indices.first { lines(stock)[it] != lines(editor).getOrNull(it) }
                error("étape $step kind $kind at $at len $length même=${stock.text.toString() == editor.text.toString()} ligne $i ${lines(stock).subList(maxOf(0, i - 2), i + 3)} ${lines(editor).subList(maxOf(0, i - 2), i + 3)} vis ${editor.text.substring(at - 20, at + 40)} total ${lines(stock).size}/${lines(editor).size} neuf ${lines(editor(written)).subList(maxOf(0, i - 2), i + 3)}") }
            fun margins(view: NotebookTextEditor) = view.text.getSpans(0, view.length(), LeadingMarginSpan::class.java)
                .map { Triple(view.text.getSpanStart(it), view.text.getSpanEnd(it), it.getLeadingMargin(true)) }.sortedBy { it.first }
            assertEquals("étape $step", margins(NotebookTextEditor(compose.activity).apply { setTextSize(0, editor.textSize); load(written) }), margins(editor))
        }
    }

    @Test fun typingInALongTextIsQuick() {
        val editor = editor(html(400))
        editor.setSelection(editor.length() / 2)
        repeat(5) { editor.text.insert(editor.selectionStart, "a") }
        t = System.nanoTime()
        repeat(20) { editor.text.insert(editor.selectionStart, "a") }
        val each = (System.nanoTime() - t) / 20_000_000; lap("20 letters")
        assertTrue("$each ms par lettre", each < 150) // several seconds before
    }

    @Test fun theHistoryOfAVeryLongTextIsShorter() {
        fun version(length: Int, seed: Int) = JSONObject().put("textBoxes", JSONArray().put(JSONObject().put("html", "$seed".padEnd(length, 'a'))))
        assertEquals(80, recentHistory((0..100).map { version(1000, it) }).size)
        val long = (0..100).map { version(1_000_000, it) }
        assertEquals(long.takeLast(5), recentHistory(long))
        assertEquals(1, recentHistory(listOf(version(7_000_000, 1))).size)
    }

    private fun draw(name: String? = null) = compose.runOnUiThread {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        name?.let { File("build/notebook-shots").apply { mkdirs() }.resolve("$it.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 90, out) } }
    }
    private fun camera() = navigation.cameras.values.first()
    private fun zoom(from: String, to: String) {
        compose.onNodeWithText("$from ▾").performClick(); compose.waitForIdle()
        compose.onNodeWithText(to).performClick(); compose.mainClock.advanceTimeBy(500); compose.waitForIdle()
    }

    /** The sheet of the crash: 180 000 units long, 330 000 pixels at 100 %, a million at 300 %. */
    @Test fun aSheetOfHundredsOfScreensOpensZoomsAndTakesAPhoto() {
        val book = notebookFromMarkdown("Grand", note(400), continuous = true)
        book.getJSONObject("paper").put("kind", "dots")
        val page = book.getJSONArray("pages").getJSONObject(0)
        val length = page.getInt("height")
        val photo = ByteArrayOutputStream().also { Bitmap.createBitmap(6000, 4500, Bitmap.Config.RGB_565).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
        assertTrue(decodePhoto(photo)!!.width <= 2048)
        listOf(300, length - 900).forEachIndexed { index, y ->
            page.getJSONArray("photos").put(JSONObject().put("id", "p$index").put("src", "data:image/jpeg;base64," + Base64.encodeToString(photo, Base64.NO_WRAP))
                .put("x", 300).put("y", y).put("width", 580).put("ratio", 4.0 / 3).put("layer", "belowText"))
        }
        val points = """[{"x":100,"y":400},{"x":900,"y":420}]"""
        page.put("strokes", JSONArray("""[{"id":"s","tool":"pen","color":"#2860b1","width":8,"points":$points}]"""))
        val content = book.toString()
        val file = FileDetail("f", null, "Grand.json", "file", content, 1, true, false)
        val state = AppState(compose.activity.application)
        t = System.nanoTime()
        compose.setContent { OpusculeTheme(themeMode = "light") { NotebookScreen(state, file, parseNotebook(content)!!, {}, navigation) } }
        compose.waitForIdle(); lap("open"); draw("grand-haut"); lap("draw")
        repeat(5) { compose.onRoot().performTouchInput { swipe(Offset(1200f, 1300f), Offset(1200f, 500f), 120) }; compose.waitForIdle() }; lap("5 swipes")
        draw(); lap("draw")
        zoom("100 %", "300 %"); lap("zoom"); draw("grand-300"); lap("draw")
        // Pushing against the right edge moves the sheet and never widens it.
        repeat(6) { compose.onRoot().performTouchInput { swipe(Offset(2300f, 900f), Offset(200f, 900f), 200) }; compose.waitForIdle() }
        compose.onNodeWithContentDescription("Annuler").assertExists()
        assertTrue("${camera().center}", camera().center.x < 1000f)
        draw(); lap("right edge")
        compose.runOnUiThread { val key = navigation.cameras.keys.first(); navigation.cameras[key] = NotebookCamera(1f, Offset(500f, length - 700f)) }
        compose.mainClock.advanceTimeBy(500); compose.waitForIdle(); lap("bottom")
        compose.onNodeWithContentDescription("Photo").performClick()
        Thread.sleep(600); compose.waitForIdle()
        // The one in sight, and the selected one far above.
        compose.onAllNodesWithContentDescription("Photo du carnet").assertCountEquals(2)
        draw("grand-bas"); lap("photo")
        compose.onNodeWithContentDescription("Lecture").performClick(); compose.waitForIdle(); draw(); lap("read")
    }
}
