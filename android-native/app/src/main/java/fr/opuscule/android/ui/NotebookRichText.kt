package fr.opuscule.android.ui

import android.text.SpannableStringBuilder
import android.text.Spanned

private val face = Regex("""(?:font-family\s*:\s*|face\s*=\s*["']?)(sans-serif|serif|monospace|cursive|Arial|Georgia|Times New Roman|Courier New)""", RegexOption.IGNORE_CASE)
private val sizePx = Regex("""font-size\s*:\s*(\d{1,3})(?:\.\d+)?px""", RegexOption.IGNORE_CASE)
private val fontSize = Regex("""\bsize\s*=\s*["']?([1-7])""", RegexOption.IGNORE_CASE)
private val fontWeight = Regex("""font-weight\s*:\s*(bold|[6-9]00)""", RegexOption.IGNORE_CASE)
private val cssColor = Regex("""(?<![-\w])color\s*:\s*(#[0-9a-f]{6}\b|rgb\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*\))""", RegexOption.IGNORE_CASE)

private val fontColor = Regex("""\bcolor\s*=\s*["']?(#[0-9a-f]{6})\b""", RegexOption.IGNORE_CASE)

private fun parseCssColor(value: String): Int =
    if (value.startsWith("#")) android.graphics.Color.parseColor(value)
    else Regex("\\d+").findAll(value).map { it.value.toInt().coerceAtMost(255) }.toList().let { (r, g, b) -> android.graphics.Color.rgb(r, g, b) }

private val markup = Regex("""<!--[\s\S]*?-->|<(/?)([a-zA-Z][a-zA-Z0-9]*)\b([^>]*)>|&(?:#(\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|([a-zA-Z]{2,8}));""")
private val entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00a0")
private val textAlign = Regex("""(?:text-align\s*:\s*|\balign\s*=\s*["']?)(center|right|end)""", RegexOption.IGNORE_CASE)
private val marginLeft = Regex("""margin-left\s*:\s*(\d{1,4})(?:\.\d+)?px""", RegexOption.IGNORE_CASE)
private val listStart = Regex("""\bstart\s*=\s*["']?(\d{1,5})""", RegexOption.IGNORE_CASE)
private val normalWeight = Regex("""font-weight\s*:\s*(normal|400)""", RegexOption.IGNORE_CASE)
private val blockTags = setOf("p", "div", "li", "blockquote", "ul", "ol", "h1", "h2", "h3", "h4", "h5", "h6")

internal class NotebookText(val text: Spanned, val paragraphs: List<NotebookParagraph>)

private class HtmlElement(val tag: String, val style: NotebookTextStyle, val paragraph: NotebookParagraph, var next: Int = 1) {
    /** Lines before this list item, to notice an empty one. */
    var firstLine = 0
}

/** Reads what both editors write. Unknown tags only lose their formatting. */
internal fun notebookFromHtml(html: String): NotebookText {
    val text = SpannableStringBuilder()
    val styles = mutableListOf<NotebookTextStyle>()
    val paragraphs = mutableListOf<NotebookParagraph>()
    val stack = mutableListOf(HtmlElement("", NotebookTextStyle(), NotebookParagraph()))
    var open = false

    fun openLine() {
        if (paragraphs.isNotEmpty()) { text.append('\n'); styles.add(NotebookTextStyle()) }
        paragraphs.add(stack.last().paragraph)
        open = true
    }
    fun append(value: String) {
        value.forEach { raw ->
            val char = if (raw == '\n' || raw == '\r' || raw == '\t') ' ' else raw
            if (char == ' ' && (!open || text.isEmpty() || text.last() == ' ' || text.last() == '\n')) return@forEach
            if (!open) openLine()
            // Hard spaces stay marked until the end, so that ordinary ones can collapse.
            text.append(char)
            styles.add(stack.last().style)
        }
    }
    fun start(tag: String, attributes: String) {
        val parent = stack.last()
        if (tag == "br") {
            if (!open) openLine()
            open = false
            return
        }
        if (tag in blockTags) open = false
        val indent = (marginLeft.find(attributes)?.groupValues?.get(1)?.toInt() ?: 0) / NotebookIndent
        var paragraph = parent.paragraph
        if (tag in blockTags) {
            textAlign.find(attributes)?.let { paragraph = paragraph.copy(align = if (it.groupValues[1].equals("center", true)) 1 else 2) }
            paragraph = paragraph.copy(indent = paragraph.indent + indent)
        }
        var style = parent.style
        when (tag) {
            "b", "strong" -> style = style.copy(bold = true)
            "i", "em" -> style = style.copy(italic = true)
            "u" -> style = style.copy(underline = true)
            "s", "strike", "del" -> style = style.copy(strike = true)
            "blockquote" -> paragraph = paragraph.copy(quote = true)
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                paragraph = paragraph.copy(heading = (tag[1] - '0').coerceAtMost(3))
                style = headingStyle(paragraph.heading)
            }
            // A list inside a list is one step further in.
            "ul", "ol" -> if (stack.any { it.tag == "li" || it.tag == "ul" || it.tag == "ol" }) paragraph = paragraph.copy(indent = paragraph.indent + 1, bullet = false, number = 0)
            "li" -> {
                val list = stack.lastOrNull { it.tag == "ul" || it.tag == "ol" }
                paragraph = if (list?.tag == "ol") paragraph.copy(number = list.next++, bullet = false) else paragraph.copy(bullet = true, number = 0)
            }
        }
        val pixels = sizePx.find(attributes)?.groupValues?.get(1)?.toInt()
            ?: if (tag == "font") fontSize.find(attributes)?.groupValues?.get(1)?.toInt()?.let { listOf(10, 13, 16, 18, 24, 32, 48)[it - 1] } else null
        if (pixels != null) style = style.copy(size = pixels.coerceIn(8, 160))
        face.find(attributes)?.groupValues?.get(1)?.lowercase()?.let { family ->
            style = style.copy(family = when (family) {
                "serif", "georgia", "times new roman" -> "serif"
                "monospace", "courier new" -> "monospace"
                "cursive" -> "cursive"
                else -> null
            })
        }
        cssColor.find(attributes)?.let { style = style.copy(color = parseCssColor(it.groupValues[1])) }
            ?: if (tag == "font") fontColor.find(attributes)?.let { style = style.copy(color = parseCssColor(it.groupValues[1])) } else null
        if (fontWeight.containsMatchIn(attributes)) style = style.copy(bold = true)
        if (normalWeight.containsMatchIn(attributes)) style = style.copy(bold = false)
        if (Regex("font-style\\s*:\\s*italic", RegexOption.IGNORE_CASE).containsMatchIn(attributes)) style = style.copy(italic = true)
        val decoration = Regex("text-decoration[^;\"']*", RegexOption.IGNORE_CASE).find(attributes)?.value.orEmpty()
        if ("underline" in decoration) style = style.copy(underline = true)
        if ("line-through" in decoration) style = style.copy(strike = true)
        stack.add(HtmlElement(tag, style, paragraph, listStart.find(attributes)?.groupValues?.get(1)?.toInt()?.coerceAtLeast(1) ?: 1))
    }
    var at = 0
    markup.findAll(html).forEach { match ->
        append(html.substring(at, match.range.first))
        at = match.range.last + 1
        val (closing, name, attributes, decimal, hex, entity) = match.destructured
        val tag = name.lowercase()
        when {
            decimal.isNotEmpty() || hex.isNotEmpty() -> {
                val code = if (decimal.isNotEmpty()) decimal.toInt() else hex.toInt(16)
                if (code in 1..0x10ffff) append(String(Character.toChars(code)))
            }
            entity.isNotEmpty() -> append(entities[entity.lowercase()] ?: match.value)
            tag.isEmpty() -> Unit
            closing.isEmpty() -> {
                start(tag, attributes)
                if (tag == "li") stack.last().firstLine = paragraphs.size
            }
            else -> {
                val index = stack.indexOfLast { it.tag == tag }
                if (index > 0) {
                    if (tag == "li" && stack[index].firstLine == paragraphs.size) openLine()
                    while (stack.size > index) stack.removeAt(stack.lastIndex)
                    if (tag in blockTags) open = false
                }
            }
        }
    }
    append(html.substring(at))
    if (paragraphs.isEmpty()) paragraphs.add(NotebookParagraph())
    val result = SpannableStringBuilder(text.toString().replace('\u00a0', ' '))
    result.putNotebookStyles(0, styles)
    return NotebookText(result, paragraphs)
}

/** Same small vocabulary as the web editor, so a zone survives trips between both. */
internal fun notebookToHtml(text: Spanned, paragraphs: List<NotebookParagraph>): String {
    var start = 0
    return paragraphsToHtml(text.split('\n').mapIndexed { index, line ->
        val paragraph = paragraphs.getOrElse(index) { NotebookParagraph() }
        val from = start
        start += line.length + 1
        MarkdownLine(notebookLineToHtml(text, from, from + line.length, paragraph), paragraph)
    })
}

internal fun notebookLineToHtml(text: Spanned, from: Int, to: Int, paragraph: NotebookParagraph): String {
    if (from >= to) return ""
    val line = android.text.TextUtils.substring(text, from, to)
    val styles = text.notebookStyles(from, to)
    // A list item is not written as a title: it says its size and weight itself.
    val base = headingStyle(if (paragraph.list) 0 else paragraph.heading)
    return buildString {
        var run = 0
        while (run < line.length) {
            var end = run + 1
            while (end < line.length && styles[end] == styles[run]) end++
            appendRun(line, run, end, styles[run], base)
            run = end
        }
    }
}

private fun StringBuilder.appendRun(line: String, from: Int, to: Int, style: NotebookTextStyle, base: NotebookTextStyle) {
    val css = buildList {
        style.family?.let { add("font-family:$it") }
        if (style.size != base.size) add("font-size:${style.size}px")
        if (base.bold && !style.bold) add("font-weight:400")
        style.color?.let { add("color:#%06x".format(it and 0xffffff)) }
    }
    val tags = buildList {
        if (style.bold && !base.bold) add("b")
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
