package fr.opuscule.android.ui

import android.graphics.Typeface
import android.text.Html
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.BulletSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import java.util.UUID
import kotlin.math.roundToInt

private val htmlTags = Regex("""<(/?)(span|font)\b([^>]*)>""", RegexOption.IGNORE_CASE)
private val face = Regex("""(?:font-family\s*:\s*|face\s*=\s*["']?)(sans-serif|serif|monospace|cursive|Arial|Georgia|Times New Roman|Courier New)""", RegexOption.IGNORE_CASE)
private val sizePx = Regex("""font-size\s*:\s*(\d{1,3})(?:\.\d+)?px""", RegexOption.IGNORE_CASE)
private val fontSize = Regex("""\bsize\s*=\s*["']?([1-7])""", RegexOption.IGNORE_CASE)
private val fontWeight = Regex("""font-weight\s*:\s*(bold|[6-9]00)""", RegexOption.IGNORE_CASE)
private val cssColor = Regex("""(?<![-\w])color\s*:\s*(#[0-9a-f]{6}\b|rgb\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*\))""", RegexOption.IGNORE_CASE)

private fun parseCssColor(value: String): Int =
    if (value.startsWith("#")) android.graphics.Color.parseColor(value)
    else Regex("\\d+").findAll(value).map { it.value.toInt().coerceAtMost(255) }.toList().let { (r, g, b) -> android.graphics.Color.rgb(r, g, b) }

internal class NotebookText(val text: Spanned, val paragraphs: List<NotebookParagraph>)

internal fun notebookFromHtml(html: String): NotebookText {
    val source = platformSpans(html)
    val styles = MutableList(source.length) { NotebookTextStyle() }
    // Outer elements first, so that the innermost one wins.
    source.getSpans(0, source.length, Any::class.java)
        .sortedByDescending { source.getSpanEnd(it) - source.getSpanStart(it) }
        .forEach { span ->
            val change: (NotebookTextStyle) -> NotebookTextStyle = when (span) {
                is StyleSpan -> { style -> style.copy(
                    bold = style.bold || span.style and Typeface.BOLD != 0,
                    italic = style.italic || span.style and Typeface.ITALIC != 0,
                ) }
                is UnderlineSpan -> { style -> style.copy(underline = true) }
                is StrikethroughSpan -> { style -> style.copy(strike = true) }
                is ForegroundColorSpan -> { style -> style.copy(color = span.foregroundColor) }
                is TypefaceSpan -> { style -> style.copy(family = span.family?.takeIf { it != "sans-serif" }) }
                is AbsoluteSizeSpan -> { style -> style.copy(size = span.size) }
                is RelativeSizeSpan -> { style -> style.copy(size = (NotebookTextSize * span.sizeChange).roundToInt()) }
                else -> return@forEach
            }
            for (index in source.getSpanStart(span) until source.getSpanEnd(span)) styles[index] = change(styles[index])
        }
    val text = SpannableStringBuilder(source.toString().replace('\u00a0', ' '))
    text.putNotebookStyles(0, styles)
    var start = 0
    val paragraphs = source.split('\n').map { line ->
        val end = (start + line.length + 1).coerceAtMost(source.length)
        fun <T> covering(type: Class<T>) = source.getSpans(start, end, type)
            .lastOrNull { source.getSpanStart(it) <= start && source.getSpanEnd(it) > start }
        val align = when (covering(AlignmentSpan::class.java)?.alignment) {
            Layout.Alignment.ALIGN_CENTER -> 1
            Layout.Alignment.ALIGN_OPPOSITE -> 2
            else -> 0
        }
        NotebookParagraph(covering(BulletSpan::class.java) != null, align).also { start = end }
    }
    return NotebookText(text, paragraphs)
}

/** Android's parser ignores font families and pixel sizes; markers carry them through. */
private fun platformSpans(html: String): Spanned {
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
                if (pixels != null) add(AbsoluteSizeSpan(pixels.coerceIn(8, 160)))
                val family = face.find(attributes)?.groupValues?.get(1)?.lowercase()
                if (family != null) add(TypefaceSpan(when (family) {
                    "serif", "georgia", "times new roman" -> "serif"
                    "monospace", "courier new" -> "monospace"
                    "cursive" -> "cursive"
                    else -> "sans-serif"
                }))
                cssColor.find(attributes)?.let { add(ForegroundColorSpan(parseCssColor(it.groupValues[1]))) }
                if (fontWeight.containsMatchIn(attributes)) add(StyleSpan(Typeface.BOLD))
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

/** Same small vocabulary as the web editor, so a zone survives trips between both. */
internal fun notebookToHtml(text: Spanned, paragraphs: List<NotebookParagraph>): String = buildString {
    var start = 0
    var list = false
    text.split('\n').forEachIndexed { index, line ->
        val paragraph = paragraphs.getOrElse(index) { NotebookParagraph() }
        if (paragraph.bullet != list) {
            append(if (paragraph.bullet) "<ul>" else "</ul>")
            list = paragraph.bullet
        }
        val tag = if (list) "li" else "p"
        append('<').append(tag)
        if (paragraph.align != 0) append(" style=\"text-align:${if (paragraph.align == 1) "center" else "end"}\"")
        append('>')
        if (line.isEmpty()) append("<br>")
        val styles = text.notebookStyles(start, start + line.length)
        var run = 0
        while (run < line.length) {
            var end = run + 1
            while (end < line.length && styles[end] == styles[run]) end++
            appendRun(line, run, end, styles[run])
            run = end
        }
        append("</").append(tag).append('>')
        start += line.length + 1
    }
    if (list) append("</ul>")
}

private fun StringBuilder.appendRun(line: String, from: Int, to: Int, style: NotebookTextStyle) {
    val css = buildList {
        style.family?.let { add("font-family:$it") }
        if (style.size != NotebookTextSize) add("font-size:${style.size}px")
        style.color?.let { add("color:#%06x".format(it and 0xffffff)) }
    }
    val tags = buildList {
        if (style.bold) add("b")
        if (style.italic) add("i")
        if (style.underline) add("u")
        if (style.strike) add("s")
    }
    if (css.isNotEmpty()) append("<span style=\"${css.joinToString(";")}\">")
    tags.forEach { append("<$it>") }
    for (index in from until to) when (val char = line[index]) {
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '&' -> append("&amp;")
        ' ' -> append(if (index == 0 || index == line.lastIndex || line[index - 1] == ' ') "&nbsp;" else " ")
        else -> append(char)
    }
    tags.asReversed().forEach { append("</$it>") }
    if (css.isNotEmpty()) append("</span>")
}
