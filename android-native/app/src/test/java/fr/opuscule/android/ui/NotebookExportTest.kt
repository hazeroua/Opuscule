package fr.opuscule.android.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Binder
import android.os.Parcel
import android.util.Base64
import fr.opuscule.android.data.objects
import fr.opuscule.android.data.parseNotebook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotebookExportTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun photo(): String {
        val bitmap = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(68, 170, 119)) }
        return "data:image/png;base64," + Base64.encodeToString(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray(), Base64.NO_WRAP)
    }
    private fun render(book: org.json.JSONObject, index: Int, name: String): Bitmap {
        val page = book.getJSONArray("pages").getJSONObject(index)
        val drawing = NotebookPageDrawing(context, page, book.getJSONObject("paper"), decodeNotebookPhotos(page))
        val bitmap = Bitmap.createBitmap(drawing.width.toInt(), drawing.height.toInt(), Bitmap.Config.ARGB_8888)
        drawing.draw(Canvas(bitmap))
        File("build/notebook-shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return bitmap
    }

    @Test fun aNoteBecomesPagesReadyToExport() {
        val note = "---\ntitle: Kant\n---\n# Critique de la raison pure\n\nUn **gras**, *italique*, `code` et [[Hume|un lien]].\n\n- alpha\n- beta\n  1. un\n  2. deux\n\n" +
            "> citation\n\n- [x] fait\n\n| Terme | Sens |\n|---|---|\n| a priori | avant |\n\n![carré](${photo()})\n\nsuite\n\n" +
            (1..30).joinToString("\n\n") { "## Partie $it\n\n" + "Lorem ipsum dolor sit amet, consectetur adipiscing elit. ".repeat(6) }
        val book = notebookFromMarkdown(context, "Kant", note)
        val pages = book.getJSONArray("pages").objects()
        assertTrue("${pages.size} pages", pages.size in 5..8)
        assertEquals(1, pages.sumOf { it.getJSONArray("photos").length() })
        assertNotNull(book.toString().replace(Regex("base64,[^\"]*"), "").take(600), parseNotebook(book.toString()))
        pages.forEach { page ->
            // Titles never end a page, and nothing overflows it.
            val html = page.getJSONArray("textBoxes").objects().last().getString("html")
            assertFalse(html.takeLast(200), Regex("</h[1-3]>$").containsMatchIn(html))
            assertEquals(1300f, NotebookPageDrawing(context, page, book.getJSONObject("paper"), emptyMap()).height)
        }
        val first = render(book, 0, "pdf-note")
        render(book, 1, "pdf-note-2")
        val image = pages[0].getJSONArray("photos").getJSONObject(0)
        assertEquals(Color.rgb(68, 170, 119), first.getPixel(image.getInt("x") + 50, image.getInt("y") + 50))
    }

    @Test fun aNoteCanBecomeOneLongColouredSheet() {
        val note = "# Un\n\n## Deux\n\n### Trois\n\nDu `code`\n\n> cité\n\n- a\n- b\n\n" + (1..30).joinToString("\n\n") { "## Partie $it\n\n" + "Lorem ipsum dolor sit amet. ".repeat(12) }
        val book = notebookFromMarkdown(context, "Kant", note, continuous = true)
        val page = book.getJSONArray("pages").objects().single()
        assertEquals("continuous", book.getJSONObject("paper").getString("layout"))
        assertTrue(page.getString("id"), page.getInt("height") > 3000)
        val html = page.getJSONArray("textBoxes").objects().single().getString("html")
        listOf("<h1><span style=\"color:#6041ac\">Un", "<h2><span style=\"color:#255aa8\">Deux", "<h3><span style=\"color:#8c500b\">Trois").forEach { assertTrue(it, it in html) }
        assertNotNull(parseNotebook(book.toString()))
        assertEquals(page.getInt("height"), render(book, 0, "pdf-continu").height)
    }

    @Test fun aPageIsDrawnWithItsPaperTextAndInk() {
        val points = (0..40).joinToString(",") { """{"x":${100 + it * 18},"y":${900 + (Math.sin(it / 4.0) * 80).toInt()},"p":${.3 + it / 80.0}}""" }
        val book = parseNotebook("""{"philoweek_type":"notebook","version":2,"title":"E","paper":{"kind":"grid","color":"#fff4d9","spacing":28},"pages":[{"id":"a","height":2000,
            "textBoxes":[{"id":"t","x":80,"y":80,"width":700,"html":"<p style=\"text-align:center\">Un texte <b>gras</b></p><ol><li>un</li><li>deux</li></ol>"}],
            "strokes":[{"id":"s","tool":"pen","color":"#7248bc","width":6,"points":[$points]},{"id":"h","tool":"highlighter","color":"#ffd334","width":30,"opacity":0.33,"points":[{"x":100,"y":120},{"x":500,"y":125}]}]}]}""")!!
        val page = render(book, 0, "pdf-page")
        assertEquals(2000, page.height)
        assertEquals(inkColor("#fff4d9"), page.getPixel(995, 1995))
        assertEquals(inkColor("#7248bc"), page.getPixel(100, 900))
        assertTrue((90 until 700).any { x -> (80 until 110).any { y -> Color.luminance(page.getPixel(x, y)) < .1f } })
    }

    @Test fun hyperOsPenServiceIsAskedForItsGestures() {
        val calls = mutableListOf<String>()
        val engine = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                data.enforceInterface("com.xiaomi.touchservice.pencilengine.IPencilEngine")
                calls += when (code) {
                    1 -> "register ${data.readStrongBinder().interfaceDescriptor}"
                    3 -> "feature ${data.readInt()} ${data.readInt()}"
                    else -> "call $code"
                }
                reply!!.writeNoException()
                if (code == 3) reply.writeInt(0)
                return true
            }
        }
        shadowOf(context).setComponentNameAndServiceForBindService(
            ComponentName("com.xiaomi.touchservice", "com.xiaomi.touchservice.pencilengine.PencilEngineManagerService"), engine)
        var connected = false
        val pen = XiaomiPen(context) { connected = it }
        pen.start()
        ShadowLooper.idleMainLooper()
        assertTrue(connected)
        pen.stop()
        assertFalse(connected)
        assertEquals(listOf("register com.xiaomi.touchservice.pencilengine.IPencilEngineCallback", "feature 2 1", "feature 2 0"), calls)
    }
}
