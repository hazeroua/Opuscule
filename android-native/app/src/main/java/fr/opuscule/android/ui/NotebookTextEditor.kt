package fr.opuscule.android.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.Layout
import android.text.Spannable
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.AlignmentSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.UpdateLayout
import android.view.Gravity
import android.view.KeyEvent
import android.widget.EditText

/** Size of unformatted text, in sheet units. */
internal const val NotebookTextSize = 21

internal data class NotebookTextStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val family: String? = null,
    val size: Int = NotebookTextSize,
    val color: Int? = null,
)

/** [align]: 0 start, 1 center, 2 end. */
internal data class NotebookParagraph(
    val bullet: Boolean = false,
    val align: Int = 0,
    /** Position in a numbered list, 0 outside of one. */
    val number: Int = 0,
    val quote: Boolean = false,
    val indent: Int = 0,
    val heading: Int = 0,
) {
    val list get() = bullet || number > 0
}

/** One step of indentation, in sheet units. */
internal const val NotebookIndent = 26
private val headingSizes = listOf(NotebookTextSize, 32, 28, 24)
internal fun headingStyle(level: Int) = NotebookTextStyle(bold = level > 0, size = headingSizes[level])

internal data class NotebookTextState(val style: NotebookTextStyle, val paragraph: NotebookParagraph)

private val plainText = NotebookTextStyle()
private val typefaces = java.util.concurrent.ConcurrentHashMap<Triple<String?, Boolean, Boolean>, Typeface>()

private fun typefaceOf(style: NotebookTextStyle): Typeface = typefaces.getOrPut(Triple(style.family, style.bold, style.italic)) {
    val base = Typeface.create(style.family ?: "sans-serif", Typeface.NORMAL)
    if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, if (style.bold) 800 else 400, style.italic)
    else Typeface.create(base, (if (style.bold) Typeface.BOLD else 0) or (if (style.italic) Typeface.ITALIC else 0))
}

/** The only character span in a zone: one run, one complete style. */
internal class NotebookStyleSpan(val style: NotebookTextStyle) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) = apply(paint)

    override fun updateDrawState(paint: TextPaint) {
        apply(paint)
        style.color?.let { paint.color = it }
        if (style.underline) paint.isUnderlineText = true
        if (style.strike) paint.isStrikeThruText = true
        if (style.bold) {
            // Tablet system fonts often have a timid bold. A thin outline keeps it obvious.
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeWidth = paint.textSize * .022f
        }
    }

    private fun apply(paint: TextPaint) {
        // Relative to the base size, so text follows the sheet zoom.
        paint.textSize = paint.textSize * style.size / NotebookTextSize
        if (style.bold || style.italic || style.family != null) paint.typeface = typefaceOf(style)
    }
}

/** Indentation of one paragraph, with its bullet, number or quote bar. */
// UpdateLayout: without it, Android keeps the old line breaks when a paragraph becomes a list.
private class NotebookMarginSpan(val paragraph: NotebookParagraph, private val textSize: () -> Float) : LeadingMarginSpan, UpdateLayout {
    private val step get() = textSize() * NotebookIndent / NotebookTextSize
    override fun getLeadingMargin(first: Boolean): Int =
        (step * paragraph.indent + if (paragraph.list) textSize() * 1.3f else if (paragraph.quote) textSize() * .8f else 0f).toInt()
    override fun drawLeadingMargin(
        canvas: Canvas, paint: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
    ) {
        val style = paint.style
        val color = paint.color
        paint.style = Paint.Style.FILL
        val left = x + dir * step * paragraph.indent
        if (paragraph.quote && !paragraph.list) {
            paint.color = 0xffb9a9dd.toInt()
            canvas.drawRect(left, top.toFloat(), left + dir * textSize() * .16f, bottom.toFloat(), paint)
        } else if (paragraph.list && (text as Spanned).getSpanStart(this) == start) {
            paint.color = 0xff6041ac.toInt()
            if (paragraph.bullet) canvas.drawCircle(left + dir * textSize() * .6f, baseline - textSize() * .33f, textSize() * .14f, paint)
            else {
                val label = "${paragraph.number}."
                val size = paint.textSize
                paint.textSize = textSize()
                canvas.drawText(label, left + textSize() * 1.1f - paint.measureText(label), baseline.toFloat(), paint)
                paint.textSize = size
            }
        }
        paint.style = style
        paint.color = color
    }
}

private fun <T : Any> Spanned.kept(kind: Class<T>, start: Int, end: Int, same: (T) -> Boolean) =
    getSpans(start, end, kind).any { getSpanStart(it) == start && getSpanEnd(it) == end && same(it) }

/** Indentation, bullets and alignment of the paragraphs [from]..[to], the first one starting at [offset]. */
private fun Spannable.putParagraphs(paragraphs: List<NotebookParagraph>, textSize: () -> Float, from: Int = 0, to: Int = paragraphs.lastIndex, offset: Int = 0) {
    var start = offset
    for (index in from..to) {
        val paragraph = paragraphs[index]
        val end = indexOf('\n', start).let { if (it < 0) length else it + 1 }
        if (end > start) {
            if ((paragraph.list || paragraph.quote || paragraph.indent > 0) && !(kept(NotebookMarginSpan::class.java, start, end) { it.paragraph == paragraph }))
                setSpan(NotebookMarginSpan(paragraph, textSize), start, end, Spanned.SPAN_PARAGRAPH)
            if (paragraph.align != 0 && !kept(NotebookAlignSpan::class.java, start, end) { it.align == paragraph.align }) setSpan(NotebookAlignSpan(paragraph.align), start, end, Spanned.SPAN_PARAGRAPH)
        }
        start = end
    }
}

/** Lines of a text exactly as a zone breaks them, without any view: works on every thread. */
internal fun notebookLines(html: String, width: Int, textSize: Float): Layout {
    val content = notebookFromHtml(html)
    (content.text as Spannable).putParagraphs(content.paragraphs, { textSize })
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    paint.textSize = textSize
    paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL).let { if (Build.VERSION.SDK_INT >= 28) Typeface.create(it, 400, false) else it }
    return StaticLayout.Builder.obtain(content.text, 0, content.text.length, paint, width).setIncludePad(false).setLineSpacing(0f, 1.3f)
        .apply { if (Build.VERSION.SDK_INT >= 28) setUseLineSpacingFromFallbacks(true) }.build()
}

private class NotebookAlignSpan(val align: Int) : AlignmentSpan.Standard(
    if (align == 1) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_OPPOSITE,
), UpdateLayout

private fun styleChange(change: (NotebookTextStyle) -> NotebookTextStyle) = change
private val boldRule = styleChange { it.copy(bold = true) }
private val italicRule = styleChange { it.copy(italic = true) }
private val typedRules = mapOf(
    '*' to listOf(Regex("""(?<!\*)\*\*([^*\s](?:[^*]*[^*\s])?)\*\*$""") to boldRule, Regex("""(?<!\*)\*([^*\s](?:[^*]*[^*\s])?)\*$""") to italicRule),
    '_' to listOf(Regex("""(?<![\p{L}\p{N}_])__([^_\s](?:[^_]*[^_\s])?)__$""") to boldRule, Regex("""(?<![\p{L}\p{N}_])_([^_\s](?:[^_]*[^_\s])?)_$""") to italicRule),
    '~' to listOf(Regex("""~~([^~\s](?:[^~]*[^~\s])?)~~$""") to styleChange { it.copy(strike = true) }),
    '`' to listOf(Regex("""(?<!`)`([^`]+)`$""") to styleChange { it.copy(family = "monospace") }),
)

/** Styles covering [start, end), one entry per character. */
internal fun Spanned.notebookStyles(start: Int, end: Int): MutableList<NotebookTextStyle> {
    val styles = MutableList(end - start) { plainText }
    getSpans(start, end, NotebookStyleSpan::class.java).forEach { span ->
        for (index in maxOf(start, getSpanStart(span)) until minOf(end, getSpanEnd(span))) styles[index - start] = span.style
    }
    return styles
}

/** Replaces the styles from [start] and merges equal neighbours into single runs. */
internal fun Spannable.putNotebookStyles(start: Int, styles: List<NotebookTextStyle>) {
    val end = start + styles.size
    if (end <= start) return
    val touched = getSpans((start - 1).coerceAtLeast(0), (end + 1).coerceAtMost(length), NotebookStyleSpan::class.java)
    val from = minOf(start, touched.minOfOrNull(::getSpanStart) ?: start)
    val to = maxOf(end, touched.maxOfOrNull(::getSpanEnd) ?: end)
    val all = notebookStyles(from, to)
    styles.forEachIndexed { index, style -> all[start - from + index] = style }
    touched.forEach(::removeSpan)
    var run = 0
    for (index in 1..all.size) {
        if (index < all.size && all[index] == all[run]) continue
        if (all[run] != plainText) setSpan(NotebookStyleSpan(all[run]), from + run, from + index, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        run = index
    }
}

/**
 * Text field of one zone. The toolbar works like a word processor: with a caret
 * it sets the style of the next characters, with a selection it restyles it.
 */
internal class NotebookTextEditor(context: Context) : EditText(context) {
    var onState: (NotebookTextState) -> Unit = {}
    var onHtml: (String) -> Unit = {}
    /** Undone and redone with the rest of the page, not by the field: "undo" or "redo". */
    var onHistory: ((String) -> Unit)? = null
    /** Changes with the same step are undone together; an empty one stands alone. */
    var step = ""
        private set
    var revision = 0
    private var word = 0
    private var shown = ""
    /** What each paragraph was last written as, null once it changed: a letter costs its own paragraph only. */
    private val written = mutableListOf<String?>(null)
    private var visibleTop = 0f
    private var visibleBottom = Float.MAX_VALUE

    // EditText's constructor already reports selections, before these fields exist.
    private var ready = false
    private var changing = false
    private var typing = plainText
    private var typingAt = -1
    private var paragraphs = mutableListOf(NotebookParagraph())
    private var changeStart = 0
    private var changeCount = 0
    private var replaced = ""
    private var replacedStyles = emptyList<NotebookTextStyle>()

    init {
        setEditableFactory(object : Editable.Factory() { override fun newEditable(source: CharSequence): Editable = NotebookZoneText(source) })
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setTextColor(android.graphics.Color.rgb(36, 35, 43))
        setHintTextColor(android.graphics.Color.rgb(107, 103, 122))
        typeface = typefaceOf(plainText)
        paintFlags = paintFlags or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
        gravity = Gravity.TOP or Gravity.START
        isSingleLine = false
        includeFontPadding = false
        setHorizontallyScrolling(false)
        setLineSpacing(0f, 1.3f)
        setPadding(0, 0, 0, 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                if (!ready) return
                changing = true
                replaced = s.substring(start, start + count)
                replacedStyles = (s as Spanned).notebookStyles(start, start + count)
            }
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                changeStart = start
                changeCount = count
            }
            override fun afterTextChanged(s: Editable) { if (ready) textChanged(s) }
        })
        ready = true
    }

    fun load(html: String) {
        ready = false
        val content = notebookFromHtml(html)
        paragraphs = content.paragraphs.toMutableList()
        forgetWritten()
        (content.text as Spannable).putParagraphs(paragraphs, ::getTextSize)
        setText(content.text, BufferType.EDITABLE)
        typing = if (length() == 0) plainText else caretStyle(length())
        typingAt = -1
        shown = html()
        ready = true
    }

    /** Only the lines between these heights are drawn, in pixels of the view. */
    fun show(top: Float, bottom: Float) {
        if (top == visibleTop && bottom == visibleBottom) return
        visibleTop = top
        visibleBottom = bottom
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(-textSize, visibleTop, width + textSize, visibleBottom)
        super.onDraw(canvas)
        canvas.restore()
    }

    private fun forgetWritten() { written.clear(); repeat(paragraphs.size) { written.add(null) } }

    /** Shows an earlier or later version, with the caret where it differs. */
    fun restore(html: String) {
        val before = text.toString()
        load(html)
        val after = text.toString()
        setSelection((after.length - before.commonSuffixWith(after).length).coerceAtLeast(before.commonPrefixWith(after).length))
        publish()
    }

    private fun emit(step: String = "") {
        val next = html()
        if (next == shown) return
        shown = next
        this.step = step
        onHtml(next)
    }

    private fun textChanged(text: Editable) {
        val start = changeStart
        val inserted = text.substring(start, start + changeCount)
        val old = replaced
        val oldStyles = replacedStyles
        // Keyboards rewrite the whole word being composed. Only its new letters take the current style.
        val prefix = old.commonPrefixWith(inserted).length
        val suffix = old.drop(prefix).commonSuffixWith(inserted.drop(prefix)).length
        val appended = prefix == old.length
        if (inserted.drop(prefix).any(Char::isWhitespace)) word++
        val step = if (inserted.length < old.length) "delete" else "word$word"
        val correction = oldStyles.getOrNull(prefix) ?: oldStyles.lastOrNull() ?: typing
        text.putNotebookStyles(start, inserted.indices.map { index ->
            when {
                index < prefix -> oldStyles[index]
                index >= inserted.length - suffix -> oldStyles[old.length - (inserted.length - index)]
                appended -> typing
                else -> correction
            }
        })

        val at = paragraphAt(start)
        val removed = old.count { it == '\n' }
        val added = inserted.count { it == '\n' }
        repeat(removed) { if (at + 1 < paragraphs.size) { paragraphs.removeAt(at + 1); written.removeAt(at + 1) } }
        repeat(added) { paragraphs.add(at + 1, paragraphs[at]); written.add(at + 1, null) }
        written[at] = null
        val enter = inserted == "\n" && old.isEmpty()
        val special = paragraphs[at].list || paragraphs[at].quote || paragraphs[at].indent > 0
        if (enter && special && (start == 0 || text[start - 1] == '\n') && (start + 1 == text.length || text[start + 1] == '\n')) {
            // Enter on an empty item leaves the list.
            paragraphs[at] = NotebookParagraph(align = paragraphs[at].align)
            text.delete(start, start + 1)
            return
        }
        if (enter && paragraphs[at].heading > 0 && (start + 1 == text.length || text[start + 1] == '\n')) {
            // A title is a single line: what follows is ordinary text.
            paragraphs[at + 1] = paragraphs[at + 1].copy(heading = 0)
            typing = plainText
        }
        if (old.isEmpty() && inserted.length > 3 && looksLikeMarkdown(inserted)) {
            insertMarkdown(start, start + changeCount, inserted)
            return
        }
        // Typed one letter at a time, even when the keyboard rewrites the word being composed.
        if (inserted.length == prefix + 1 && appended && typedMarkdown(text, start + changeCount, inserted.last())) return
        if (renumber()) renderParagraphs(text) else renderParagraphs(text, at - 1, at + added + 1)
        if (changeCount == 0 && text.isNotEmpty()) typing = caretStyle(selectionStart.coerceAtLeast(0))
        typingAt = selectionStart
        changing = false
        publish()
        emit(step)
    }

    private fun paragraphAt(offset: Int): Int {
        val text = text
        var count = 0
        for (index in 0 until offset) if (text[index] == '\n') count++
        return count.coerceAtMost(paragraphs.lastIndex)
    }

    /** Items follow each other; the first one of a list keeps its number. True when one changed. */
    private fun renumber(): Boolean {
        var changed = false
        val last = mutableMapOf<Int, Int>()
        paragraphs.forEachIndexed { index, paragraph ->
            last.keys.removeAll { it > paragraph.indent || (it == paragraph.indent && paragraph.number == 0) }
            if (paragraph.number > 0) {
                val number = last[paragraph.indent]?.plus(1) ?: paragraph.number
                if (number != paragraph.number) { paragraphs[index] = paragraph.copy(number = number); changed = true }
                last[paragraph.indent] = number
            }
        }
        return changed
    }

    /** Markdown typed by hand takes effect as soon as it is complete. */
    private fun typedMarkdown(text: Editable, caret: Int, last: Char): Boolean {
        val lineStart = text.lastIndexOf('\n', caret - 1) + 1
        val line = text.substring(lineStart, caret)
        val index = paragraphAt(lineStart)
        if (last == ' ') {
            val current = paragraphs[index]
            if (current != NotebookParagraph(align = current.align)) return false
            val marker = line.dropLast(1)
            val number = Regex("(\\d{1,3})[.)]").matchEntire(marker)?.groupValues?.get(1)?.toInt() ?: 0
            val box = when (marker) { "[]", "[ ]", "- [ ]" -> "☐ "; "[x]", "- [x]" -> "☑ "; else -> null }
            val next = when {
                marker in listOf("#", "##", "###") -> current.copy(heading = marker.length)
                marker == "-" || marker == "*" || marker == "+" -> current.copy(bullet = true)
                marker == ">" -> current.copy(quote = true)
                number > 0 -> current.copy(number = number)
                box != null -> current
                else -> return false
            }
            if (box != null) { text.replace(lineStart, caret, box); return true }
            paragraphs[index] = next
            text.delete(lineStart, caret)
            if (next.heading > 0) setHeading(next.heading, "delete")
            return true
        }
        val rule = typedRules[last] ?: return false
        val (match, change) = rule.firstNotNullOfOrNull { (pattern, change) -> pattern.find(line)?.let { it to change } } ?: return false
        val inside = match.groupValues[1]
        val mark = (match.value.length - inside.length) / 2
        val from = lineStart + match.range.first
        val before = typing
        text.delete(caret - mark, caret)
        text.delete(from, from + mark)
        text.putNotebookStyles(from, text.notebookStyles(from, from + inside.length).map(change))
        written[index] = null
        setSelection(from + inside.length)
        typing = before
        typingAt = selectionStart
        publish()
        emit("delete")
        return true
    }

    /** Replaces raw Markdown between two offsets by formatted text. */
    private fun insertMarkdown(start: Int, end: Int, markdown: String) {
        val content = notebookFromHtml(markdownToZoneHtml(markdown))
        ready = false
        val index = paragraphAt(start)
        val fresh = start == 0 || text[start - 1] == '\n'
        val removed = text.subSequence(start, end).count { it == '\n' }
        repeat(removed) { if (index + 1 < paragraphs.size) paragraphs.removeAt(index + 1) }
        text.replace(start, end, content.text.toString())
        val styles = content.text.notebookStyles(0, content.text.length)
        text.putNotebookStyles(start, styles)
        if (fresh) paragraphs[index] = content.paragraphs[0]
        paragraphs.addAll(index + 1, content.paragraphs.drop(1))
        forgetWritten()
        ready = true
        renderParagraphs(text)
        setSelection((start + content.text.length).coerceAtMost(length()))
        typing = plainText
        typingAt = selectionStart
        changing = false
        publish()
        emit()
    }

    /** Reads the raw text of the whole zone as Markdown. */
    fun convertMarkdown() = insertMarkdown(0, length(), text.toString())

    fun setHeading(level: Int, step: String = "") {
        val text = text
        paragraphRange().forEach { index ->
            val start = lineStart(index)
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val base = headingStyle(level)
            text.putNotebookStyles(start, text.notebookStyles(start, end).map { it.copy(bold = base.bold, size = base.size) })
            paragraphs[index] = NotebookParagraph(align = paragraphs[index].align, heading = level)
            written[index] = null
        }
        typing = typing.copy(bold = level > 0, size = headingStyle(level).size)
        typingAt = selectionStart
        renderParagraphs(text)
        publish()
        emit(step)
    }

    private fun lineStart(paragraph: Int): Int {
        var start = 0
        repeat(paragraph) { start = text.indexOf('\n', start) + 1 }
        return start
    }

    fun html(): String {
        val text = text
        var start = 0
        return paragraphsToHtml(paragraphs.mapIndexed { index, paragraph ->
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val line = written[index] ?: notebookLineToHtml(text, start, end, paragraph).also { written[index] = it }
            start = (end + 1).coerceAtMost(text.length)
            MarkdownLine(line, paragraph)
        })
    }

    private fun caretStyle(at: Int): NotebookTextStyle {
        val text = text
        val index = if (at > 0 && (text[at - 1] != '\n' || at == text.length || text[at] == '\n')) at - 1 else at
        return if (index in text.indices) text.notebookStyles(index, index + 1).first() else typing
    }

    private fun paragraphRange(): IntRange {
        val start = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
        // A selection ending right after a line break does not include the next paragraph.
        val end = maxOf(selectionStart, selectionEnd).let { if (it > start && text[it - 1] == '\n') it - 1 else it }.coerceAtLeast(start)
        return paragraphAt(start)..paragraphAt(end)
    }

    fun state(): NotebookTextState {
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        val style = if (start < 0 || start == end) typing else text.notebookStyles(start, end).let { styles ->
            styles.first().copy(
                bold = styles.all { it.bold }, italic = styles.all { it.italic },
                underline = styles.all { it.underline }, strike = styles.all { it.strike },
            )
        }
        val range = paragraphRange()
        return NotebookTextState(style, paragraphs[range.first].copy(bullet = range.all { paragraphs[it].bullet }))
    }

    private fun publish() = onState(state())

    fun applyStyle(change: (NotebookTextStyle) -> NotebookTextStyle) {
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        if (start < 0 || start == end) {
            typing = change(typing)
            typingAt = selectionStart
        } else {
            text.putNotebookStyles(start, text.notebookStyles(start, end).map(change))
            paragraphRange().forEach { written[it] = null }
            emit()
        }
        publish()
    }

    fun toggleBold() = state().style.bold.let { on -> applyStyle { it.copy(bold = !on) } }
    fun toggleItalic() = state().style.italic.let { on -> applyStyle { it.copy(italic = !on) } }
    fun toggleUnderline() = state().style.underline.let { on -> applyStyle { it.copy(underline = !on) } }
    fun toggleStrike() = state().style.strike.let { on -> applyStyle { it.copy(strike = !on) } }

    fun applyParagraph(change: (NotebookParagraph) -> NotebookParagraph) {
        paragraphRange().forEach { paragraphs[it] = change(paragraphs[it]); written[it] = null }
        renumber()
        renderParagraphs(text)
        publish()
        emit()
    }

    fun toggleBullets() = state().paragraph.bullet.let { on -> applyParagraph { it.copy(bullet = !on, number = 0) } }
    fun toggleNumbers() = state().paragraph.number.let { on -> applyParagraph { it.copy(number = if (on > 0) 0 else 1, bullet = false) } }
    fun toggleQuote() = state().paragraph.quote.let { on -> applyParagraph { it.copy(quote = !on) } }

    private fun renderParagraphs(text: Editable, first: Int = 0, last: Int = paragraphs.lastIndex) {
        val from = first.coerceAtLeast(0)
        val to = last.coerceAtMost(paragraphs.lastIndex)
        val start = lineStart(from)
        var end = start
        // What each paragraph of the range should have, by its start: spans already right stay, the layout has nothing to redo.
        val wanted = HashMap<Int, Pair<Int, NotebookParagraph>>()
        for (index in from..to) {
            val next = text.indexOf('\n', end).let { if (it < 0) text.length else it + 1 }
            if (next > end) wanted[end] = next to paragraphs[index]
            end = next
        }
        val seen = HashSet<Pair<Int, Boolean>>()
        fun right(span: Any): Boolean {
            val at = text.getSpanStart(span)
            val (until, paragraph) = wanted[at] ?: return false
            val margin = span is NotebookMarginSpan
            return text.getSpanEnd(span) == until && (if (span is NotebookMarginSpan) span.paragraph == paragraph && (paragraph.list || paragraph.quote || paragraph.indent > 0)
                else (span as NotebookAlignSpan).align == paragraph.align) && seen.add(at to margin)
        }
        // The paragraph just before ends where this range starts: it is not part of it.
        fun inside(span: Any) = text.getSpanStart(span) >= start && (text.getSpanStart(span) < end || end == text.length)
        (text.getSpans(start, end, NotebookMarginSpan::class.java).toList<Any>() + text.getSpans(start, end, NotebookAlignSpan::class.java))
            .filter { inside(it) && !right(it) }.forEach(text::removeSpan)
        text.putParagraphs(paragraphs, ::getTextSize, from, to, start)
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        if (!ready || changing || start < 0) return
        // Moving the caret adopts the surrounding style; staying put keeps the one just chosen.
        if (start == end && start != typingAt) {
            typing = caretStyle(start)
            typingAt = start
        }
        publish()
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        notebookHistoryKey(event)?.let { action -> onHistory?.let { it(action); return true } }
        if (event.isCtrlPressed && !event.isAltPressed) when (keyCode) {
            KeyEvent.KEYCODE_B -> { toggleBold(); return true }
            KeyEvent.KEYCODE_I -> { toggleItalic(); return true }
            KeyEvent.KEYCODE_U -> { toggleUnderline(); return true }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        val history = onHistory
        if (history != null && (id == android.R.id.undo || id == android.R.id.redo)) {
            history(if (id == android.R.id.undo) "undo" else "redo")
            return true
        }
        return super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)
    }
}
