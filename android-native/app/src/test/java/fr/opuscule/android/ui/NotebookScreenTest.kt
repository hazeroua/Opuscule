package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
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
        compose.onNodeWithContentDescription("Annuler").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Dessiner au doigt").performClick()
        repeat(2) { row ->
            compose.onRoot().performTouchInput { swipe(Offset(700f, 500f + row * 300), Offset(1500f, 700f + row * 300), 200) }
            compose.waitForIdle()
        }
        shot("encre")
        repeat(2) { compose.onNodeWithContentDescription("Annuler").assertIsEnabled().performClick() }
        compose.onNodeWithContentDescription("Annuler").assertIsNotEnabled()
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

    /** A pen, with the buttons held on it, as the activity receives it. */
    private fun pen(from: Offset, to: Offset, buttons: Int = 0) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Offset, step: Int) = compose.runOnUiThread {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = .6f })
            val event = MotionEvent.obtain(start, start + step * 16L, action, 1, properties, coordinates, 0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            PenButtons.active!!.sync(event)
            compose.activity.window.decorView.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from, 0)
        for (step in 1..12) send(MotionEvent.ACTION_MOVE, from + (to - from) * (step / 12f), step)
        send(MotionEvent.ACTION_UP, to, 40)
        compose.waitForIdle()
    }
    private var clock = 0L
    private fun button(down: Boolean, code: Int) = compose.runOnUiThread {
        clock += 200
        PenButtons.active!!.key(KeyEvent(clock, clock, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0))
    }

    @Test fun penButtonsBorrowAToolWhileHeldAndKeepItWhenClicked() {
        open("""{"id":"a"},{"id":"b"}""")
        pen(Offset(700f, 500f), Offset(1500f, 700f))
        pen(Offset(700f, 800f), Offset(1500f, 800f), MotionEvent.BUTTON_STYLUS_PRIMARY)
        shot("stylet")
        compose.onNodeWithText("Stylo ▾").assertExists()
        // The upper button erases what it crosses: three changes to undo.
        pen(Offset(1000f, 400f), Offset(1000f, 700f), MotionEvent.BUTTON_STYLUS_SECONDARY)
        compose.onNodeWithText("Stylo ▾").assertExists()
        shot("stylet-gomme")
        repeat(3) { compose.onNodeWithContentDescription("Annuler").assertIsEnabled().performClick() }
        compose.onNodeWithContentDescription("Annuler").assertIsNotEnabled()

        // Squeezing a Focus Pen Pro without writing.
        repeat(2) { round ->
            button(true, KeyEvent.KEYCODE_BUTTON_7); button(false, KeyEvent.KEYCODE_BUTTON_7)
            compose.waitForIdle()
            compose.onNodeWithText(if (round == 0) "Gomme ▾" else "Stylo ▾").assertExists()
        }
        button(true, KeyEvent.KEYCODE_BUTTON_10); button(false, KeyEvent.KEYCODE_BUTTON_10)
        compose.waitForIdle()
        compose.onNodeWithText("2 / 2").assertExists()

        // An unknown signal is learnt from the settings, then does what was chosen.
        compose.onNodeWithContentDescription("Gestes du stylet").performScrollTo().performClick()
        compose.waitForIdle()
        button(true, KeyEvent.KEYCODE_PAGE_UP); button(false, KeyEvent.KEYCODE_PAGE_UP)
        compose.waitForIdle()
        shot("stylet-reglages")
        compose.onNodeWithText("Signal reçu : Touche", substring = true).assertExists()
        compose.runOnUiThread { PenButtons.active!!.assign("key:92", "previous") }
        compose.onNodeWithText("Fermer").performClick()
        compose.waitForIdle()
        button(true, KeyEvent.KEYCODE_PAGE_UP)
        compose.waitForIdle()
        compose.onNodeWithText("1 / 2").assertExists()
    }

    private fun ctrl(code: Int, shift: Boolean = false) {
        compose.runOnUiThread {
            clock += 200
            val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            assertTrue(PenButtons.active!!.shortcut(KeyEvent(clock, clock, KeyEvent.ACTION_DOWN, code, 0, meta)))
        }
        compose.waitForIdle()
    }

    @Test fun ctrlZGoesBackThroughStrokesTextAndZones() {
        open("""{"id":"a","textBoxes":[{"id":"t","x":100,"y":100,"width":600,"html":"<p>Début</p>"}]}""")
        pen(Offset(700f, 900f), Offset(1500f, 900f))
        compose.onNodeWithContentDescription("Clavier").performClick()
        compose.waitForIdle()
        val editor = editors().single()
        compose.runOnUiThread { editor.requestFocusFromTouch(); editor.setSelection(editor.length()) }
        " un deux".forEach { letter -> compose.runOnUiThread { editor.text.insert(editor.selectionStart, letter.toString()) }; compose.waitForIdle() }
        compose.runOnUiThread { editor.setSelection(0, 5); editor.toggleBold() }
        compose.waitForIdle()
        assertEquals("<p><b>Début</b> un deux</p>", editor.html())
        // Formatting alone, then word by word.
        ctrl(KeyEvent.KEYCODE_Z); assertEquals("<p>Début un deux</p>", editor.html())
        ctrl(KeyEvent.KEYCODE_Z); assertEquals("<p>Début un</p>", editor.html())
        assertEquals(editor.length(), editor.selectionStart)
        ctrl(KeyEvent.KEYCODE_Z); assertEquals("<p>Début</p>", editor.html())
        ctrl(KeyEvent.KEYCODE_Y); assertEquals("<p>Début un</p>", editor.html())
        ctrl(KeyEvent.KEYCODE_Z, shift = true); assertEquals("<p>Début un deux</p>", editor.html())
        repeat(3) { ctrl(KeyEvent.KEYCODE_Z) } // two words, then the stroke
        compose.onNodeWithContentDescription("Annuler").assertIsNotEnabled()
        // Typing after going back forgets what could be redone.
        compose.runOnUiThread { editor.text.insert(editor.length(), "!") }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Rétablir").assertIsNotEnabled()
        assertEquals("<p>Début!</p>", editor.html())

        compose.onNodeWithText("+ Zone de texte").performClick()
        compose.onNodeWithContentDescription("Dessiner la zone de texte").performTouchInput { swipe(Offset(300f, 700f), Offset(900f, 900f), 300) }
        compose.waitForIdle()
        assertEquals(2, editors().size)
        ctrl(KeyEvent.KEYCODE_Z); assertEquals(1, editors().size)
        ctrl(KeyEvent.KEYCODE_Y); assertEquals(2, editors().size)
    }

    @Test fun theTabletSettingThatKeepsTheSqueezeIsExplained() {
        android.provider.Settings.System.putInt(compose.activity.contentResolver, "stylus_pinch_status", 5)
        open("""{"id":"a"}""")
        compose.onNodeWithContentDescription("Gestes du stylet").performScrollTo().performClick()
        compose.runOnUiThread { PenButtons.active!!.xiaomi = true }
        compose.waitForIdle()
        shot("stylet-hyperos")
        // This pen has no button, only gestures.
        compose.onNodeWithText("Bouton du bas").assertDoesNotExist()
        compose.onNodeWithText("Pincer le stylet").assertExists()
        compose.onNodeWithText("Ouvrir les réglages du stylet").assertExists()
        // Back from the settings with another action, the same as the double tap.
        compose.runOnUiThread { PenButtons.active!!.run { pinchSetting = 3; doubleTapSetting = 3 } }
        compose.onNodeWithText("Ouvrir les réglages du stylet").assertDoesNotExist()
        compose.onNodeWithText("Le réglage de la tablette est bon", substring = true).assertExists()
        compose.onNodeWithText("Même action que le pincement", substring = true).assertExists()
        compose.runOnUiThread { PenButtons.active!!.doubleTapSetting = 1 }
        button(true, KeyEvent.KEYCODE_BUTTON_7); button(false, KeyEvent.KEYCODE_BUTTON_7)
        compose.waitForIdle()
        shot("stylet-recu")
        compose.onNodeWithText("Signal reçu : Pincer le stylet").assertExists()
        compose.onNodeWithText("Le réglage de la tablette est bon", substring = true).assertDoesNotExist()
        // Once received, a tablet that does not tell its setting is no longer suspected.
        compose.runOnUiThread { PenButtons.active!!.pinchSetting = null }
        compose.onNodeWithText("Ouvrir les réglages du stylet").assertDoesNotExist()
    }

    @Test fun penMovesTheSheetInKeyboardMode() {
        open("""{"id":"a","height":3000,"textBoxes":[{"id":"t","x":100,"y":100,"width":800,"height":900,"html":"<p>Texte</p>"}]}""")
        compose.onNodeWithContentDescription("Clavier").performClick()
        compose.waitForIdle()
        // Starting on the text itself.
        pen(Offset(1200f, 1100f), Offset(1200f, 500f))
        val moved = navigation.cameras["f" to "a"]!!.center.y
        assertTrue("déplacé $moved", moved > 300f)
        assertTrue(!editors().single().hasFocus())
        pen(Offset(1200f, 700f), Offset(1200f, 700f))
        assertTrue(editors().single().hasFocus())
    }
}
