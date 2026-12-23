package fr.opuscule.android.ui

import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.TypefaceSpan
import java.util.UUID

private val htmlTags = Regex("""<(/?)(span|font)\b([^>]*)>""", RegexOption.IGNORE_CASE)
private val face = Regex("""(?:font-family\s*:\s*|face\s*=\s*["']?)(sans-serif|serif|monospace|Arial|Georgia|Times New Roman|Courier New)""", RegexOption.IGNORE_CASE)
private val sizePx = Regex("""font-size\s*:\s*(\d{1,3})px""", RegexOption.IGNORE_CASE)
private val fontSize = Regex("""\bsize\s*=\s*["']?([1-7])""", RegexOption.IGNORE_CASE)

internal fun notebookFromHtml(html: String): CharSequence {
    val nonce = UUID.randomUUID().toString().replace("-", "")
    val spans = mutableListOf<List<Any>>()
    val open = mutableListOf<Int?>()
    val markedHtml = htmlTags.replace(html) { match ->
        if (match.groupValues[1].isNotEmpty()) {
            val marker = open.removeLastOrNull()
            if (marker == null) match.value else "$nonce${marker}Z${match.value}"
        } else {
            val attributes = match.groupValues[3]
            val formatting = buildList {
                val pixels = sizePx.find(attributes)?.groupValues?.get(1)?.toInt()
                    ?: fontSize.find(attributes)?.groupValues?.get(1)?.toInt()?.let { listOf(10, 13, 16, 18, 24, 32, 48)[it - 1] }
                if (pixels != null) add(AbsoluteSizeSpan(pixels.coerceIn(8, 160), true))
                val family = face.find(attributes)?.groupValues?.get(1)?.lowercase()
                if (family != null) add(TypefaceSpan(when (family) {
                    "serif", "georgia", "times new roman" -> "serif"
                    "monospace", "courier new" -> "monospace"
                    else -> "sans-serif"
                }))
            }
            val index = if (formatting.isEmpty()) null else spans.size.also { spans.add(formatting) }
            open.add(index)
            if (index == null) match.value else "${match.value}$nonce${index}A"
        }
    }
    val result = SpannableStringBuilder(Html.fromHtml(markedHtml, Html.FROM_HTML_MODE_COMPACT))
    val markers = Regex("$nonce(\\d+)([AZ])").findAll(result.toString()).toList()
    val ranges = mutableMapOf<Int, Int>()
    var removed = 0
    markers.forEach { marker ->
        val start = marker.range.first - removed
        val id = marker.groupValues[1].toInt()
        result.delete(start, start + marker.value.length)
        removed += marker.value.length
        if (marker.groupValues[2] == "A") ranges[id] = start
        else ranges.remove(id)?.let { from ->
            if (start > from) spans[id].forEach { span ->
                result.setSpan(span, from, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
    // Html.fromHtml adds one paragraph terminator to ordinary saved notes.
    if (result.endsWith('\n')) result.delete(result.length - 1, result.length)
    return result
}

internal fun notebookToHtml(text: Spanned): String {
    val copy = SpannableStringBuilder(text)
    val nonce = UUID.randomUUID().toString().replace("-", "")
    val markers = linkedMapOf<String, String>()
    val events = mutableListOf<Pair<Int, String>>()
    text.getSpans(0, text.length, TypefaceSpan::class.java).forEachIndexed { index, span ->
        val family = span.family ?: return@forEachIndexed
        if (family !in setOf("sans-serif", "serif", "monospace")) return@forEachIndexed
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        if (start < 0 || end <= start) return@forEachIndexed
        val opening = "$nonce${index}A"
        val closing = "$nonce${index}Z"
        markers[opening] = "<span style=\"font-family:$family\">"
        markers[closing] = "</span>"
        events.add(start to opening)
        events.add(end to closing)
        copy.removeSpan(span)
    }
    // Keep siblings ordered when a span ends exactly where another starts.
    events.sortedWith(compareByDescending<Pair<Int, String>> { it.first }.thenBy { it.second.last() })
        .forEach { (index, marker) -> copy.insert(index, marker) }
    var html = Html.toHtml(copy, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)
    markers.forEach { (marker, tag) -> html = html.replace(marker, tag) }
    return html
}
