package fr.opuscule.android.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal const val NotebookWidth = 1000f
internal const val NotebookHeight = 1300f

internal fun notebookPage(id: String = UUID.randomUUID().toString()): JSONObject =
    JSONObject().put("id", id).put("html", "").put("photos", JSONArray()).put("strokes", JSONArray())

private fun defaultPaper() = JSONObject().put("kind", "plain").put("color", "#ffffff").put("spacing", 28)

internal fun newNotebook(title: String): JSONObject = JSONObject()
    .put("philoweek_type", "notebook").put("version", 2).put("title", title)
    .put("paper", defaultPaper()).put("pages", JSONArray().put(notebookPage()))

internal fun parseNotebook(content: String): JSONObject? = runCatching {
    val data = JSONObject(content)
    if (data.optString("philoweek_type") != "notebook") return null
    if (data.optInt("version") == 2 && (data.optJSONArray("pages")?.length() ?: 0) > 0) return data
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
        pages.put(page)
    }
    if (pages.length() > 0) next.put("pages", pages)
    next
}.getOrNull()
