package fr.opuscule.android.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

internal data class NotebookCamera(val zoom: Float = 1f, val center: Offset = Offset.Zero)

internal class NotebookViewport(
    val size: Size,
    private val sheet: Size,
    private val baseScale: Float,
    private val inset: Offset,
) {
    val center = Offset(size.width / 2f, size.height / 2f)

    fun scale(camera: NotebookCamera): Float = baseScale * camera.zoom

    fun origin(camera: NotebookCamera): Offset =
        clampOrigin(center - camera.center * scale(camera), scale(camera))

    fun transform(camera: NotebookCamera, gesture: NotebookTransform): NotebookCamera {
        val zoom = (camera.zoom * gesture.zoom).coerceIn(.5f, 3f)
        val oldScale = scale(camera)
        val newScale = baseScale * zoom
        val point = (gesture.pivot - origin(camera)) / oldScale
        val desiredOrigin = gesture.pivot - gesture.pan - point * newScale
        return NotebookCamera(zoom, (center - clampOrigin(desiredOrigin, newScale)) / newScale)
    }

    /** Point of the sheet shown in the middle of the screen. */
    fun visibleCenter(camera: NotebookCamera): Offset = (center - origin(camera)) / scale(camera)

    fun remaining(camera: NotebookCamera): Offset {
        val scale = scale(camera)
        val origin = origin(camera)
        return Offset(origin.x + sheet.width * scale + inset.x - size.width,
            origin.y + sheet.height * scale + inset.y - size.height)
    }

    private fun clampOrigin(position: Offset, scale: Float): Offset {
        val minLeft = size.width - sheet.width * scale - inset.x
        val minTop = (size.height - sheet.height * scale - inset.y).coerceAtMost(inset.y)
        val left = if (minLeft >= inset.x) (size.width - sheet.width * scale) / 2f
            else position.x.coerceIn(minLeft, inset.x)
        return Offset(left, position.y.coerceIn(minTop, inset.y))
    }
}
