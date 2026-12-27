package fr.opuscule.android.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID

internal const val NotebookWidth = 1000f
internal const val NotebookHeight = 1300f
internal data class NotebookRevision(val content: String, val createdAt: String, val baseVersion: Int)

internal fun notebookPage(id: String = UUID.randomUUID().toString()): JSONObject =
    JSONObject().put("id", id).put("html", "").put("photos", JSONArray()).put("strokes", JSONArray())

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

/** Values are shared, so an edit costs the edited page only and never the photos or ink around it. */
internal fun JSONObject.shallowCopy(): JSONObject = JSONObject().also { copy -> keys().forEach { copy.put(it, get(it)) } }

/** Published books are never mutated: autosave serializes them on another thread. */
internal fun JSONObject.editBook(action: (JSONObject) -> Unit): JSONObject = shallowCopy().also { copy ->
    copy.put("paper", getJSONObject("paper").shallowCopy())
    copy.put("pages", JSONArray(getJSONArray("pages").objects()))
    action(copy)
}

internal fun JSONObject.editBookPage(id: String, action: (JSONObject) -> Unit): JSONObject = editBook { copy ->
    val pages = copy.getJSONArray("pages")
    val index = pages.objects().indexOfFirst { it.optString("id") == id }
    if (index >= 0) {
        val page = pages.getJSONObject(index).shallowCopy()
        listOf("photos", "textBoxes").forEach { field ->
            page.optJSONArray(field)?.let { items -> page.put(field, JSONArray(items.objects().map { it.shallowCopy() })) }
        }
        pages.put(index, page)
        action(page)
    }
}

private val visibleHtml = Regex("<[^>]*>|&nbsp;|&#160;|\\s")

/** Pages used to carry one implicit text area. Its content becomes an ordinary zone; an empty one disappears. */
private fun movePageTextToZone(page: JSONObject) {
    val html = page.optString("html")
    if (visibleHtml.replace(html, "").isNotEmpty()) {
        val zones = page.optJSONArray("textBoxes")?.objects().orEmpty()
        val body = JSONObject().put("id", page.getString("id") + "-body").put("x", 65).put("y", 60).put("width", 870).put("html", html)
        page.put("textBoxes", JSONArray(listOf(body) + zones))
    }
    page.put("html", "")
}

private fun defaultPaper() = JSONObject().put("kind", "plain").put("color", "#ffffff").put("spacing", 28)

internal fun newNotebook(title: String): JSONObject = JSONObject()
    .put("philoweek_type", "notebook").put("version", 2).put("title", title)
    .put("paper", defaultPaper()).put("pages", JSONArray().put(notebookPage()))

internal fun decodeNotebookJson(content: String): JSONObject? = runCatching {
    fun decode(value: String): Any {
        val tokenizer = JSONTokener(value.trim().removePrefix("\uFEFF").trim())
        val result = tokenizer.nextValue()
        require(tokenizer.nextClean() == '\u0000')
        return result
    }
    val value = decode(content)
    (if (value is String) decode(value) else value) as? JSONObject
}.getOrNull()

internal fun looksLikeNotebook(content: String, decoded: JSONObject? = decodeNotebookJson(content)): Boolean =
    decoded?.optString("philoweek_type") == "notebook" ||
        (decoded == null && Regex(""""philoweek_type"\s*:\s*"notebook"""").containsMatchIn(content))

internal fun parseNotebook(content: String): JSONObject? = runCatching {
    val data = decodeNotebookJson(content) ?: return null
    if (data.optString("philoweek_type") != "notebook") return null
    if (data.optInt("version") == 2) {
        val pages = data.optJSONArray("pages") ?: return null
        val ids = mutableSetOf<String>()
        fun normalizeItems(parent: JSONObject, field: String, prefix: String): JSONArray {
            val array = if (parent.isNull(field)) JSONArray().also { parent.put(field, it) } else parent.getJSONArray(field)
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                var id = item.optString("id").takeIf { !item.isNull("id") && it.isNotBlank() } ?: "$prefix-$index"
                while (!ids.add(id)) id += "_"
                item.put("id", id)
            }
            return array
        }
        val paper = defaultPaper()
        data.optJSONObject("paper")?.let { old -> old.keys().forEach { paper.put(it, old.get(it)) } }
        data.put("paper", paper)
        normalizeItems(data, "pages", "page")
        if (pages.length() == 0) pages.put(notebookPage("page-0"))
        for (index in 0 until pages.length()) {
            val page = pages.getJSONObject(index)
            if (page.opt("html") !is String) page.put("html", "")
            if (!page.isNull("textBoxes")) page.getJSONArray("textBoxes")
            movePageTextToZone(page)
            val id = page.getString("id")
            normalizeItems(page, "photos", "$id-photo")
            normalizeItems(page, "textBoxes", "$id-text")
            val strokes = normalizeItems(page, "strokes", "$id-stroke")
            for (s in 0 until strokes.length()) {
                val points = strokes.getJSONObject(s).getJSONArray("points")
                for (p in 0 until points.length()) {
                    val point = points.getJSONObject(p)
                    require(point.optDouble("x").isFinite() && point.optDouble("y").isFinite())
                }
            }
        }
        return data
    }
    if (data.optInt("version") != 1) return null
    val blocks = data.optJSONArray("blocks") ?: return null
    val next = newNotebook(data.optString("title"))
    val paper = next.getJSONObject("paper")
    data.optJSONObject("paper")?.let { old -> old.keys().forEach { paper.put(it, old.get(it)) } }
    val pages = JSONArray()
    for (index in 0 until blocks.length()) {
        val block = blocks.optJSONObject(index) ?: continue
        val page = notebookPage(block.optString("id", "ancien-$index"))
        when (block.optString("type")) {
            "text" -> page.put("html", block.optString("html"))
            "drawing" -> page.put("strokes", block.optJSONArray("strokes") ?: JSONArray())
            "image" -> page.getJSONArray("photos").put(
                JSONObject().put("id", page.getString("id")).put("src", block.optString("src"))
                    .put("caption", block.optString("caption")).put("x", 70).put("y", 70).put("width", 860)
            )
            else -> continue
        }
        movePageTextToZone(page)
        pages.put(page)
    }
    if (pages.length() > 0) next.put("pages", pages)
    next
}.getOrNull()
