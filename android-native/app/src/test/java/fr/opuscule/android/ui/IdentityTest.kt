package fr.opuscule.android.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.platform.ViewRootForTest
import fr.opuscule.android.Feel
import fr.opuscule.android.Cue
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import fr.opuscule.android.AppState
import fr.opuscule.android.data.ApiClient
import fr.opuscule.android.data.User
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the main screens with canned answers: nothing here reaches a server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdentityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun answer(path: String): String = when {
        path == "/api/files" -> """[
            {"id":"d","name":"Philosophie","type":"folder","children":[]},
            {"id":"n","name":"Kant.md","type":"file","kind":null},
            {"id":"c","name":"Cours du mardi.json","type":"file","kind":"notebook"},
            {"id":"g","name":"Les Lumières.md","type":"file","kind":"graph"},
            {"id":"q","name":"Quiz Kant.json","type":"file","kind":"questionnaire"},
            {"id":"w","name":"Vocabulaire.json","type":"file","kind":"definitions"},
            {"id":"a","name":"Encyclopédistes.json","type":"file","kind":"actor-network"},
            {"id":"x","name":"Budget.xlsx","type":"file","kind":"spreadsheet"}]"""
        path == "/api/files/n" -> org.json.JSONObject().put("id", "n").put("name", "Kant.md").put("type", "file").put("content_version", 1)
            .put("content", "# Critique de la raison pure\n\nToute notre connaissance commence avec l’**expérience**, *mais* n’en dérive pas toute.\n\n## Les formes a priori\n\n- l’espace\n- le temps\n\n> Des pensées sans contenu sont vides.\n\n### Vocabulaire\n\nVoir [[Hume]].").toString()
        path.contains("journal") || path.contains("articles") || path.contains("posts") -> """[
            {"id":"1","title":"Penser par soi-même","excerpt":"Ce que Kant demande vraiment à son lecteur.","author_username":"Lina","published_on":"2026-12-20","like_count":4,"comment_count":2},
            {"id":"2","title":"La causalité chez Hume","excerpt":"Une habitude plutôt qu’une loi.","author_username":"Marc","published_on":"2026-12-18","read_by_me":true}]"""
        path.contains("ideas") -> """[{"id":"i","content":"Comparer Kant et Hume sur la causalité","created_at":"2026-12-20T10:00:00Z"}]"""
        path.contains("review") -> """{"questions":[]}"""
        else -> "[]"
    }

    private fun state(): AppState {
        val state = AppState(compose.activity.application)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer(chain.request().url.encodedPath).toResponseBody("application/json".toMediaType())).build()
        }.build()
        ApiClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(state.api, http)
        AppState::class.java.getDeclaredField("token").apply { isAccessible = true }.set(state, "test")
        @Suppress("UNCHECKED_CAST")
        (AppState::class.java.getDeclaredField("user\$delegate").apply { isAccessible = true }.get(state) as MutableState<User?>).value = User("u", "hamza")
        return state
    }

    private fun shot(name: String, view: View = compose.activity.window.decorView) {
        repeat(6) { Thread.sleep(60); compose.waitForIdle() }
        compose.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("build/identity-shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun phone(theme: String) {
        compose.setContent { OpusculeTheme(themeMode = theme) { OpusculeApp(state()) } }
        shot("phone-$theme-1today")
        compose.onNode(tab("Lire")).performClick()
        shot("phone-$theme-2articles")
        compose.onNodeWithText("Mes notes").performClick()
        shot("phone-$theme-3files")
        compose.onNodeWithText("Kant").performClick()
        shot("phone-$theme-4note")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNode(tab("Réviser")).performClick()
        shot("phone-$theme-5review")
        if (compose.onAllNodes(tab("Plus")).fetchSemanticsNodes().isEmpty()) compose.onNodeWithContentDescription("Retour").performClick()
        compose.waitForIdle()
        compose.onNode(tab("Plus")).performClick()
        shot("phone-$theme-6more")
        compose.onNodeWithContentDescription("Capturer").performClick()
        shot("phone-$theme-7capture")
    }

    private fun tablet(theme: String) {
        compose.setContent { OpusculeTheme(themeMode = theme) { OpusculeApp(state()) } }
        shot("tablet-$theme-1home")
        compose.onNodeWithText("Kant").performClick()
        shot("tablet-$theme-2note")
        compose.onNodeWithContentDescription("Réduire la barre latérale").performClick()
        compose.onNodeWithContentDescription("Organiser").performClick()
        shot("tablet-$theme-3organize")
        compose.onNodeWithContentDescription("Déployer la barre latérale").performClick()
        compose.onNodeWithText("Créer").performClick()
        compose.onNodeWithText("Note Markdown").assertExists()
        compose.onNodeWithText("Dossier").assertExists()
    }

    @Test @Config(qualifiers = "w393dp-h852dp-xhdpi") fun phoneLight() = phone("light")
    @Test @Config(qualifiers = "w393dp-h852dp-xhdpi") fun phoneDark() = phone("dark")
    @Test @Config(qualifiers = "w1280dp-h800dp-hdpi") fun tabletLight() = tablet("light")
    @Test @Config(qualifiers = "w1280dp-h800dp-hdpi") fun tabletDark() = tablet("dark")

    @Test @Config(qualifiers = "w393dp-h852dp-xhdpi") fun auth() {
        compose.setContent { OpusculeTheme(themeMode = "light") { AuthScreen(AppState(compose.activity.application)) } }
        shot("phone-light-0auth")
    }

    @Test @Config(qualifiers = "w393dp-h852dp-xhdpi") fun soundAndVibrationSettings() {
        Feel.updateSound(true)
        Feel.updateHaptic(true)
        compose.setContent { OpusculeTheme(themeMode = "light") { SettingsScreen(state()) {} } }
        compose.onNodeWithText("Apparence").performClick()
        compose.onNodeWithText("Sons").performScrollTo().performClick()
        assertFalse(Feel.sound)
        assertTrue(Feel.haptic)
        compose.onNodeWithText("Vibrations").performScrollTo().performClick()
        assertFalse(Feel.haptic)
        Feel.last = null
        compose.onNodeWithText("Sons").performClick()
        assertTrue("activer fait entendre un exemple", Feel.sound && Feel.last == Cue.DONE)
        // La feuille de réglages a sa propre fenêtre.
        val sheet = (compose.onNodeWithText("Sons").fetchSemanticsNode().root as ViewRootForTest).view
        shot("phone-light-8sounds", sheet)
        Feel.updateHaptic(true)
    }
}
