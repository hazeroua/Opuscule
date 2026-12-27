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
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.AlignmentSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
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
internal data class NotebookParagraph(val bullet: Boolean = false, val align: Int = 0)
internal data class NotebookTextState(val style: NotebookTextStyle, val paragraph: NotebookParagraph)

private val plainText = NotebookTextStyle()
private val typefaces = mutableMapOf<Triple<String?, Boolean, Boolean>, Typeface>()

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

private class NotebookBulletSpan(private val textSize: () -> Float) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean): Int = (textSize() * 1.15f).toInt()
    override fun drawLeadingMargin(
        canvas: Canvas, paint: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
    ) {
        if ((text as Spanned).getSpanStart(this) != start) return
        val style = paint.style
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x + dir * textSize() * .5f, baseline - textSize() * .33f, textSize() * .14f, paint)
        paint.style = style
    }
}

private class NotebookAlignSpan(align: Int) : AlignmentSpan.Standard(
    if (align == 1) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_OPPOSITE,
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
        setText(content.text, BufferType.EDITABLE)
        renderParagraphs(text)
        typing = if (length() == 0) plainText else caretStyle(length())
        typingAt = -1
        ready = true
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
        val correction = oldStyles.getOrNull(prefix) ?: oldStyles.lastOrNull() ?: typing
        text.putNotebookStyles(start, inserted.indices.map { index ->
            when {
                index < prefix -> oldStyles[index]
                index >= inserted.length - suffix -> oldStyles[old.length - (inserted.length - index)]
                appended -> typing
                else -> correction
            }
        })

        val at = text.subSequence(0, start).count { it == '\n' }.coerceAtMost(paragraphs.lastIndex)
        repeat(old.count { it == '\n' }) { if (at + 1 < paragraphs.size) paragraphs.removeAt(at + 1) }
        repeat(inserted.count { it == '\n' }) { paragraphs.add(at + 1, paragraphs[at]) }
        val endsList = inserted == "\n" && old.isEmpty() && paragraphs[at].bullet && (start == 0 || text[start - 1] == '\n')
        if (endsList) {
            paragraphs[at] = paragraphs[at].copy(bullet = false)
            text.delete(start, start + 1)
            return
        }
        renderParagraphs(text)
        if (changeCount == 0 && text.isNotEmpty()) typing = caretStyle(selectionStart.coerceAtLeast(0))
        typingAt = selectionStart
        changing = false
        publish()
        onHtml(html())
    }

    fun html(): String = notebookToHtml(text, paragraphs)

    private fun caretStyle(at: Int): NotebookTextStyle {
        val text = text
        val index = if (at > 0 && (text[at - 1] != '\n' || at == text.length || text[at] == '\n')) at - 1 else at
        return if (index in text.indices) text.notebookStyles(index, index + 1).first() else typing
    }

    private fun paragraphRange(): IntRange {
        val text = text
        val start = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
        // A selection ending right after a line break does not include the next paragraph.
        val end = maxOf(selectionStart, selectionEnd).let { if (it > start && text[it - 1] == '\n') it - 1 else it }.coerceAtLeast(start)
        fun paragraphAt(offset: Int) = text.subSequence(0, offset).count { it == '\n' }.coerceAtMost(paragraphs.lastIndex)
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
            onHtml(html())
        }
        publish()
    }

    fun toggleBold() = state().style.bold.let { on -> applyStyle { it.copy(bold = !on) } }
    fun toggleItalic() = state().style.italic.let { on -> applyStyle { it.copy(italic = !on) } }
    fun toggleUnderline() = state().style.underline.let { on -> applyStyle { it.copy(underline = !on) } }
    fun toggleStrike() = state().style.strike.let { on -> applyStyle { it.copy(strike = !on) } }

    fun applyParagraph(change: (NotebookParagraph) -> NotebookParagraph) {
        paragraphRange().forEach { paragraphs[it] = change(paragraphs[it]) }
        renderParagraphs(text)
        publish()
        onHtml(html())
    }

    fun toggleBullets() = state().paragraph.bullet.let { on -> applyParagraph { it.copy(bullet = !on) } }

    private fun renderParagraphs(text: Editable) {
        (text.getSpans(0, text.length, NotebookBulletSpan::class.java).toList<Any>() +
            text.getSpans(0, text.length, NotebookAlignSpan::class.java)).forEach(text::removeSpan)
        if (paragraphs.all { it == NotebookParagraph() }) return
        var start = 0
        paragraphs.forEach { paragraph ->
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
            if (end > start) {
                if (paragraph.bullet) text.setSpan(NotebookBulletSpan(::getTextSize), start, end, Spanned.SPAN_PARAGRAPH)
                if (paragraph.align != 0) text.setSpan(NotebookAlignSpan(paragraph.align), start, end, Spanned.SPAN_PARAGRAPH)
            }
            start = end
        }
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
        if (event.isCtrlPressed && !event.isAltPressed) when (keyCode) {
            KeyEvent.KEYCODE_B -> { toggleBold(); return true }
            KeyEvent.KEYCODE_I -> { toggleItalic(); return true }
            KeyEvent.KEYCODE_U -> { toggleUnderline(); return true }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onTextContextMenuItem(id: Int): Boolean =
        super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)
}
