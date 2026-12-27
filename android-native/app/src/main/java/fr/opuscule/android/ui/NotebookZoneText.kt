package fr.opuscule.android.ui

import android.text.Editable
import android.text.SpanWatcher
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher

private const val LayoutWatcher = "android.text.DynamicLayout\$ChangeWatcher"

/**
 * Text of a zone that can hold thousands of styled words.
 *
 * Each letter shifts every style after it, and Android's layout breaks the lines of each of them again: seconds
 * per letter in a long note. The change of text already lays out the paragraphs it touches, so the layout is not
 * told about styles that only moved; those that grew or shrank still reach it. It is recognised by name, as it is not public; under another name nothing is filtered.
 */
internal class NotebookZoneText(source: CharSequence) : SpannableStringBuilder(source) {
    private class Quiet(val watcher: Any, private val replacing: () -> Boolean) : TextWatcher, SpanWatcher {
        private val text = watcher as TextWatcher
        private val spans = watcher as SpanWatcher
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = text.beforeTextChanged(s, start, count, after)
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = text.onTextChanged(s, start, before, count)
        override fun afterTextChanged(s: Editable?) = text.afterTextChanged(s)
        override fun onSpanAdded(text: Spannable?, what: Any?, start: Int, end: Int) = spans.onSpanAdded(text, what, start, end)
        override fun onSpanRemoved(text: Spannable?, what: Any?, start: Int, end: Int) = spans.onSpanRemoved(text, what, start, end)
        override fun onSpanChanged(text: Spannable?, what: Any?, ostart: Int, oend: Int, nstart: Int, nend: Int) {
            if (!replacing() || nend - nstart != oend - ostart) spans.onSpanChanged(text, what, ostart, oend, nstart, nend)
        }
    }

    private var depth = 0

    override fun replace(start: Int, end: Int, tb: CharSequence?, tbstart: Int, tbend: Int): SpannableStringBuilder {
        depth++
        try { return super.replace(start, end, tb, tbstart, tbend) } finally { depth-- }
    }

    private fun isLayout(what: Any?) = what is TextWatcher && what is SpanWatcher && what.javaClass.name == LayoutWatcher
    private fun stored(what: Any?): Any? =
        if (isLayout(what)) super.getSpans(0, length, Quiet::class.java).firstOrNull { it.watcher === what } ?: what else what

    override fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {
        val known = stored(what)
        super.setSpan(if (known === what && isLayout(what)) Quiet(what!!) { depth > 0 } else known, start, end, flags)
    }
    override fun removeSpan(what: Any?) = super.removeSpan(stored(what))
    override fun getSpanStart(what: Any?): Int = super.getSpanStart(stored(what))
    override fun getSpanEnd(what: Any?): Int = super.getSpanEnd(stored(what))
    override fun getSpanFlags(what: Any?): Int = super.getSpanFlags(stored(what))

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any?> getSpans(queryStart: Int, queryEnd: Int, kind: Class<T>?): Array<T> {
        // A new layout looks for the previous ones to dismiss them.
        if (kind?.name != LayoutWatcher) return super.getSpans(queryStart, queryEnd, kind)
        val found = super.getSpans(queryStart, queryEnd, Quiet::class.java)
        val result = java.lang.reflect.Array.newInstance(kind, found.size) as Array<T>
        found.forEachIndexed { index, quiet -> (result as Array<Any?>)[index] = quiet.watcher }
        return result
    }
}
