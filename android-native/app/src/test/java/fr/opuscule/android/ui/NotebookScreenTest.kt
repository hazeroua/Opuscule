package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.parseNotebook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class NotebookScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val navigation = NotebookNavigation()

    private fun open(pages: String) {
        val content = """{"philoweek_type":"notebook","version":2,"title":"Essai","paper":{"kind":"dots","color":"#ffffff","spacing":28},"pages":[$pages]}"""
        val file = FileDetail("f", null, "Essai.json", "file", content, 1, true, false)
        val state = AppState(compose.activity.application)
        compose.setContent { OpusculeTheme(themeMode = "light") { NotebookScreen(state, file, parseNotebook(content)!!, {}, navigation) } }
        compose.waitForIdle()
    }
    private fun editors(): List<NotebookTextEditor> {
        fun find(view: View): List<NotebookTextEditor> = when (view) {
            is NotebookTextEditor -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { find(view.getChildAt(it)) }
            else -> emptyList()
        }
        return find(compose.activity.window.decorView)
    }
    private fun shot(name: String) = compose.runOnUiThread {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/notebook-shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun zonesAreOnlyTheOnesInsertedAndCanBeResizedAndFormatted() {
        open("""{"id":"a"}""")
        compose.onNodeWithContentDescription("Clavier").performClick()
        compose.waitForIdle()
        assertEquals(0, editors().size)

        compose.onNodeWithText("+ Zone de texte").performClick()
        compose.onNodeWithContentDescription("Dessiner la zone de texte").performTouchInput {
            swipe(Offset(300f, 300f), Offset(900f, 560f), 300)
        }
        compose.waitForIdle()
        val editor = editors().single()
        assertEquals(600f, editor.width.toFloat(), 25f)
        assertEquals(260f, editor.height.toFloat(), 25f)

        compose.runOnUiThread { editor.requestFocusFromTouch() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Gras").performClick()
        compose.runOnUiThread { editor.text.insert(editor.selectionStart, "En gras") }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Gras").assertIsSelected().performClick()
        compose.runOnUiThread { editor.text.insert(editor.selectionStart, " puis normal") }
        compose.waitForIdle()
        assertEquals("<p><b>En gras</b> puis normal</p>", editor.html())

        // The handle must win over the one-finger scroll of the sheet.
        val (width, height) = editor.width to editor.height
        compose.onNodeWithContentDescription("Redimensionner en bas à droite").performTouchInput {
            down(center); repeat(10) { moveBy(Offset(20f, 10f)) }; up()
        }
        compose.waitForIdle()
        shot("zone")
        assertEquals(width + 200f, editor.width.toFloat(), 4f)
        assertEquals(height + 100f, editor.height.toFloat(), 4f)
    }

    @Test fun strokesLandUnderThePenAndCanBeUndone() {
        open("""{"id":"a"}""")
        compose.onNodeWithContentDescription("Annuler le trait").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Dessiner au doigt").performClick()
        repeat(2) { row ->
            compose.onRoot().performTouchInput { swipe(Offset(700f, 500f + row * 300), Offset(1500f, 700f + row * 300), 200) }
            compose.waitForIdle()
        }
        shot("encre")
        repeat(2) { compose.onNodeWithContentDescription("Annuler le trait").assertIsEnabled().performClick() }
        compose.onNodeWithContentDescription("Annuler le trait").assertIsNotEnabled()
    }

    @Test fun readingScrollsThroughAllPagesWithInertia() {
        open((1..6).joinToString(",") { """{"id":"p$it","textBoxes":[{"id":"t$it","x":100,"y":100,"width":600,"html":"<p><b>Page $it</b> et texte</p>"}]}""" })
        compose.onNodeWithContentDescription("Lecture").performClick()
        compose.waitForIdle()
        fun top() = navigation.cameras["f" to "lecture"]!!.center.y
        fun scroll(hold: Long): Float {
            val before = top()
            compose.onRoot().performTouchInput {
                down(Offset(1200f, 1300f)); repeat(12) { moveBy(Offset(0f, -50f), 12) }; advanceEventTime(hold); if (hold > 0) move(); up()
            }
            compose.waitForIdle()
            return top() - before
        }
        // The sheet follows the finger exactly, then keeps going only when it is thrown.
        val dragged = scroll(400)
        assertTrue("glissé $dragged", dragged in 250f..400f)
        val thrown = scroll(0)
        assertTrue("élan $thrown", thrown > dragged * 1.5f)
        shot("lecture")
        assertTrue(navigation.pages["f"]!! >= 1)
        repeat(12) { compose.onRoot().performTouchInput { swipe(Offset(1200f, 1300f), Offset(1200f, 500f), 120) }; compose.waitForIdle() }
        compose.onNodeWithText("6 / 6").assertExists()
        // Going back to editing stays on the page being read.
        compose.onNodeWithContentDescription("Stylet").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("6 / 6").assertExists()
        shot("retour")
    }
}
