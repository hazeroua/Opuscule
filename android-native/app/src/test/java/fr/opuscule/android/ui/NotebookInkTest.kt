package fr.opuscule.android.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import fr.opuscule.android.data.editBookPage
import fr.opuscule.android.data.objects
import fr.opuscule.android.data.parseNotebook
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotebookInkTest {
    private fun wave(row: Int, count: Int = 80) = NotebookPenStroke("pen", "#25232d", 8, 1f,
        List(count) { InkPoint(Offset(60f + it * 9f, 100f + row * 6f + sin(it / 6f) * 60f), .3f + .4f * it / count) })

    @Test fun oldPageTextBecomesAZoneAndEmptyTextDisappears() {
        val book = parseNotebook("""{"philoweek_type":"notebook","version":2,"pages":[
            {"id":"a","html":"<p>Mon texte</p>"},{"id":"b","html":"<p><br></p>"},
            {"id":"c","html":"x","textBoxes":[{"id":"z","x":1,"y":2,"width":300,"html":"y"}]}]}""")!!
        val (a, b, c) = book.getJSONArray("pages").objects()
        val zone = a.getJSONArray("textBoxes").getJSONObject(0)
        assertEquals("<p>Mon texte</p>", zone.getString("html"))
        assertEquals("", a.getString("html"))
        assertEquals(0, b.getJSONArray("textBoxes").length())
        assertEquals(listOf("c-body", "z"), c.getJSONArray("textBoxes").objects().map { it.getString("id") })
        assertEquals(book.toString(), parseNotebook(book.toString()).toString())
    }

    @Test fun editingAPageSharesEverythingElse() {
        val book = parseNotebook("""{"philoweek_type":"notebook","version":2,"pages":[
            {"id":"a","textBoxes":[{"id":"z","x":1,"y":2,"width":300,"html":"y"}]},{"id":"b"}]}""")!!
        val before = book.toString()
        val next = book.editBookPage("a") { it.getJSONArray("textBoxes").getJSONObject(0).put("width", 500) }
        assertEquals(before, book.toString())
        val old = book.getJSONArray("pages").objects()
        val new = next.getJSONArray("pages").objects()
        assertSame(old[1], new[1])
        assertSame(old[0].getJSONArray("strokes"), new[0].getJSONArray("strokes"))
        assertEquals(500, new[0].getJSONArray("textBoxes").getJSONObject(0).getInt("width"))
    }

    @Test fun strokesAreAddedAndErased() {
        val one = applyInk(JSONArray(), wave(0), "1")!!
        val two = applyInk(one, wave(80), "2")!!
        assertSame(one.getJSONObject(0), two.getJSONObject(0))
        val eraser = NotebookPenStroke("eraser", "#000000", 4, .2f, listOf(wave(0).points[40]))
        assertEquals(listOf("2"), applyInk(two, eraser, "x")!!.objects().map { it.getString("id") })
        assertNull(applyInk(two, eraser.copy(points = listOf(InkPoint(Offset(900f, 1200f), .5f))), "x"))
    }

    /** A surface placed under the window punches a hole in the sheet, which shows as a black screen. */
    @Test fun instantInkSurfaceLeavesTheSheetVisible() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val surface = inkSurface(activity)
        val root = FrameLayout(activity).apply { setBackgroundColor(Color.WHITE); addView(surface) }
        activity.setContentView(root)
        shadowOf(Looper.getMainLooper()).idle()
        // Robolectric creates no real surface: do what SurfaceView.updateSurface does once it has one.
        fun field(name: String) = SurfaceView::class.java.getDeclaredField(name).apply { isAccessible = true }
        field("mSubLayer").setInt(surface, field("mRequestedSubLayer").getInt(surface))
        field("mDrawFinished").setBoolean(surface, true)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        assertEquals(Color.WHITE, bitmap.getPixel(root.width / 2, root.height / 2))
    }

    /** The live trace is replaced by the saved one: any difference would be seen as a jump. */
    @Test fun instantInkLooksLikeSavedInk() {
        val stroke = wave(20)
        fun picture(draw: (Canvas) -> Unit): IntArray {
            val bitmap = Bitmap.createBitmap(900, 420, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { drawColor(Color.WHITE); draw(this) }
            return IntArray(900 * 420).also { bitmap.getPixels(it, 0, 900, 0, 0, 900, 420) }
        }
        val saved = picture { InkShape("pen", stroke.points, inkColor(stroke.color), 8f, 1f).draw(it) }
        val live = picture { canvas ->
            var sent = 0
            while (sent < stroke.points.size) {
                val context = minOf(2, sent)
                val to = minOf(sent + 3, stroke.points.size)
                val part = stroke.points.subList(sent - context, to)
                InkBatch(part.flatMap { listOf(it.position.x, it.position.y, pressureRadius(8f, it.pressure)) }.toFloatArray(), context, inkColor(stroke.color)).draw(canvas)
                sent = to
            }
        }
        val inked = saved.count { Color.red(it) < 128 }
        val different = saved.indices.count { kotlin.math.abs(Color.red(saved[it]) - Color.red(live[it])) > 128 }
        assertTrue("$inked", inked > 3000)
        assertTrue("$different / $inked", different < inked * .03)
    }

    /** A full notebook with photos used to be serialized and parsed again after each stroke. */
    @Test fun writingStaysFastInAFullNotebook() {
        var strokes = JSONArray()
        repeat(1500) { strokes = applyInk(strokes, wave(it % 150), "$it")!! }
        val photo = JSONObject().put("id", "p").put("src", "data:image/jpeg;base64," + "A".repeat(4_000_000)).put("width", 500)
        var book = parseNotebook("""{"philoweek_type":"notebook","version":2,"pages":[{"id":"a"}]}""")!!
            .editBookPage("a") { it.put("strokes", strokes).put("photos", JSONArray().put(photo)) }
        fun commit(id: String) {
            val current = book.getJSONArray("pages").getJSONObject(0).getJSONArray("strokes")
            val next = applyInk(current, wave(3), id)!!
            book = book.editBookPage("a") { it.put("strokes", next) }
            next.objects().forEach(::inkShape)
        }
        commit("warm")
        val times = List(15) { n -> System.nanoTime().let { commit("n$n"); (System.nanoTime() - it) / 1e6 } }.sorted()
        val before = System.nanoTime().let { JSONObject(book.toString()); (System.nanoTime() - it) / 1e6 }
        println("Trait validé en ${times[7]} ms ; ancienne copie du carnet : $before ms")
        assertTrue("$times", times[7] < 8)
    }

    @Test fun zonesResizeWithinThePage() {
        val zone = Rect(100f, 100f, 400f, 200f)
        assertEquals(Rect(100f, 100f, 500f, 260f), resizeZone(zone, 1, true, Offset(100f, 60f), 1000f))
        assertEquals(Rect(50f, 100f, 400f, 200f), resizeZone(zone, -1, false, Offset(-50f, 60f), 1000f))
        assertEquals(Rect(100f, 100f, 1000f, 200f), resizeZone(zone, 1, false, Offset(9000f, 0f), 1000f))
        assertEquals(Rect(100f, 100f, 180f, 140f), resizeZone(zone, 1, true, Offset(-900f, -900f), 1000f))
    }
}
