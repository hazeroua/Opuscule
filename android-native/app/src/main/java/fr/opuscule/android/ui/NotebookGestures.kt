package fr.opuscule.android.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp

/**
 * Moves the sheet. It watches events before the editor and photo layers, which
 * still receive ordinary taps, long presses and the drags they claim with [blocked].
 */
internal fun Modifier.notebookPinch(
    enabled: Boolean,
    singleFinger: Boolean = false,
    anyPointer: Boolean = false,
    penPans: Boolean = false,
    blocked: () -> Boolean = { false },
    onStart: () -> Unit = {},
    onFling: (Offset) -> Unit = {},
    transform: (NotebookTransform) -> Unit,
): Modifier = if (!enabled) this else pointerInput(singleFinger, anyPointer, penPans) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        onStart()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var panStarted = false
        var pinched = false
        var lastMove = down.uptimeMillis
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (blocked()) continue
            // The palm resting beside a pen that moves the sheet does not count.
            val pen = event.changes.filter { penPans && it.type == PointerType.Stylus && it.pressed }
            val moving = pen.ifEmpty { event.changes.filter { (anyPointer || it.type == PointerType.Touch) && it.pressed } }
            if (moving.size == 1 && singleFinger) {
                val touch = moving.single()
                if (!pinched) touch.historical.forEach { tracker.addPosition(it.uptimeMillis, it.position) }
                if (touch.position != touch.previousPosition) lastMove = touch.uptimeMillis
                if (!pinched) tracker.addPosition(touch.uptimeMillis, touch.position)
                // A long press belongs to text selection, unless the sheet is already moving.
                val held = !anyPointer && touch.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis
                if (panStarted) {
                    transform(NotebookTransform(touch.previousPosition - touch.position, 1f, touch.previousPosition))
                    touch.consume()
                } else if (!held && (touch.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    panStarted = true
                    touch.consume()
                }
            }
            if (moving.size < 2) continue
            panStarted = true
            pinched = true
            val (first, second) = moving
            if (first.previousPressed && second.previousPressed) {
                val previousCenter = (first.previousPosition + second.previousPosition) / 2f
                val center = (first.position + second.position) / 2f
                val previousSpan = (first.previousPosition - second.previousPosition).getDistance()
                val span = (first.position - second.position).getDistance()
                val zoom = if (previousSpan > 12f && span > 12f) span / previousSpan else 1f
                transform(NotebookTransform(previousCenter - center, zoom, previousCenter))
            }
            moving.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
        if (panStarted) currentEvent.changes.forEach { it.consume() }
        // Holding still before lifting means stopping there.
        val released = currentEvent.changes.maxOfOrNull { it.uptimeMillis } ?: lastMove
        if (panStarted && !pinched && released - lastMove < 40) tracker.calculateVelocity().let { onFling(Offset(it.x, it.y)) }
    }
}

/** Mouse wheel and the touchpad of a keyboard cover. */
internal fun Modifier.notebookWheel(scroll: (Offset) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            event.changes.forEach { change ->
                if (!change.isConsumed) scroll(change.scrollDelta * 64.dp.toPx())
                change.consume()
            }
        }
    }
}
