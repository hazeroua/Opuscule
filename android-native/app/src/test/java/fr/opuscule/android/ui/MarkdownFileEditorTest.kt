package fr.opuscule.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class MarkdownFileEditorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun firstTapAfterScrollingEditsTheVisiblePartOfTheNote() {
        val content = (1..180).joinToString("\n") { "Ligne $it du document de test." }
        val file = FileDetail("note", null, "Note.md", "file", content, 1, true, false)
        val state = AppState(compose.activity.application)
        compose.setContent {
            OpusculeTheme(themeMode = "light") {
                MarkdownFileEditor(state, file, {}, null, false, {}, {})
            }
        }
        compose.onNodeWithText("Éditer").performClick()
        val editor = compose.onNode(hasSetTextAction())
        repeat(2) {
            editor.performTouchInput { swipeUp(startY = height * .8f, endY = height * .2f, durationMillis = 460) }
        }
        editor.performTouchInput { click(Offset(width * .2f, height * .55f)) }
        editor.assertIsFocused()
        val caret = editor.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end
        assertTrue("Le curseur doit se trouver dans le texte défilé ($caret)", caret > content.indexOf("Ligne 40"))
        editor.performTextInput("MARQUEUR")
        val edited = editor.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertTrue(edited == content.substring(0, caret) + "MARQUEUR" + content.substring(caret))
    }
}
