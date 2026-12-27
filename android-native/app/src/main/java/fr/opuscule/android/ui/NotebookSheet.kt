package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.util.TypedValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.opuscule.android.data.NotebookHeight
import fr.opuscule.android.data.NotebookWidth
import fr.opuscule.android.data.objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val NotebookZoneMinWidth = 80f
internal const val NotebookZoneMinHeight = 40f

/** Resizes a zone by one of its handles; [side] is -1 for left, 1 for right, 0 for bottom only. */
internal fun resizeZone(frame: Rect, side: Int, bottom: Boolean, delta: Offset, pageWidth: Float): Rect {
    val left = if (side < 0) (frame.left + delta.x).coerceIn(0f, maxOf(0f, frame.right - NotebookZoneMinWidth)) else frame.left
    val right = if (side > 0) (frame.right + delta.x).coerceIn(frame.left + NotebookZoneMinWidth, maxOf(pageWidth, frame.left + NotebookZoneMinWidth)) else frame.right
    val end = if (bottom) (frame.bottom + delta.y).coerceAtLeast(frame.top + NotebookZoneMinHeight) else frame.bottom
    return Rect(left, frame.top, right, end)
}

internal fun notebookPageWidth(page: JSONObject): Float =
    page.optDouble("width", NotebookWidth.toDouble()).toFloat().coerceAtLeast(NotebookWidth)

/** Page height from saved data; text can only make it taller once measured. */
internal fun notebookPageHeight(page: JSONObject): Float {
    val photos = page.getJSONArray("photos").objects().maxOfOrNull {
        val width = it.optDouble("width", 580.0)
        val height = width / it.optDouble("ratio", 1.0).coerceAtLeast(.1)
        val extent = if (it.optInt("rotation") % 180 != 0) (height + width) / 2 else height
        (it.optDouble("y", 0.0) + extent + 60).toFloat()
    } ?: 0f
    val zones = page.optJSONArray("textBoxes")?.objects().orEmpty()
        .maxOfOrNull { (it.optDouble("y", 0.0) + it.optDouble("height", 120.0) + 60).toFloat() } ?: 0f
    return maxOf(NotebookHeight, page.optDouble("height", 0.0).toFloat(), photos, zones)
}

/** What the sheet can ask the screen to do. */
internal class NotebookSheetActions(
    val editor: (NotebookTextEditor, String) -> Unit,
    val textState: (NotebookTextState) -> Unit,
    val deselect: () -> Unit,
    val height: (Float) -> Unit,
    val grab: (Boolean) -> Unit,
    val place: (Rect) -> Unit,
    /** Zone, history step (see [NotebookTextEditor.step]), change. */
    val updateZone: (String, String, (JSONObject) -> Unit) -> Unit,
    val removeZone: (String) -> Unit,
    val selectPhoto: (String) -> Unit,
    val movePhoto: (String, Offset) -> Unit,
    val resizePhoto: (String, Float) -> Unit,
    val history: (String) -> Unit,
    /** Grows each time the page goes back or forward in its history. */
    val revision: Int,
)

@Composable
internal fun NotebookSheet(
    page: JSONObject,
    paper: JSONObject,
    ratio: Float,
    mode: String,
    photoId: String?,
    activeZone: String?,
    newZone: String?,
    actions: NotebookSheetActions,
) {
    val current by rememberUpdatedState(actions)
    val pageWidth = notebookPageWidth(page)
    val photos = page.getJSONArray("photos").objects()
    val zones = page.optJSONArray("textBoxes")?.objects().orEmpty()
    val zoneHeights = remember { mutableStateMapOf<String, Float>() }
    val textBottom = zones.maxOfOrNull { it.optDouble("y", 0.0).toFloat() + (zoneHeights[it.getString("id")] ?: 0f) + 60f } ?: 0f
    val pageHeight = maxOf(notebookPageHeight(page), textBottom)
    LaunchedEffect(pageHeight) { current.height(pageHeight) }
    val density = LocalDensity.current.density
    val unit = ratio * density

    val spacing = paper.optInt("spacing", 28)
    val spacingX = paper.optInt("spacingX", spacing).coerceIn(12, 80)
    val spacingY = paper.optInt("spacingY", spacing).coerceIn(12, 80)
    val pattern = paper.optString("kind")
    Box(
        Modifier.size((pageWidth * ratio).dp, (pageHeight * ratio).dp).clipToBounds()
            .background(Color(inkColor(paper.optString("color", "#ffffff"))))
            .drawWithCache {
                val area = size
                // One draw call for the whole pattern keeps scrolling light.
                val stepX = spacingX * area.width / pageWidth
                val stepY = spacingY * area.width / pageWidth
                val points = buildList {
                    if (stepX <= 0f || stepY <= 0f) return@buildList
                    val columns = (area.width / stepX).toInt()
                    val rows = (area.height / stepY).toInt()
                    if (pattern == "dots") for (row in 0..rows) for (column in 0..columns) add(Offset(column * stepX, row * stepY))
                    if (pattern == "lined" || pattern == "grid") for (row in 0..rows) {
                        add(Offset(0f, row * stepY)); add(Offset(area.width, row * stepY))
                    }
                    if (pattern == "grid") for (column in 0..columns) {
                        add(Offset(column * stepX, 0f)); add(Offset(column * stepX, area.height))
                    }
                }
                onDrawBehind {
                    if (points.isEmpty()) return@onDrawBehind
                    if (pattern == "dots") drawPoints(points, PointMode.Points, Color(0x55818096), 2.6f, StrokeCap.Round)
                    else drawPoints(points, PointMode.Lines, Color(0x55818096), 1f)
                }
            },
    ) {
        if (mode == "text") Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { current.deselect() } })
        photos.filter { it.optString("layer") == "belowText" }.forEach { photo ->
            key(photo.optString("id")) { NotebookPhoto(photo, ratio, pageWidth, mode == "photo", photoId, actions) }
        }
        zones.forEach { zone ->
            val id = zone.getString("id")
            key(id) {
                NotebookTextZone(zone, ratio, pageWidth, mode == "text", activeZone == id, newZone == id, actions) { zoneHeights[id] = it }
            }
        }
        photos.filter { it.optString("layer") != "belowText" }.forEach { photo ->
            key(photo.optString("id")) { NotebookPhoto(photo, ratio, pageWidth, mode == "photo", photoId, actions) }
        }
        NotebookInkLayer(page.getJSONArray("strokes"), pageWidth)
        if (mode == "place-text") NotebookZonePlacer(unit, pageWidth) { current.place(it) }
    }
}

/** Drag draws the zone at the wanted size; a tap drops a standard one. */
@Composable
private fun BoxScope.NotebookZonePlacer(unit: Float, pageWidth: Float, place: (Rect) -> Unit) {
    var drawn by remember { mutableStateOf<Rect?>(null) }
    val done by rememberUpdatedState(place)
    fun frame(a: Offset, b: Offset) = Rect(
        minOf(a.x, b.x).coerceAtLeast(0f), minOf(a.y, b.y).coerceAtLeast(0f), maxOf(a.x, b.x).coerceAtMost(pageWidth), maxOf(a.y, b.y),
    )
    Box(
        Modifier.matchParentSize().semantics { contentDescription = "Dessiner la zone de texte" }.pointerInput(unit, pageWidth) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.position / unit
                var end = start
                val finished = drag(down.id) { change ->
                    end = change.position / unit
                    if (((end - start) * unit).getDistance() > viewConfiguration.touchSlop) drawn = frame(start, end)
                    change.consume()
                }
                val area = drawn
                drawn = null
                if (!finished || currentEvent.changes.any { it.pressed }) return@awaitEachGesture
                if (area == null) {
                    val left = start.x.coerceIn(0f, pageWidth - 360f)
                    done(Rect(left, start.y, left + 360f, start.y + 90f))
                } else {
                    val left = area.left.coerceAtMost(pageWidth - NotebookZoneMinWidth)
                    done(Rect(left, area.top, maxOf(area.right, left + NotebookZoneMinWidth), maxOf(area.bottom, area.top + NotebookZoneMinHeight)))
                }
            }
        },
    ) {
        drawn?.let {
            val density = LocalDensity.current.density
            Box(Modifier.offset((it.left * unit / density).dp, (it.top * unit / density).dp)
                .size((it.width * unit / density).dp, (it.height * unit / density).dp)
                .background(Color(0x227652D2)).border(1.5.dp, Color(0xFF7652D2)))
        }
    }
}

/** Claims the finger immediately, before the sheet can start moving. */
private fun Modifier.zoneHandle(key: Any, grab: (Boolean) -> Unit, end: () -> Unit, move: (Offset) -> Unit): Modifier =
    pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            grab(true)
            try {
                drag(down.id) { change ->
                    move(change.positionChange())
                    change.consume()
                }
            } finally {
                grab(false)
                end()
            }
        }
    }

@Composable
private fun NotebookTextZone(
    zone: JSONObject,
    ratio: Float,
    pageWidth: Float,
    editable: Boolean,
    selected: Boolean,
    focusNow: Boolean,
    actions: NotebookSheetActions,
    onHeight: (Float) -> Unit,
) {
    val id = zone.getString("id")
    val current by rememberUpdatedState(actions)
    val unit by rememberUpdatedState(ratio * LocalDensity.current.density)
    val left = zone.optDouble("x", 0.0).toFloat()
    val top = zone.optDouble("y", 0.0).toFloat()
    val width = zone.optDouble("width", 360.0).toFloat().coerceIn(NotebookZoneMinWidth, maxOf(pageWidth, NotebookZoneMinWidth))
    val minHeight = zone.optDouble("height", NotebookZoneMinHeight.toDouble()).toFloat().coerceAtLeast(NotebookZoneMinHeight)
    val saved = Rect(left, top, left + width, top + minHeight)
    var preview by remember { mutableStateOf<Rect?>(null) }
    var measured by remember { mutableFloatStateOf(minHeight) }
    var removing by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(saved)
    val frame = preview ?: saved
    val violet = Color(0xFF7652D2)

    fun commit() {
        val next = preview ?: return
        preview = null
        if (next == latest) return
        current.updateZone(id, "") {
            it.put("x", next.left.toDouble()).put("y", next.top.toDouble()).put("width", next.width.toDouble())
            if (next.height != latest.height) it.put("height", next.height.toDouble())
        }
    }

    Box(Modifier.offset((frame.left * ratio).dp, (frame.top * ratio).dp).width((frame.width * ratio).dp)) {
        AndroidView(
            factory = { context ->
                NotebookTextEditor(context).apply {
                    load(zone.optString("html"))
                    revision = actions.revision
                    onHistory = { current.history(it) }
                    onHtml = { html -> current.updateZone(id, step) { it.put("html", html) } }
                    onState = { if (hasFocus()) current.textState(it) }
                    setOnFocusChangeListener { _, focused ->
                        if (focused) {
                            current.editor(this, id)
                            current.textState(state())
                        }
                    }
                }
            },
            update = { editor ->
                if (editor.revision != actions.revision) {
                    editor.revision = actions.revision
                    zone.optString("html").let { if (it != editor.html()) editor.restore(it) }
                }
                val size = NotebookTextSize * ratio * editor.resources.displayMetrics.density
                if (editor.textSize != size) editor.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                val height = (frame.height * ratio * editor.resources.displayMetrics.density).roundToInt()
                if (editor.minHeight != height) editor.minHeight = height
                val hint = if (editable) "Zone de texte" else null
                if (editor.hint != hint) editor.hint = hint
                if (editor.isEnabled != editable || editor.isFocusable != editable) {
                    if (!editable && editor.hasFocus()) editor.clearFocus()
                    editor.isFocusable = editable
                    editor.isFocusableInTouchMode = editable
                    editor.isEnabled = editable
                    editor.isClickable = editable
                    editor.isLongClickable = editable
                    editor.isCursorVisible = editable
                    editor.showSoftInputOnFocus = editable
                    if (android.os.Build.VERSION.SDK_INT >= 33) editor.isAutoHandwritingEnabled = false // the pen moves the sheet
                }
                if (focusNow && editable && editor.tag != "focused") {
                    editor.tag = "focused"
                    editor.post {
                        if (editor.isAttachedToWindow && editor.isEnabled && editor.requestFocusFromTouch()) {
                            editor.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                                .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().onSizeChanged {
                measured = it.height / unit
                onHeight(measured)
            }.then(if (!editable) Modifier else if (selected) Modifier.border(1.5.dp, violet) else Modifier.border(1.dp, Color(0x55818096))),
        )
        if (editable && selected) {
            val handleY = (measured * ratio).dp
            listOf(Triple(-1, false, "à gauche"), Triple(1, false, "à droite"), Triple(0, true, "en bas"),
                Triple(-1, true, "en bas à gauche"), Triple(1, true, "en bas à droite")).forEach { (side, bottom, label) ->
                Box(
                    Modifier.offset((frame.width * ratio * (side + 1) / 2).dp - 17.dp, (if (bottom) handleY else handleY / 2) - 17.dp)
                        .size(34.dp)
                        .semantics { contentDescription = "Redimensionner $label" }
                        .zoneHandle(id, { current.grab(it) }, ::commit) { delta ->
                            // Without a chosen height the zone follows its text: start from what is visible.
                            val from = preview ?: if (bottom) Rect(latest.left, latest.top, latest.right, latest.top + measured) else latest
                            preview = resizeZone(from, side, bottom, delta / unit, pageWidth)
                        },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(12.dp).background(Color.White, CircleShape).border(2.dp, violet, CircleShape)) }
            }
            Row(
                Modifier.offset(y = if (frame.top * ratio < 44) handleY + 20.dp else (-46).dp)
                    .background(Surface, RoundedCornerShape(8.dp)).border(1.dp, Divider, RoundedCornerShape(8.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "✥ Déplacer",
                    Modifier.zoneHandle(id, { current.grab(it) }, ::commit) { delta ->
                        val from = preview ?: latest
                        val x = (from.left + delta.x / unit).coerceIn(0f, maxOf(0f, pageWidth - from.width))
                        val y = (from.top + delta.y / unit).coerceAtLeast(0f)
                        preview = Rect(x, y, x + from.width, y + from.height)
                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                    color = Ink, style = MaterialTheme.typography.labelMedium,
                )
                NotebookButton("Supprimer") { removing = true }
            }
        }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Supprimer cette zone de texte ?") },
        confirmButton = { TextButton(onClick = { removing = false; current.removeZone(id) }) { Text("Supprimer") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Annuler") } },
    )
}

/** Pages leave the screen while reading; decoding their photos again would make them blink. */
private val photoCache = object : LruCache<String, Bitmap>(96 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@Composable
private fun NotebookPhoto(photo: JSONObject, ratio: Float, pageWidth: Float, placing: Boolean, selected: String?, actions: NotebookSheetActions) {
    val current by rememberUpdatedState(actions)
    val id = photo.optString("id")
    val source = photo.optString("src")
    val cacheKey = "$id:${source.length}:${source.hashCode()}"
    val bitmap by produceState(photoCache.get(cacheKey), cacheKey) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Base64.decode(source.substringAfter(','), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }?.also { photoCache.put(cacheKey, it) }
    }
    val image = bitmap ?: return
    val width = photo.optDouble("width", 580.0).toFloat()
    val original = Offset(photo.optDouble("x", 0.0).toFloat(), photo.optDouble("y", 0.0).toFloat())
    var preview by remember { mutableStateOf<Offset?>(null) }
    var previewWidth by remember { mutableStateOf<Float?>(null) }
    val position = preview ?: original
    val rotation = photo.optInt("rotation")
    val radians = Math.toRadians(rotation.toDouble())
    Box(
        Modifier.offset((position.x * ratio).dp, (position.y * ratio).dp)
            .width(((previewWidth ?: width) * ratio).dp)
            .graphicsLayer { rotationZ = rotation.toFloat() }
            .then(if (placing && selected == id) Modifier.border(2.dp, Opuscule) else Modifier)
            .then(if (placing) Modifier.clickable { current.selectPhoto(id) }.pointerInput(original, width, ratio, rotation) {
                detectDragGestures(
                    onDragStart = { current.selectPhoto(id); preview = original },
                    onDragCancel = { preview = null },
                    onDragEnd = { preview?.let { current.movePhoto(id, it) }; preview = null },
                    onDrag = { change, delta ->
                        change.consume()
                        val sheetDelta = Offset((delta.x * cos(radians) - delta.y * sin(radians)).toFloat(),
                            (delta.x * sin(radians) + delta.y * cos(radians)).toFloat())
                        val next = (preview ?: original) + sheetDelta / (ratio * density)
                        preview = Offset(next.x.coerceIn(0f, (pageWidth - width).coerceAtLeast(0f)), next.y.coerceAtLeast(0f))
                    },
                )
            } else Modifier),
    ) {
        Column {
            Image(remember(image) { image.asImageBitmap() }, "Photo du carnet", Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
            photo.optString("caption").takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xFF25232D), style = MaterialTheme.typography.labelMedium) }
        }
        if (placing && selected == id) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(34.dp)
                    .background(Color(0xFF6655BA), RoundedCornerShape(topStart = 8.dp))
                    .semantics { contentDescription = "Redimensionner la photo" }
                    .pointerInput(width, ratio, original.x, pageWidth) {
                        detectDragGestures(
                            onDragStart = { previewWidth = width },
                            onDragCancel = { previewWidth = null },
                            onDragEnd = { previewWidth?.let { current.resizePhoto(id, it) }; previewWidth = null },
                            onDrag = { change, delta ->
                                change.consume()
                                val amount = (delta.x + delta.y * image.width.toFloat() / image.height) / (2 * ratio * density)
                                previewWidth = ((previewWidth ?: width) + amount).coerceIn(100f, (pageWidth - original.x).coerceAtLeast(100f))
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) { Text("↘", color = Color.White) }
        }
    }
}
