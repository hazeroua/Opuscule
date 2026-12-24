package fr.opuscule.android.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/** The editor and photo layers still receive ordinary taps and drags. */
internal fun Modifier.notebookPinch(enabled: Boolean, transform: (NotebookTransform) -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.filter { it.type == PointerType.Touch && it.pressed }
                if (fingers.size < 2) continue
                val (first, second) = fingers
                if (first.previousPressed && second.previousPressed) {
                    val previousCenter = (first.previousPosition + second.previousPosition) / 2f
                    val center = (first.position + second.position) / 2f
                    val previousSpan = (first.previousPosition - second.previousPosition).getDistance()
                    val span = (first.position - second.position).getDistance()
                    val zoom = if (previousSpan > 12f && span > 12f) span / previousSpan else 1f
                    transform(NotebookTransform(previousCenter - center, zoom, previousCenter))
                }
                fingers.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
