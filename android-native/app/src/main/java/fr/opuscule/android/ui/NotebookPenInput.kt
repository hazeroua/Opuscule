package fr.opuscule.android.ui

import android.os.Build
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset

internal data class InkPoint(val position: Offset, val pressure: Float)

internal data class NotebookPenStroke(
    val tool: String,
    val color: String,
    val width: Int,
    val opacity: Float,
    val points: List<InkPoint>,
)

internal data class NotebookTransform(val pan: Offset, val zoom: Float, val pivot: Offset)

internal fun defaultInkOpacity(tool: String): Float = when (tool) {
    "highlighter" -> .33f
    "pencil" -> .62f
    "eraser" -> .24f
    else -> 1f
}

internal fun isShapeTool(tool: String): Boolean = tool == "line" || tool == "circle" || tool == "rectangle"

/** Tracks one contact by ID. Android may reorder pointer indices when a hand lands. */
internal class NotebookPenInput {
    private var activeId = MotionEvent.INVALID_POINTER_ID
    private var activeType = MotionEvent.TOOL_TYPE_UNKNOWN
    private var stroke: NotebookPenStroke? = null
    private val points = mutableListOf<InkPoint>()
    private var scrolling = false
    val drawing: Boolean get() = stroke != null
    val activePointer: Int get() = activeId
    /** One finger is moving the sheet, so releasing it may start a fling. */
    val panning: Boolean get() = lastTouch != null && !scrolling && stroke == null
    private var lastTouch: Offset? = null
    private data class Fingers(val center: Offset, val span: Float)
    private var lastFingers: Fingers? = null

    fun onMotionEvent(
        event: MotionEvent,
        toPage: (Offset) -> Offset,
        tool: String,
        color: String,
        width: Int,
        penOnly: Boolean,
        capture: (Boolean) -> Unit,
        preview: (NotebookPenStroke?) -> Unit,
        commit: (NotebookPenStroke) -> Unit,
        opacity: Float = defaultInkOpacity(tool),
        canDraw: Boolean = true,
        transform: (NotebookTransform) -> Unit = {},
    ): Boolean {
        fun addSample(x: Float, y: Float, pressure: Float) {
            val position = toPage(Offset(x, y))
            val previous = points.lastOrNull()?.position
            if (previous == null || (previous - position).getDistance() >= .9f) {
                val value = if (isPen(activeType) && pressure > 0) pressure.coerceAtMost(1f) else .5f
                val point = InkPoint(position, value)
                if (stroke?.tool?.let(::isShapeTool) == true && points.size == 2) points[1] = point else points.add(point)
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

        // The live stroke shares the growing list: copying it for every sample
        // would make long strokes slower and slower.
        fun publish() = preview(stroke)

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
            stroke = NotebookPenStroke(selected, color, width, if (selected == "eraser") .24f else opacity, points)
            addSamples(index)
            capture(true)
            publish()
        }

        fun fingers(excluding: Int = -1): List<Int> = (0 until event.pointerCount).filter {
            it != excluding && event.getToolType(it) in listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_UNKNOWN)
        }.take(2)

        fun fingerPair(pair: List<Int>): Fingers? {
            if (pair.size != 2) return null
            val (a, b) = pair
            val first = Offset(event.getX(a), event.getY(a))
            val second = Offset(event.getX(b), event.getY(b))
            val local = (first + second) / 2f
            return Fingers(local, (first - second).getDistance())
        }

        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                val type = event.getToolType(index)
                if (type == MotionEvent.TOOL_TYPE_MOUSE && event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) return false
                if (canDraw && (!penOnly || isPen(type) || type == MotionEvent.TOOL_TYPE_MOUSE)) start(index)
                else {
                    if (!isPen(type)) lastTouch = Offset(event.x, event.y)
                    capture(true)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val pair = fingerPair(fingers())
                if (!isPen(activeType) && pair != null && !scrolling) {
                    clearStroke()
                    scrolling = true
                    lastFingers = pair
                    capture(true)
                    preview(null)
                } else if (canDraw && !scrolling && !isPen(activeType) && isPen(event.getToolType(index))) {
                    start(index)
                } else if (scrolling) {
                    lastFingers = pair
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrolling) {
                    val next = fingerPair(fingers())
                    val previous = lastFingers
                    if (next != null && previous != null) {
                        val zoom = if (previous.span > 12f && next.span > 12f) next.span / previous.span else 1f
                        val pan = previous.center - next.center
                        transform(NotebookTransform(pan, zoom, previous.center))
                    }
                    lastFingers = next
                    return true
                }
                if (stroke == null) {
                    val next = Offset(event.x, event.y)
                    val previous = lastTouch
                    if (previous != null) {
                        val pan = previous - next
                        transform(NotebookTransform(pan, 1f, previous))
                    }
                    lastTouch = next
                    return true
                }
                val activeIndex = event.findPointerIndex(activeId)
                if (activeIndex >= 0) {
                    addSamples(activeIndex)
                    publish()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (scrolling) {
                    lastFingers = fingerPair(fingers(excluding = index))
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
        lastFingers = null
        lastTouch = null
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
