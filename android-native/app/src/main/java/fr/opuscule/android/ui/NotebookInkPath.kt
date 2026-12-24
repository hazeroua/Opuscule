package fr.opuscule.android.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun shapeSamples(tool: String, points: List<InkPoint>): List<InkPoint> {
    if (!isShapeTool(tool) || points.size < 2) return points
    val start = points.first()
    val end = points.last()
    if (tool == "line") return listOf(start, end)
    if (tool == "rectangle") {
        return listOf(start, start.copy(position = Offset(end.position.x, start.position.y)), end,
            end.copy(position = Offset(start.position.x, end.position.y)), start)
    }
    val radius = (end.position - start.position).getDistance()
    return (0..64).map { index ->
        val angle = index * 2 * PI / 64
        start.copy(position = start.position + Offset(cos(angle).toFloat() * radius, sin(angle).toFloat() * radius))
    }
}

internal fun smoothInkPoints(points: List<InkPoint>): List<InkPoint> =
    if (points.size < 3) points else points.mapIndexed { index, point ->
        if (index == 0 || index == points.lastIndex) point
        else {
            val a = points[index - 1]
            val b = points[index + 1]
            InkPoint((a.position + point.position * 2f + b.position) / 4f, (a.pressure + 2f * point.pressure + b.pressure) / 4f)
        }
    }

internal fun Path.smoothSide(points: List<Offset>, first: Boolean = true) {
    if (points.isEmpty()) return
    if (first) moveTo(points.first().x, points.first().y) else lineTo(points.first().x, points.first().y)
    for (index in 1 until points.lastIndex) {
        val point = points[index]
        val midpoint = (point + points[index + 1]) / 2f
        quadraticTo(point.x, point.y, midpoint.x, midpoint.y)
    }
    if (points.size > 1) lineTo(points.last().x, points.last().y)
}

internal fun pressureOutline(points: List<InkPoint>, width: Float): Path {
    val radii = points.map { width * (.45f + it.pressure * 1.1f) / 2f }
    val normals = points.indices.map { index ->
        val a = points[(index - 1).coerceAtLeast(0)].position
        val b = points[(index + 1).coerceAtMost(points.lastIndex)].position
        val direction = b - a
        Offset(-direction.y, direction.x) / direction.getDistance().coerceAtLeast(.001f)
    }
    return Path().apply {
        if (points.size > 1) {
            smoothSide(points.indices.map { i -> points[i].position + normals[i] * radii[i] })
            smoothSide(points.indices.reversed().map { i -> points[i].position - normals[i] * radii[i] }, first = false)
            close()
        }
        listOf(0, points.lastIndex).distinct().forEach { i ->
            addOval(Rect(points[i].position, radii[i]), Path.Direction.CounterClockwise)
        }
    }
}
