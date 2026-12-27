package fr.opuscule.android.ui

import android.graphics.BitmapFactory
import android.util.Base64
import fr.opuscule.android.AppState
import fr.opuscule.android.data.ApiException
import fr.opuscule.android.data.FileCreationKind
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.newNotebook
import fr.opuscule.android.data.notebookPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val Left = 65f
private const val Top = 60f
private const val ZoneWidth = 870f
private const val Bottom = 1240f
/** The web may break a few more lines: what is placed here must hold there too. */
private const val WebLines = 1.5f / 1.3f
/** On a long sheet the same margin would add up to whole blank screens. */
private const val WebLinesContinuous = 1.03f
private val embeddedPhoto = Regex("^data:image/(jpeg|png|webp);base64,", RegexOption.IGNORE_CASE)

/** A whole Markdown note as a notebook: cut into pages, or on a single sheet as long as needed. */
internal fun notebookFromMarkdown(title: String, markdown: String, continuous: Boolean = false): JSONObject {
    class Photo(val src: String, val alt: String, val width: Int, val ratio: Double)
    val items: List<Any> = markdownItems(markdown, colors = true).map { item ->
        if (item !is MarkdownImage) return@map item
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (embeddedPhoto.containsMatchIn(item.src)) runCatching {
            val bytes = Base64.decode(item.src.substringAfter(','), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        }
        if (size.outWidth > 0) Photo(item.src, item.alt, size.outWidth, size.outWidth.toDouble() / size.outHeight)
        else MarkdownLine("<i>[${item.alt.ifEmpty { "image" }.replace(Regex("[&<>]"), "")}]</i>", NotebookParagraph())
    }
    val lines = items.filterIsInstance<MarkdownLine>()
    val layout = notebookLines(paragraphsToHtml(lines), (ZoneWidth * TextDetail).toInt(), NotebookTextSize.toFloat() * TextDetail)
    val tops = mutableListOf(0)
    layout.text.forEachIndexed { index, char -> if (char == '\n') tops.add(layout.getLineTop(layout.getLineForOffset(index + 1))) }
    tops.add(layout.height)
    fun heightOf(line: Int) = if (line + 1 < tops.size) (tops[line + 1] - tops[line]) * (if (continuous) WebLinesContinuous else WebLines) / TextDetail else 0f

    val pages = mutableListOf(notebookPage())
    var y = Top
    var runTop = Top
    var run = mutableListOf<MarkdownLine>()
    fun flush() {
        while (run.isNotEmpty() && run.last().html.isEmpty()) run.removeAt(run.lastIndex)
        if (run.isNotEmpty()) {
            val page = pages.last()
            val zones = page.optJSONArray("textBoxes") ?: JSONArray().also { page.put("textBoxes", it) }
            zones.put(JSONObject().put("id", UUID.randomUUID().toString()).put("x", Left.toInt()).put("y", runTop.toInt())
                .put("width", ZoneWidth.toInt()).put("html", paragraphsToHtml(run)))
        }
        run = mutableListOf()
    }
    fun breakPage() { flush(); pages.add(notebookPage()); y = Top }
    var index = 0
    items.forEach { item ->
        if (item is Photo) {
            flush()
            val width = minOf(ZoneWidth.toDouble(), item.width.toDouble(), (Bottom - Top) * item.ratio).toInt()
            val height = (width / item.ratio).toFloat()
            if (!continuous && y + height > Bottom && y > Top) breakPage()
            pages.last().getJSONArray("photos").put(JSONObject().put("id", UUID.randomUUID().toString()).put("src", item.src).put("caption", "")
                .put("x", Left.toInt()).put("y", y.toInt()).put("width", width).put("ratio", item.ratio).put("layer", "belowText"))
            y += height + 20
            return@forEach
        }
        item as MarkdownLine
        val height = heightOf(index++)
        // A title stays with the paragraph it announces, unless that one is huge.
        val next = if (item.paragraph.heading > 0) heightOf(index).coerceIn(90f, 600f) else 0f
        if (!continuous && y + height + next > Bottom && y > Top) breakPage()
        if (item.html.isEmpty() && run.isEmpty()) return@forEach
        if (run.isEmpty()) runTop = y
        run.add(item)
        y += height
    }
    flush()
    val book = newNotebook(title).put("pages", JSONArray(pages))
    if (continuous) {
        pages[0].put("height", maxOf(1300, y.toInt() + 61))
        book.getJSONObject("paper").put("layout", "continuous")
    }
    return book
}

/** Creates the notebook beside its note, which is never modified. Returns its id. */
internal suspend fun createNotebookFromNote(state: AppState, file: FileDetail, markdown: String, continuous: Boolean): String {
    val token = state.token ?: error("Session expirée")
    val title = file.name.replace(Regex("\\.md$", RegexOption.IGNORE_CASE), "")
    val notebook = withContext(Dispatchers.Default) { notebookFromMarkdown(title, markdown, continuous) }
    var copy = 1
    while (true) {
        val name = if (copy == 1) title else "$title $copy"
        try {
            return withContext(Dispatchers.IO) {
                state.api.createFile(token, name, FileCreationKind.NOTEBOOK, file.parentId.takeIf { file.canEdit }, notebook.put("title", name).toString())
            }
        } catch (error: ApiException) { if (error.status != 409 || copy++ >= 30) throw error }
    }
}
