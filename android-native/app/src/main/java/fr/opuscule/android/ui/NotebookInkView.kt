package fr.opuscule.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import androidx.input.motionprediction.MotionEventPredictor
import org.json.JSONArray

/** Where the sheet currently is on screen. */
internal data class InkFrame(val origin: Offset, val scale: Float, val width: Float, val height: Float) {
    fun toPage(point: Offset): Offset {
        val page = (point - origin) / scale
        return Offset(page.x.coerceIn(0f, width), page.y.coerceIn(0f, height))
    }

    /** A pen landing beside the paper must not leave a dot on its edge. */
    fun contains(event: MotionEvent): Boolean {
        val point = Offset(event.getX(event.actionIndex), event.getY(event.actionIndex))
        return toPage(point) == (point - origin) / scale
    }
}

/**
 * Receives the pen and shows the stroke being drawn.
 *
 * Three delays separate a pen from its trace. Android groups samples per frame:
 * [requestUnbufferedDispatch] delivers them as they arrive. A frame then goes
 * through the whole UI pipeline: an opaque pen skips it by writing in the front
 * buffer. Other tools need a full redraw, so they rely on motion prediction.
 */
@SuppressLint("ViewConstructor")
internal class NotebookInkView(context: Context, instant: Boolean) : FrameLayout(context) {
    var tool = "pen"
    var color = "#25232d"
    var strokeWidth = 4
    var opacity = 1f
    var penOnly = true
    /** What a held pen button asks for as the pen lands; see [PenButtons.land]. */
    var heldTool: () -> String? = { null }
    var frame: () -> InkFrame = { InkFrame(Offset.Zero, 1f, 1f, 1f) }
    var onStroke: (NotebookPenStroke) -> Boolean = { false }
    var onTransform: (NotebookTransform) -> Unit = {}
    var onTouchStart: () -> Unit = {}
    var onFling: (Offset) -> Unit = {}

    private val input = NotebookPenInput()
    private val wet = WetInk(context)
    private val front = if (instant && Build.VERSION.SDK_INT >= 33) FrontInk(context) else null
    private val predictor = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    private var velocity: VelocityTracker? = null
    private var shownStrokes: JSONArray? = null
    private var awaitingStroke = false
    private var usingFront = false
    private var held: String? = null
    private val clearFront = Runnable { front?.clear() }

    init {
        front?.let { addView(it.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
        addView(wet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Called in the same frame as the sheet receives its new strokes. */
    fun strokesShown(strokes: JSONArray) {
        if (shownStrokes === strokes) return
        shownStrokes = strokes
        if (!awaitingStroke) return
        awaitingStroke = false
        wet.show(null)
        // The surface is separate from the window: keep the opaque copy until the sheet is really on screen.
        if (usingFront) postOnAnimation { postOnAnimation { postOnAnimation(clearFront) } }
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            requestUnbufferedDispatch(event)
            onTouchStart()
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
        }
        velocity?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            val pen = event.getToolType(event.actionIndex) == MotionEvent.TOOL_TYPE_STYLUS
            if (pen) held = heldTool() else if (event.actionMasked == MotionEvent.ACTION_DOWN) held = null
        }
        val borrowed = held.takeIf { it == "eraser" || it == "highlighter" }
        val moves = held == "pan" || held == "none"
        predictor?.record(event)
        val wasDrawing = input.drawing
        val panning = input.panning
        val frame = frame()
        val handled = input.onMotionEvent(
            event, frame::toPage, borrowed ?: tool, if (borrowed == "highlighter") "#ffd334" else color, strokeWidth, penOnly,
            capture = { parent?.requestDisallowInterceptTouchEvent(it) },
            preview = { stroke -> if (stroke != null) show(stroke, frame, starting = !wasDrawing) },
            commit = { stroke -> awaitingStroke = onStroke(stroke) },
            opacity = if (borrowed == null) opacity else defaultInkOpacity(borrowed),
            canDraw = !moves && frame.contains(event), penPans = held == "pan", transform = onTransform,
        )
        if (wasDrawing && !input.drawing && !awaitingStroke) {
            wet.show(null)
            front?.clear()
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            velocity?.let {
                if (panning && event.actionMasked == MotionEvent.ACTION_UP) {
                    it.computeCurrentVelocity(1000, ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat())
                    onFling(Offset(it.xVelocity, it.yVelocity))
                }
                it.recycle()
            }
            velocity = null
        }
        return handled
    }

    private fun show(stroke: NotebookPenStroke, frame: InkFrame, starting: Boolean) {
        if (starting) {
            removeCallbacks(clearFront)
            front?.clear()
            awaitingStroke = false
            // The front buffer can only add paint; see-through ink would darken where it overlaps itself.
            usingFront = front != null && stroke.tool == "pen" && stroke.opacity >= 1f
        }
        if (usingFront) front?.draw(stroke, frame, starting)
        else wet.show(stroke, frame, if (isShapeTool(stroke.tool)) emptyList() else predicted(stroke, frame))
    }

    private fun predicted(stroke: NotebookPenStroke, frame: InkFrame): List<InkPoint> {
        val event = runCatching { predictor?.predict() }.getOrNull() ?: return emptyList()
        val index = event.findPointerIndex(input.activePointer)
        val pressure = stroke.points.lastOrNull()?.pressure
        val result = if (index < 0 || pressure == null) emptyList()
            else listOf(InkPoint(frame.toPage(Offset(event.getX(index), event.getY(index))), pressure))
        event.recycle()
        return result
    }

    fun release() {
        removeCallbacks(clearFront)
        input.reset()
        velocity?.recycle()
        velocity = null
        front?.release()
    }
}

private class WetInk(context: Context) : View(context) {
    private var stroke: NotebookPenStroke? = null
    private var frame: InkFrame? = null
    private var predicted = emptyList<InkPoint>()

    fun show(stroke: NotebookPenStroke?, frame: InkFrame? = null, predicted: List<InkPoint> = emptyList()) {
        if (stroke == null && this.stroke == null) return
        // The input clears its list when the pen lifts; keep the last trace until the sheet shows it.
        this.stroke = stroke?.copy(points = stroke.points.toList())
        this.frame = frame
        this.predicted = predicted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = stroke ?: return
        val frame = frame ?: return
        canvas.save()
        canvas.translate(frame.origin.x, frame.origin.y)
        canvas.scale(frame.scale, frame.scale)
        canvas.clipRect(0f, 0f, frame.width, frame.height)
        InkShape(stroke.tool, stroke.points + predicted, inkColor(stroke.color), inkThickness(stroke.tool, stroke.width), stroke.opacity).draw(canvas)
        canvas.restore()
    }
}

/** New part of a stroke, in screen pixels: x, y, radius. The first [context] points are already drawn. */
internal class InkBatch(val values: FloatArray, val context: Int, val color: Int) {
    fun draw(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@InkBatch.color; strokeCap = Paint.Cap.ROUND }
        fun x(i: Int) = values[i * 3]
        fun y(i: Int) = values[i * 3 + 1]
        fun radius(i: Int) = values[i * 3 + 2]
        if (context == 0) canvas.drawCircle(x(0), y(0), radius(0), paint)
        val path = Path()
        paint.style = Paint.Style.STROKE
        for (i in maxOf(1, context) until values.size / 3) {
            val fromX = if (i > 1) (x(i - 2) + x(i - 1)) / 2 else x(0)
            val fromY = if (i > 1) (y(i - 2) + y(i - 1)) / 2 else y(0)
            val toX = (x(i - 1) + x(i)) / 2
            val toY = (y(i - 1) + y(i)) / 2
            path.rewind()
            path.moveTo(fromX, fromY)
            path.quadTo(x(i - 1), y(i - 1), toX, toY)
            paint.strokeWidth = radius(i - 1) * 2
            canvas.drawPath(path, paint)
            paint.strokeWidth = radius(i) * 2
            canvas.drawLine(toX, toY, x(i), y(i), paint)
        }
    }
}

/**
 * By default a surface is opaque and sits under the window, which cuts a hole to show it: the sheet turns black.
 * This one must stay a transparent layer above the sheet.
 */
internal fun inkSurface(context: Context) = SurfaceView(context).apply {
    setZOrderOnTop(true)
    holder.setFormat(PixelFormat.TRANSLUCENT)
}

@RequiresApi(33)
private class FrontInk(context: Context) {
    val view = inkSurface(context)
    private val renderer = CanvasFrontBufferedRenderer(view, object : CanvasFrontBufferedRenderer.Callback<InkBatch> {
        override fun onDrawFrontBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, param: InkBatch) = param.draw(canvas)
        override fun onDrawMultiBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, params: Collection<InkBatch>) =
            params.forEach { it.draw(canvas) }
    })
    private var sent = 0
    private var dirty = false

    fun draw(stroke: NotebookPenStroke, frame: InkFrame, starting: Boolean) {
        if (starting) sent = 0
        val points = stroke.points
        if (points.size <= sent) return
        val context = minOf(2, sent)
        val first = sent - context
        val values = FloatArray((points.size - first) * 3)
        for (index in first until points.size) {
            val point = points[index]
            val at = (index - first) * 3
            values[at] = frame.origin.x + point.position.x * frame.scale
            values[at + 1] = frame.origin.y + point.position.y * frame.scale
            values[at + 2] = pressureRadius(stroke.width.toFloat(), point.pressure) * frame.scale
        }
        sent = points.size
        dirty = true
        renderer.renderFrontBufferedLayer(InkBatch(values, context, inkColor(stroke.color)))
    }

    fun clear() {
        if (dirty) renderer.clear()
        dirty = false
    }

    fun release() = renderer.release(true)
}
