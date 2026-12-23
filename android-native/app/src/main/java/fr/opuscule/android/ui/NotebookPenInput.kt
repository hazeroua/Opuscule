package fr.opuscule.android.ui

import android.os.Build
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import fr.opuscule.android.data.NotebookWidth

internal data class InkPoint(val position: Offset, val pressure: Float)

internal data class NotebookPenStroke(
    val tool: String,
    val color: String,
    val width: Int,
    val points: List<InkPoint>,
)

/** Tracks one contact by ID. Android may reorder pointer indices when a hand lands. */
internal class NotebookPenInput {
    private var activeId = MotionEvent.INVALID_POINTER_ID
    private var activeType = MotionEvent.TOOL_TYPE_UNKNOWN
    private var stroke: NotebookPenStroke? = null
    private val points = mutableListOf<InkPoint>()
    private var scrolling = false
    private var scrollCenter: Offset? = null

    fun onMotionEvent(
        event: MotionEvent,
        surfaceWidth: Int,
        surfaceHeight: Int,
        tool: String,
        color: String,
        width: Int,
        penOnly: Boolean,
        capture: (Boolean) -> Unit,
        preview: (NotebookPenStroke?) -> Unit,
        commit: (NotebookPenStroke) -> Unit,
        logicalWidth: Float = NotebookWidth,
        pan: (Offset) -> Unit = {},
    ): Boolean {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return false
        val scale = logicalWidth / surfaceWidth

        fun addSample(x: Float, y: Float, pressure: Float) {
            val position = Offset(
                x.coerceIn(0f, surfaceWidth.toFloat()) * scale,
                y.coerceIn(0f, surfaceHeight.toFloat()) * scale,
            )
            val previous = points.lastOrNull()?.position
            if (previous == null || (previous - position).getDistance() >= .9f) {
                val value = if (isPen(activeType) && pressure > 0) pressure.coerceAtMost(1f) else .5f
                points.add(InkPoint(position, value))
            }
        }

        fun addSamples(index: Int) {
            for (history in 0 until event.historySize) {
                addSample(
                    event.getHistoricalX(index, history),
                    event.getHistoricalY(index, history),
                    event.getHistoricalPressure(index, history),
                )
            }
            addSample(event.getX(index), event.getY(index), event.getPressure(index))
        }

        fun publish() {
            preview(stroke?.copy(points = points.toList()))
        }

        fun finish(cancelled: Boolean) {
            val complete = stroke?.copy(points = points.toList())
            reset()
            capture(false)
            preview(null)
            if (!cancelled && complete != null && complete.points.isNotEmpty()) commit(complete)
        }

        fun start(index: Int) {
            clearStroke()
            activeId = event.getPointerId(index)
            activeType = event.getToolType(index)
            val inverted = activeType == MotionEvent.TOOL_TYPE_ERASER
            val eraseButton = event.isButtonPressed(MotionEvent.BUTTON_STYLUS_SECONDARY)
            val selected = if (inverted || eraseButton) "eraser" else tool
            stroke = NotebookPenStroke(selected, color, width, emptyList())
            addSamples(index)
            capture(true)
            publish()
        }

        fun fingers(excluding: Int = -1): List<Int> = (0 until event.pointerCount).filter {
            it != excluding && event.getToolType(it) in listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_UNKNOWN)
        }.take(2)

        fun rawCenter(pair: List<Int>): Offset? {
            if (pair.size != 2) return null
            val (a, b) = pair
            // Screen coordinates stay stable when the underlying canvas scrolls.
            return Offset(
                (event.getX(a) + event.getX(b)) / 2 + event.rawX - event.x,
                (event.getY(a) + event.getY(b)) / 2 + event.rawY - event.y,
            )
        }

        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                val type = event.getToolType(index)
                // Passive pens are reported as fingers. The default drawing mode
                // accepts them, with a pen-only setting for active hardware.
                if (type == MotionEvent.TOOL_TYPE_MOUSE && event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) return false
                if (!penOnly || isPen(type) || type == MotionEvent.TOOL_TYPE_MOUSE) start(index)
                else capture(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val center = rawCenter(fingers())
                if (!isPen(activeType) && center != null && !scrolling) {
                    clearStroke()
                    scrolling = true
                    scrollCenter = center
                    capture(true)
                    preview(null)
                } else if (!scrolling && !isPen(activeType) && isPen(event.getToolType(index))) {
                    start(index)
                } else if (scrolling) {
                    scrollCenter = center
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrolling) {
                    val next = rawCenter(fingers())
                    val previous = scrollCenter
                    if (next != null && previous != null) pan(previous - next)
                    scrollCenter = next
                    return true
                }
                if (stroke == null) return true
                val activeIndex = event.findPointerIndex(activeId)
                if (activeIndex >= 0) {
                    addSamples(activeIndex)
                    publish()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (scrolling) {
                    scrollCenter = rawCenter(fingers(excluding = index))
                    if (event.actionMasked == MotionEvent.ACTION_UP) finish(cancelled = true)
                    return true
                }
                if (stroke != null && event.getPointerId(index) == activeId) {
                    val cancelled = Build.VERSION.SDK_INT >= 33 && (event.flags and MotionEvent.FLAG_CANCELED) != 0
                    if (!cancelled) addSamples(index)
                    finish(cancelled)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) finish(cancelled = true)
            }
            MotionEvent.ACTION_CANCEL -> finish(cancelled = true)
            else -> return false
        }
        // Keep the accepted event stream through its final UP/CANCEL even if
        // the pen lifted before a second contact.
        return true
    }

    fun reset() {
        clearStroke()
        scrolling = false
        scrollCenter = null
    }

    private fun clearStroke() {
        activeId = MotionEvent.INVALID_POINTER_ID
        activeType = MotionEvent.TOOL_TYPE_UNKNOWN
        stroke = null
        points.clear()
    }

    private fun isPen(type: Int): Boolean =
        type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
}
