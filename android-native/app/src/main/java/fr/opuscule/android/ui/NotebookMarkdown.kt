package fr.opuscule.android.ui

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser

// Markdown becomes the small HTML vocabulary shared by both notebook editors.
// Kept identical to notebookMarkdown.js: notebookMarkdown.fixture.json tests both.
private const val TableWidth = 66
private const val LinkOpen = "<span style=\"color:#2860b1\"><u>"
private const val LinkClose = "</u></span>"
/** Colours of the Markdown preview on paper, by title level. Same values in notebookMarkdown.js. */
private val titleColors = listOf("#6041ac", "#255aa8", "#8c500b", "#5c5c5c")

internal sealed interface MarkdownItem
internal data class MarkdownLine(val html: String, val paragraph: NotebookParagraph) : MarkdownItem
internal data class MarkdownImage(val src: String, val alt: String) : MarkdownItem

private val frontmatter = Regex("^\uFEFF?---\\r?\\n[\\s\\S]*?\\r?\\n---[ \\t]*(\\r?\\n|$)")
private val blockMarkdown = Regex("""^(#{1,6} \S|\s*[-*+] \S|\s*\d{1,3}[.)] \S|> ?\S|```|\|.+\|\s*$|-{3,}\s*$)""", RegexOption.MULTILINE)
private val inlineMarkdown = Regex("""\*\*\S[^\n]*?\*\*|~~\S[^\n]*?~~|`[^`\n]+`|\[[^\]\n]+\]\([^)\s]+\)|\[\[[^\]\n]+\]\]""")
private val wikiLink = Regex("""\[\[([^\]]+)\]\]""")
private val lineBreakTag = Regex("""^<br\s*/?>""", RegexOption.IGNORE_CASE)
private val anyTag = Regex("<!--[\\s\\S]*?-->|<[^>]*>")
private val taskBox = Regex("""^\[([ xX])\] """)

internal fun looksLikeMarkdown(text: String) = blockMarkdown.containsMatchIn(text) || inlineMarkdown.containsMatchIn(text)

private fun escapeHtml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
private fun tint(parts: List<Any>, color: String, open: String = "", close: String = ""): List<Any> =
    parts.map { if (it is String && it.isNotBlank()) "<span style=\"color:$color\">$open${it.trim()}$close</span>" else it }
private fun mono(text: String, color: String? = null) = "<span style=\"font-family:monospace${if (color == null) "" else ";color:$color"}\">${escapeHtml(text)}</span>"
private fun codeLine(text: String) = if (text.isEmpty()) "" else mono(text.replace("\t", "    ").replace(' ', '\u00a0'))
private fun wikiLinks(text: String): String = buildString {
    var at = 0
    wikiLink.findAll(text).forEach { match ->
        append(escapeHtml(text.substring(at, match.range.first)))
        append(LinkOpen).append(escapeHtml(match.groupValues[1].substringAfterLast('|'))).append(LinkClose)
        at = match.range.last + 1
    }
    append(escapeHtml(text.substring(at)))
}

private val markdownParser: Parser by lazy {
    Parser.builder().extensions(listOf(TablesExtension.create(), AutolinkExtension.create(), StrikethroughExtension.create())).build()
}

private fun Node.children(): List<Node> = generateSequence(firstChild) { it.next }.toList()
private fun Node.plainText(): String = when (this) {
    is Text -> literal
    is Code -> literal
    is SoftLineBreak, is HardLineBreak -> " "
    is HtmlInline -> if (lineBreakTag.containsMatchIn(literal)) " " else ""
    else -> children().joinToString("") { it.plainText() }
}

/** One entry per paragraph; an image stands on its own. [colors] keeps those of the preview. */
internal fun markdownItems(markdown: String, colors: Boolean = false): List<MarkdownItem> {
    val output = mutableListOf<MarkdownItem>()

    fun inline(nodes: List<Node>): MutableList<Any> {
        val parts = mutableListOf<Any>("")
        fun add(html: String) { val last = parts.last(); if (last is String) parts[parts.lastIndex] = last + html else parts.add(html) }
        fun wrap(node: Node, open: String, close: String) = inline(node.children()).forEachIndexed { index, part ->
            if (index > 0) parts.add("")
            if (part !is String) parts[parts.lastIndex] = part else if (part.isNotEmpty()) add(open + part + close)
        }
        nodes.forEach { node ->
            when (node) {
                is StrongEmphasis -> wrap(node, "<b>", "</b>")
                is Emphasis -> wrap(node, "<i>", "</i>")
                is Strikethrough -> wrap(node, "<s>", "</s>")
                is Code -> add(mono(node.literal, if (colors) titleColors[0] else null))
                is SoftLineBreak, is HardLineBreak -> parts.add("")
                is Image -> { parts.add(MarkdownImage(node.destination, node.plainText())); parts.add("") }
                is HtmlInline -> if (lineBreakTag.containsMatchIn(node.literal)) parts.add("")
                is Link -> {
                    wrap(node, LinkOpen, LinkClose)
                    if (Regex("^https?:").containsMatchIn(node.destination) && node.plainText() != node.destination) add(escapeHtml(" (${node.destination})"))
                }
                is Text -> add(wikiLinks(node.literal))
                else -> inline(node.children()).forEach { if (it is String) add(it) else parts.add(it) }
            }
        }
        return parts
    }

    fun push(parts: List<Any>, first: NotebookParagraph, next: NotebookParagraph = first) {
        var started = false
        parts.forEach { part ->
            if (part is MarkdownImage) output.add(part)
            else if (part is String && (part.isNotBlank() || parts.size == 1)) {
                output.add(MarkdownLine(part.trim(), if (started) next else first))
                started = true
            }
        }
    }

    fun table(block: TableBlock, context: NotebookParagraph) {
        val rows = block.children().flatMap { it.children() }.filterIsInstance<TableRow>()
            .map { row -> row.children().map { it.plainText().trim() } }
        val widths = rows[0].indices.map { column -> rows.maxOf { it.getOrElse(column) { "" }.length } }
        if (widths.sumOf { it + 3 } - 3 <= TableWidth) rows.forEachIndexed { index, row ->
            val line = codeLine(widths.mapIndexed { column, width -> row.getOrElse(column) { "" }.padEnd(width) }.joinToString(" │ "))
            output.add(MarkdownLine(if (index == 0) "<b>$line</b>" else line, context))
            if (index == 0) output.add(MarkdownLine(codeLine(widths.joinToString("─┼─") { "─".repeat(it) }), context))
        } else rows.drop(1).forEach { row ->
            output.add(MarkdownLine(rows[0].mapIndexed { column, title -> "<b>${escapeHtml(title)}</b> : ${escapeHtml(row.getOrElse(column) { "" })}" }
                .joinToString(" — "), context.copy(bullet = true, quote = false)))
        }
    }

    fun blocks(nodes: List<Node>, context: NotebookParagraph, top: Boolean = false) {
        var previous: Node? = null
        nodes.forEach { node ->
            val html = (node as? HtmlBlock)?.literal?.replace(anyTag, "")?.trim()
            if (html?.isEmpty() == true || node is LinkReferenceDefinition) return@forEach
            if (top && previous != null && previous !is Heading) output.add(MarkdownLine("", NotebookParagraph()))
            previous = node
            when (node) {
                is Heading -> push(
                    inline(node.children()).let { if (colors) tint(it, titleColors[minOf(4, node.level) - 1]) else it }, context.copy(heading = minOf(3, node.level)),
                )
                is FencedCodeBlock -> node.literal.removeSuffix("\n").split('\n').forEach { output.add(MarkdownLine(codeLine(it), context)) }
                is IndentedCodeBlock -> node.literal.trimEnd('\n').split('\n').forEach { output.add(MarkdownLine(codeLine(it), context)) }
                is ThematicBreak -> output.add(MarkdownLine("———", context.copy(align = 1)))
                is BlockQuote -> blocks(node.children(), context.copy(quote = true))
                is TableBlock -> table(node, context)
                is HtmlBlock -> push(html!!.split('\n').map(::escapeHtml), context)
                is ListBlock -> node.children().forEachIndexed { index, item ->
                    val inner = context.copy(indent = context.indent + 1)
                    val children = item.children()
                    val first = children.firstOrNull() as? Paragraph
                    val task = (first?.firstChild as? Text)?.let { taskBox.find(it.literal) }
                    val marker = when {
                        task != null -> context
                        node is OrderedList -> context.copy(quote = false, number = node.startNumber.coerceAtLeast(1) + index)
                        else -> context.copy(quote = false, bullet = true)
                    }
                    if (first == null) output.add(MarkdownLine("", marker))
                    else {
                        val box = if (task == null) "" else if (task.groupValues[1] == " ") "☐ " else "☑ "
                        if (task != null) (first.firstChild as Text).let { it.literal = it.literal.substring(task.value.length) }
                        val parts = inline(first.children())
                        (parts[0] as? String)?.let { parts[0] = box + it }
                        push(parts, marker, inner)
                    }
                    blocks(if (first == null) children else children.drop(1), inner)
                }
                else -> push(inline(node.children()).let { if (colors && context.quote) tint(it, titleColors[3], "<i>", "</i>") else it }, context)
            }
        }
    }
    blocks(markdownParser.parse(frontmatter.replaceFirst(markdown, "")).children(), NotebookParagraph(), top = true)
    return output
}

/** Images cannot live inside a zone: only their name stays. */
internal fun markdownToZoneHtml(markdown: String): String = paragraphsToHtml(markdownItems(markdown).map {
    when (it) {
        is MarkdownLine -> it
        is MarkdownImage -> MarkdownLine("<i>[${escapeHtml(it.alt.ifEmpty { "image" })}]</i>", NotebookParagraph())
    }
})

/** The canonical HTML of a zone. Lists stay flat: the indent is a margin. */
internal fun paragraphsToHtml(lines: List<MarkdownLine>): String = buildString {
    var open: String? = null
    var expected = 0
    lines.forEach { (html, line) ->
        val list = if (line.number > 0) "ol" else if (line.bullet) "ul" else null
        if (open != null && (open != list || (list == "ol" && line.number != expected))) { append("</$open>"); open = null }
        if (list != null && open == null) {
            open = list
            append(if (line.number > 1) "<ol start=\"${line.number}\">" else "<$list>")
        }
        expected = line.number + 1
        val tag = if (list != null) "li" else if (line.heading > 0) "h${line.heading}" else if (line.quote) "blockquote" else "p"
        val css = listOfNotNull(
            if (line.align == 0) null else "text-align:${if (line.align == 1) "center" else "end"}",
            if (line.indent == 0) null else "margin-left:${line.indent * NotebookIndent}px",
        ).joinToString(";")
        append('<').append(tag)
        if (css.isNotEmpty()) append(" style=\"$css\"")
        append('>').append(html.ifEmpty { "<br>" }).append("</$tag>")
    }
    if (open != null) append("</$open>")
}
