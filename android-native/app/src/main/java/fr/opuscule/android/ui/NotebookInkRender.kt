package fr.opuscule.android.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import fr.opuscule.android.data.objects
import org.json.JSONArray
import org.json.JSONObject
import java.util.WeakHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt

internal fun inkColor(value: String): Int =
    runCatching { android.graphics.Color.parseColor(value) }.getOrDefault(android.graphics.Color.BLACK)

/** Thickness on the sheet of a stroke drawn with the toolbar width. */
internal fun inkThickness(tool: String, width: Int): Float = when (tool) {
    "highlighter" -> width * 5f
    "eraser" -> 34f
    else -> width.toFloat()
}

internal fun pressureRadius(width: Float, pressure: Float): Float = width * (.45f + pressure * 1.1f) / 2f

/** Geometry of one stroke in sheet units, computed once. */
internal class InkShape(private val tool: String, raw: List<InkPoint>, color: Int, private val width: Float, opacity: Float) {
    private val points by lazy { if (isShapeTool(tool)) raw else smoothInkPoints(raw) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        alpha = (opacity.coerceIn(0f, 1f) * 255).roundToInt()
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // Strokes out of sight are never drawn: their outline waits.
    private val path: android.graphics.Path by lazy { outline() }
    private val bounds = RectF()

    init {
        raw.forEachIndexed { index, point ->
            val (x, y) = point.position
            if (index == 0) bounds.set(x, y, x, y) else bounds.union(x, y)
        }
        if (tool == "circle" && raw.isNotEmpty()) {
            val center = raw.first().position
            val radius = (raw.last().position - center).getDistance()
            bounds.set(center.x - radius, center.y - radius, center.x + radius, center.y + radius)
        }
        bounds.inset(-width, -width)
    }

    private fun outline() = Path().apply {
        val first = points.firstOrNull()?.position ?: return@apply
        val last = points.last().position
        val outlined = isShapeTool(tool) || ((tool == "highlighter" || tool == "eraser") && points.size > 1)
        paint.style = if (outlined) Paint.Style.STROKE else Paint.Style.FILL
        when {
            tool == "line" -> { moveTo(first.x, first.y); lineTo(last.x, last.y) }
            tool == "circle" -> addOval(Rect(first, (last - first).getDistance()))
            tool == "rectangle" -> addRect(Rect(minOf(first.x, last.x), minOf(first.y, last.y), maxOf(first.x, last.x), maxOf(first.y, last.y)))
            outlined -> smoothSide(points.map { it.position })
            tool == "highlighter" || tool == "eraser" -> addOval(Rect(first, width / 2))
            else -> addPath(pressureOutline(points, width))
        }
    }.asAndroidPath()
    private val hitPoints by lazy { shapeSamples(tool, points) }

    fun draw(canvas: Canvas) = path.let { canvas.drawPath(it, paint) }

    fun crosses(area: Rect) = bounds.left < area.right && bounds.right > area.left && bounds.top < area.bottom && bounds.bottom > area.top

    fun touches(position: Offset): Boolean {
        val reach = 16 + width / 2
        if (position.x < bounds.left - reach || position.x > bounds.right + reach ||
            position.y < bounds.top - reach || position.y > bounds.bottom + reach) return false
        return hitPoints.indices.any { index ->
            val start = hitPoints[(index - 1).coerceAtLeast(0)].position
            val delta = hitPoints[index].position - start
            val origin = position - start
            val t = ((origin.x * delta.x + origin.y * delta.y) / delta.getDistanceSquared().coerceAtLeast(1f)).coerceIn(0f, 1f)
            val offset = origin - delta * t
            hypot(offset.x, offset.y) <= reach
        }
    }
}

// Stroke objects are never modified, so their identity is a valid key. Main thread only.
private val shapes = WeakHashMap<JSONObject, InkShape>()

internal fun inkShape(stroke: JSONObject): InkShape = shapes.getOrPut(stroke) {
    val tool = stroke.optString("tool")
    InkShape(tool, strokePoints(stroke), inkColor(stroke.optString("color")), stroke.optDouble("width", 4.0).toFloat(),
        stroke.optDouble("opacity", defaultInkOpacity(tool).toDouble()).toFloat())
}

internal fun strokePoints(stroke: JSONObject): List<InkPoint> =
    stroke.optJSONArray("points")?.objects().orEmpty().map {
        InkPoint(Offset(it.optDouble("x").toFloat(), it.optDouble("y").toFloat()), it.optDouble("p", .5).toFloat())
    }

/** The saved strokes once [stroke] is applied, or null when nothing changes. */
internal fun applyInk(strokes: JSONArray, stroke: NotebookPenStroke, id: String): JSONArray? {
    if (stroke.points.isEmpty()) return null
    if (stroke.tool == "eraser") {
        val remaining = strokes.objects().filterNot { saved -> stroke.points.any { inkShape(saved).touches(it.position) } }
        return if (remaining.size == strokes.length()) null else JSONArray(remaining)
    }
    val saved = if (isShapeTool(stroke.tool)) listOf(stroke.points.first(), stroke.points.last()) else stroke.points
    val points = JSONArray(saved.map { point ->
        JSONObject().put("x", (point.position.x * 10).roundToInt() / 10.0)
            .put("y", (point.position.y * 10).roundToInt() / 10.0).put("p", (point.pressure * 1000).roundToInt() / 1000.0)
    })
    return JSONArray(strokes.objects()).put(
        JSONObject().put("id", id).put("tool", stroke.tool).put("color", stroke.color)
            .put("width", inkThickness(stroke.tool, stroke.width).roundToInt()).put("opacity", stroke.opacity).put("points", points),
    )
}

@Composable
internal fun BoxScope.NotebookInkLayer(strokes: JSONArray, scale: Float, shift: IntOffset, window: Rect) {
    val drawn = remember(strokes, window) { strokes.objects().map(::inkShape).filter { it.crosses(window) } }
    Canvas(Modifier.matchParentSize()) {
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.translate(-shift.x.toFloat(), -shift.y.toFloat())
            canvas.scale(scale, scale)
            drawn.forEach { it.draw(canvas.nativeCanvas) }
            canvas.restore()
        }
    }
}
