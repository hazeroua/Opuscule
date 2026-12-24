package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.Editable
import android.text.Html
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.BulletSpan
import android.text.style.ForegroundColorSpan
import android.text.style.ParagraphStyle
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas as InkCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.RequestDisallowInterceptTouchEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.NotebookHeight
import fr.opuscule.android.data.NotebookWidth
import fr.opuscule.android.data.notebookPage
import fr.opuscule.android.data.parseNotebook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

internal class NotebookNavigation {
    var beforeLeaving: ((() -> Unit) -> Unit)? = null
    fun leave(action: () -> Unit) = beforeLeaving?.invoke(action) ?: action()
}

private val inkColors = listOf("#25232d", "#7248bc", "#2860b1", "#bd3651", "#208351", "#ffd334", "#ffffff")
private val paperColors = listOf("#ffffff", "#fff4d9", "#edf6ff", "#f4edff", "#edf8ed", "#fae9e9")
private val tools = linkedMapOf(
    "pen" to "Stylo", "highlighter" to "Fluo", "pencil" to "Crayon", "eraser" to "Gomme",
    "line" to "Trait droit", "circle" to "Cercle", "rectangle" to "Rectangle",
)
private val patterns = linkedMapOf("plain" to "Uni", "lined" to "Lignes", "dots" to "Points", "grid" to "Quadrillage")

@Composable
internal fun NotebookScreen(
    state: AppState,
    file: FileDetail,
    onBack: () -> Unit,
    navigation: NotebookNavigation?,
) {
    val parsed = remember(file.id) { parseNotebook(file.content) }
    if (parsed == null) {
        ErrorPane("Ce format de carnet ne peut pas être ouvert.", onBack)
        return
    }
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var book by remember(file.id) { mutableStateOf(parsed) }
    val autosave = rememberFileAutosave(state, file, remember(book) { book.toString() }, remember(parsed) { parsed.toString() })
    RegisterFileNavigation(navigation, file.id, autosave)
    var mode by remember { mutableStateOf("text") }
    var pageIndex by remember { mutableIntStateOf(0) }
    var renderedHeight by remember { mutableFloatStateOf(NotebookHeight) }
    var tool by remember { mutableStateOf("pen") }
    var color by remember { mutableStateOf(inkColors.first()) }
    var width by remember { mutableIntStateOf(4) }
    val opacities = remember { mutableStateMapOf<String, Float>() }
    val opacity = opacities[tool] ?: defaultInkOpacity(tool)
    var zoom by remember { mutableFloatStateOf(1f) }
    var zoomTarget by remember { mutableStateOf<Offset?>(null) }
    var penOnly by remember { mutableStateOf(false) }
    var photoId by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf<EditText?>(null) }
    var activeZone by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
    var redo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
    val scroll = rememberScrollState()
    val horizontal = rememberScrollState()
    val pages = book.getJSONArray("pages")
    val page = pages.getJSONObject(pageIndex)
    val pageId = page.getString("id")
    val pageWidth = page.optDouble("width", NotebookWidth.toDouble()).toFloat().coerceAtLeast(NotebookWidth)
    val paper = book.getJSONObject("paper")
    val continuous = paper.optString("layout") == "continuous"
    val editable = file.canEdit

    fun change(action: (JSONObject) -> Unit) {
        val copy = JSONObject(book.toString())
        action(copy)
        book = copy
    }

    fun editPage(id: String = pageId, action: (JSONObject) -> Unit) = change { copy ->
        copy.getJSONArray("pages").objects().find { it.optString("id") == id }?.let(action)
    }

    fun extendSheet() = editPage { it.put("height", renderedHeight.roundToInt() + 650) }
    fun widenSheet() = editPage { it.put("width", pageWidth.roundToInt() + 500) }
    val extend by rememberUpdatedState(::extendSheet)
    val widen by rememberUpdatedState(::widenSheet)
    LaunchedEffect(continuous, editable, pageId) {
        if (continuous && editable) {
            snapshotFlow { zoomTarget == null && scroll.value > 0 && scroll.maxValue - scroll.value < 60 }
                .distinctUntilChanged().collect { atEnd -> if (atEnd) extend() }
        }
    }
    LaunchedEffect(continuous, editable, pageId, horizontal) {
        if (continuous && editable) {
            snapshotFlow { zoomTarget == null && horizontal.value > 0 && horizontal.maxValue - horizontal.value < 60 }
                .distinctUntilChanged().collect { atEnd -> if (atEnd) widen() }
        }
    }

    fun moveSheet(gesture: NotebookTransform) {
        val previous = zoom
        val next = (previous * gesture.zoom).coerceIn(.5f, 3f)
        val current = Offset(horizontal.value.toFloat(), scroll.value.toFloat())
        val target = zoomTarget
        if (next != previous || target != null) {
            val base = target ?: current
            val pivot = gesture.pivot + base - current
            zoomTarget = base + gesture.pan + pivot * (next / previous - 1f)
            zoom = next
        } else {
            if (continuous && editable && gesture.pan.x > 4f && horizontal.maxValue == 0) widenSheet()
            horizontal.dispatchRawDelta(gesture.pan.x)
            scroll.dispatchRawDelta(gesture.pan.y)
        }
    }
    LaunchedEffect(zoom, zoomTarget) {
        val target = zoomTarget ?: return@LaunchedEffect
        withFrameNanos { }
        horizontal.scrollTo(target.x.roundToInt().coerceIn(0, horizontal.maxValue))
        scroll.scrollTo(target.y.roundToInt().coerceIn(0, scroll.maxValue))
        zoomTarget = null
    }

    fun openPage(index: Int) {
        editText = null
        activeZone = null
        photoId = null
        undo = emptyList()
        redo = emptyList()
        renderedHeight = NotebookHeight
        pageIndex = index
        scope.launch { scroll.scrollTo(0); horizontal.scrollTo(0) }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val destination = pageId
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                        var sample = 1
                        while (max(options.outWidth, options.outHeight) / sample > 1500) sample *= 2
                        options.inJustDecodeBounds = false
                        options.inSampleSize = sample
                        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                            ?: error("Photo illisible")
                        val output = ByteArrayOutputStream()
                        val ratio = bitmap.width.toDouble() / bitmap.height
                        try { bitmap.compress(Bitmap.CompressFormat.JPEG, 76, output) } finally { bitmap.recycle() }
                        JSONObject().put("id", UUID.randomUUID().toString())
                            .put("src", "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                            .put("x", 120).put("y", 180).put("width", 580).put("ratio", ratio).put("caption", "")
                    }
                }.onSuccess { item ->
                    editPage(destination) { it.getJSONArray("photos").put(item) }
                    photoId = item.getString("id")
                    mode = "photo"
                }.onFailure { state.notify(it.message ?: "Photo impossible à importer", "error") }
            }
        }
    }

    fun format(makeSpan: () -> Any) {
        val editor = editText ?: return
        val start = minOf(editor.selectionStart, editor.selectionEnd)
        val end = maxOf(editor.selectionStart, editor.selectionEnd)
        if (start < 0 || start == end) return
        val span = makeSpan()
        if (span is ParagraphStyle) {
            val text = editor.text.toString()
            val first = if (start == 0) 0 else text.lastIndexOf('\n', start - 1) + 1
            val last = text.indexOf('\n', (end - 1).coerceAtLeast(first)).let { if (it < 0) text.length else it + 1 }
            editor.text.setSpan(span, first, last, Spanned.SPAN_PARAGRAPH)
        } else {
            editor.text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val html = notebookToHtml(editor.text)
        editPage { target ->
            val zoneId = activeZone
            if (zoneId == null) target.put("html", html)
            else target.optJSONArray("textBoxes")?.objects()?.find { it.optString("id") == zoneId }?.put("html", html)
        }
    }

    fun putInk(strokes: JSONArray) = editPage { it.put("strokes", strokes) }
    BackHandler { autosave.save(onBack) }

    Column(Modifier.fillMaxSize().background(Canvas).imePadding()) {
        if (navigation == null) Row(
            Modifier.fillMaxWidth().background(Surface)
                .statusBarsPadding()
                .height(42.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NotebookButton("‹") { autosave.save(onBack) }
            Text(book.optString("title", file.name), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleSmall)
        }
        HorizontalDivider(color = Divider)
        Row(
            Modifier.fillMaxWidth().height(46.dp).background(Surface).horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editable) {
                NotebookButton("Clavier", selected = mode == "text") { mode = "text" }
                NotebookButton("Stylet", selected = mode == "ink") { editText?.clearFocus(); keyboard?.hide(); mode = "ink" }
                when (mode) {
                    "text" -> {
                        NotebookButton("+ Zone") { editText?.clearFocus(); keyboard?.hide(); mode = "place-text" }
                        NotebookMenu("Police", listOf("Sans", "Serif", "Mono")) { index -> format { TypefaceSpan(listOf("sans-serif", "serif", "monospace")[index]) } }
                        NotebookMenu("Taille", listOf("12", "16", "20", "24", "32", "48")) { index ->
                            format { AbsoluteSizeSpan(listOf(12, 16, 20, 24, 32, 48)[index], true) }
                        }
                        NotebookButton("Gras") { format { StyleSpan(Typeface.BOLD) } }
                        NotebookButton("Italique") { format { StyleSpan(Typeface.ITALIC) } }
                        NotebookButton("Souligné") { format { UnderlineSpan() } }
                        NotebookMenu("Paragraphe", listOf("Barré", "Puces", "Gauche", "Centrer", "Droite")) { index ->
                            format {
                                when (index) {
                                    0 -> StrikethroughSpan()
                                    1 -> BulletSpan()
                                    else -> AlignmentSpan.Standard(
                                        listOf(android.text.Layout.Alignment.ALIGN_NORMAL, android.text.Layout.Alignment.ALIGN_CENTER, android.text.Layout.Alignment.ALIGN_OPPOSITE)[index - 2]
                                    )
                                }
                            }
                        }
                        NotebookColorMenu("Couleur", inkColors) { value -> format { ForegroundColorSpan(android.graphics.Color.parseColor(value)) } }
                    }
                    "place-text" -> NotebookButton("Annuler le placement") { mode = "text" }
                    "ink" -> {
                        NotebookMenu(tools.getValue(tool), tools.values.toList()) { index ->
                            val oldTool = tool
                            tool = tools.keys.elementAt(index)
                            if (tool == "highlighter") color = "#ffd334"
                            else if (oldTool == "highlighter") color = inkColors.first()
                        }
                        NotebookColorMenu("Couleur", inkColors) { color = it }
                        NotebookMenu("Trait $width", listOf("1", "3", "4", "6", "10", "16", "24")) { width = listOf(1, 3, 4, 6, 10, 16, 24)[it] }
                        if (tool != "eraser") {
                            val levels = listOf(5, 15, 25, 33, 50, 62, 75, 90, 100)
                            NotebookMenu("Opacité ${(opacity * 100).roundToInt()} %", levels.map { "$it %" }) { index ->
                                opacities[tool] = levels[index] / 100f
                            }
                        }
                        NotebookButton("↶", enabled = undo.isNotEmpty()) {
                            redo = redo + page.getJSONArray("strokes")
                            putInk(undo.last())
                            undo = undo.dropLast(1)
                        }
                        NotebookButton("↷", enabled = redo.isNotEmpty()) {
                            undo = undo + page.getJSONArray("strokes")
                            putInk(redo.last())
                            redo = redo.dropLast(1)
                        }
                        NotebookButton("Stylet seul", selected = penOnly) { penOnly = !penOnly }
                        NotebookButton("Défiler") { mode = "pan" }
                    }
                    "photo" -> {
                        val selected = page.getJSONArray("photos").objects().find { it.optString("id") == photoId }
                        NotebookButton("Importer") { photoPicker.launch("image/*") }
                        NotebookButton("Supprimer", enabled = selected != null) {
                            editPage { target ->
                                val photos = target.getJSONArray("photos").objects().filterNot { it.optString("id") == photoId }
                                target.put("photos", JSONArray(photos))
                            }
                            photoId = null
                        }
                        fun updatePhoto(update: (JSONObject) -> Unit) {
                            editPage { target ->
                                target.getJSONArray("photos").objects().find { it.optString("id") == photoId }?.let(update)
                            }
                        }
                        fun resizePhoto(delta: Int) = updatePhoto { item ->
                            val size = (item.optInt("width", 580) + delta).coerceIn(100, 920)
                            item.put("width", size).put("x", item.optInt("x").coerceAtMost(pageWidth.toInt() - size))
                        }
                        fun rotatePhoto(delta: Int) = updatePhoto { item ->
                            item.put("rotation", (item.optInt("rotation") + delta + 360) % 360)
                        }
                        NotebookButton("Réduire", enabled = selected != null) { resizePhoto(-80) }
                        NotebookButton("Agrandir", enabled = selected != null) { resizePhoto(80) }
                        NotebookMenu("Pivoter", listOf("90° à gauche", "90° à droite"), enabled = selected != null) { index ->
                            rotatePhoto(if (index == 0) -90 else 90)
                        }
                    }
                }
                NotebookButton("Photo", selected = mode == "photo") {
                    keyboard?.hide()
                    editText?.clearFocus()
                    if (page.getJSONArray("photos").length() > 0) mode = "photo"
                    else photoPicker.launch("image/*")
                }
                NotebookMenu(patterns[paper.optString("kind")] ?: "Papier", patterns.values.toList()) { index ->
                    change { it.getJSONObject("paper").put("kind", patterns.keys.elementAt(index)) }
                }
                NotebookColorMenu("Papier", paperColors) { value -> change { it.getJSONObject("paper").put("color", value) } }
                if (paper.optString("kind") != "plain") {
                    val spacings = listOf(16, 22, 28, 36, 48)
                    NotebookMenu("Espacement ↔", spacings.map { "$it px" }) { index ->
                        change { it.getJSONObject("paper").put("spacingX", spacings[index]) }
                    }
                    NotebookMenu("Espacement ↕", spacings.map { "$it px" }) { index ->
                        change { it.getJSONObject("paper").put("spacingY", spacings[index]) }
                    }
                }
                NotebookMenu(if (continuous) "Feuille continue" else "Pages", listOf("Pages", "Feuille continue")) { index ->
                    change { it.getJSONObject("paper").put("layout", if (index == 0) "pages" else "continuous") }
                }
            }
            if (!continuous || pages.length() > 1) {
                NotebookButton("‹", enabled = pageIndex > 0) { openPage(pageIndex - 1) }
                Text("${pageIndex + 1} / ${pages.length()}", style = MaterialTheme.typography.labelSmall)
                NotebookButton("›", enabled = pageIndex + 1 < pages.length()) { openPage(pageIndex + 1) }
            }
            if (editable && continuous) NotebookButton("+ Hauteur") {
                extendSheet()
            }
            if (editable && continuous) NotebookButton("+ Largeur") {
                widenSheet()
            }
            if (editable && !continuous) NotebookButton("+ Page") {
                val index = pages.length()
                change { it.getJSONArray("pages").put(notebookPage()) }
                openPage(index)
            }
            val zoomOptions = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f)
            NotebookMenu("${(zoom * 100).roundToInt()} %", zoomOptions.map { "${(it * 100).roundToInt()} %" }) { index ->
                moveSheet(NotebookTransform(Offset.Zero, zoomOptions[index] / zoom, Offset(horizontal.value.toFloat(), scroll.value.toFloat())))
            }
            if (editable) {
                if (autosave.failed) NotebookButton("Réessayer") { autosave.save() }
                Text(autosave.label, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
        HorizontalDivider(color = Divider)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val baseWidth = (maxWidth - 32.dp).coerceIn(1.dp, 900.dp)
            val basePixels = with(LocalDensity.current) { baseWidth.toPx() }
            val viewportPixels = with(LocalDensity.current) { (maxWidth - 32.dp).toPx() }
            val transformOutsideInk by rememberUpdatedState<(NotebookTransform) -> Unit> { gesture ->
                val centeredInset = ((viewportPixels - basePixels * zoom * pageWidth / NotebookWidth) / 2f).coerceAtLeast(0f)
                val origin = Offset(16.dp.value * (basePixels / baseWidth.value) + centeredInset, 14.dp.value * (basePixels / baseWidth.value))
                moveSheet(gesture.copy(pivot = gesture.pivot - origin + Offset(horizontal.value.toFloat(), scroll.value.toFloat())))
            }
            Column(
                Modifier.fillMaxSize().notebookPinch(mode != "ink") { transformOutsideInk(it) }
                    .verticalScroll(scroll, enabled = mode != "ink")
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                key(pageId) {
                    Box(Modifier.horizontalScroll(horizontal, enabled = mode != "ink")) {
                        NotebookSheet(
                            page, paper, baseWidth.value * zoom / NotebookWidth, pageWidth, if (editable) mode else "read",
                            tool, color, width, opacity, penOnly, photoId, activeZone,
                            onEditor = { editor, zone -> editText = editor; activeZone = zone },
                            onText = { html -> editPage { it.put("html", html) } },
                            onHeight = { renderedHeight = it },
                            onTransform = ::moveSheet,
                            placeText = { position ->
                                val id = UUID.randomUUID().toString()
                                editPage { target ->
                                    val zones = target.optJSONArray("textBoxes") ?: JSONArray().also { target.put("textBoxes", it) }
                                    zones.put(JSONObject().put("id", id).put("x", position.x.coerceIn(0f, pageWidth - 360f))
                                        .put("y", position.y.coerceAtLeast(0f)).put("width", 360).put("html", ""))
                                }
                                activeZone = id
                                mode = "text"
                            },
                            updateZone = { id, update ->
                                editPage { it.optJSONArray("textBoxes")?.objects()?.find { zone -> zone.optString("id") == id }?.let(update) }
                            },
                            removeZone = { id ->
                                editPage { target -> target.put("textBoxes", JSONArray(target.optJSONArray("textBoxes")?.objects().orEmpty().filterNot { it.optString("id") == id })) }
                                if (activeZone == id) { activeZone = null; editText = null }
                            },
                            selectPhoto = { photoId = it },
                            movePhoto = { id, position ->
                                editPage { target ->
                                    target.getJSONArray("photos").objects().find { it.optString("id") == id }
                                        ?.put("x", position.x.roundToInt())?.put("y", position.y.roundToInt())
                                }
                            },
                            onInk = { next, growWidth, growHeight ->
                                undo = undo.takeLast(39) + page.getJSONArray("strokes")
                                redo = emptyList()
                                editPage {
                                    it.put("strokes", next)
                                    if (growWidth != null) it.put("width", growWidth)
                                    if (growHeight != null) it.put("height", growHeight)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookButton(label: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.height(38.dp).background(if (selected) OpusculeSoft else Color.Transparent, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (!enabled) Muted.copy(alpha = .45f) else if (selected) Opuscule else Ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun NotebookMenu(label: String, options: List<String>, enabled: Boolean = true, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NotebookButton("$label ▾", enabled) { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEachIndexed { index, option -> DropdownMenuItem(text = { Text(option) }, onClick = { expanded = false; select(index) }) }
        }
    }
}

@Composable
private fun NotebookColorMenu(label: String, colors: List<String>, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NotebookButton("$label ▾") { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            Row(Modifier.padding(6.dp)) {
                colors.forEach { color ->
                    Box(Modifier.size(34.dp).padding(3.dp).background(colorOf(color), RoundedCornerShape(8.dp))
                        .border(1.dp, Divider, RoundedCornerShape(8.dp)).clickable(onClickLabel = color) { expanded = false; select(color) })
                }
            }
        }
    }
}

@Composable
private fun NotebookSheet(
    page: JSONObject,
    paper: JSONObject,
    ratio: Float,
    pageWidth: Float,
    mode: String,
    tool: String,
    color: String,
    width: Int,
    opacity: Float,
    penOnly: Boolean,
    photoId: String?,
    activeZone: String?,
    onEditor: (EditText, String?) -> Unit,
    onText: (String) -> Unit,
    onHeight: (Float) -> Unit,
    onTransform: (NotebookTransform) -> Unit,
    placeText: (Offset) -> Unit,
    updateZone: (String, (JSONObject) -> Unit) -> Unit,
    removeZone: (String) -> Unit,
    selectPhoto: (String) -> Unit,
    movePhoto: (String, Offset) -> Unit,
    onInk: (JSONArray, Int?, Int?) -> Unit,
) {
    val photos = page.getJSONArray("photos").objects()
    val zones = page.optJSONArray("textBoxes")?.objects().orEmpty()
    var textBottom by remember { mutableFloatStateOf(0f) }
    val photoBottom = photos.maxOfOrNull {
        val width = it.optDouble("width", 580.0)
        val height = width / it.optDouble("ratio", 1.0).coerceAtLeast(.1)
        val extent = if (it.optInt("rotation") % 180 != 0) (height + width) / 2 else height
        (it.optDouble("y", 0.0) + extent + 60).toFloat()
    } ?: 0f
    val zoneBottom = zones.maxOfOrNull { it.optDouble("y", 0.0).toFloat() + 180f } ?: 0f
    val pageHeight = maxOf(NotebookHeight, page.optDouble("height", 0.0).toFloat(), textBottom, photoBottom, zoneBottom)
    LaunchedEffect(pageHeight) { onHeight(pageHeight) }
    Box(Modifier.width((pageWidth * ratio).dp)) {
        val spacing = paper.optInt("spacing", 28)
        val spacingX = paper.optInt("spacingX", spacing).coerceIn(12, 80)
        val spacingY = paper.optInt("spacingY", spacing).coerceIn(12, 80)
        val pattern = paper.optString("kind")
        Box(
            Modifier.fillMaxWidth().height((pageHeight * ratio).dp).clipToBounds()
                .background(colorOf(paper.optString("color"), Color.White))
                .drawBehind {
                    val stepX = spacingX * size.width / pageWidth
                    val stepY = spacingY * size.width / pageWidth
                    if (stepX <= 0f || stepY <= 0f) return@drawBehind
                    val guide = Color(0x55818096)
                    var y = 0f
                    while (y < size.height) {
                        if (pattern == "lined" || pattern == "grid") drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f)
                        if (pattern == "dots") {
                            var x = 0f
                            while (x < size.width) { drawCircle(guide, 1.3f, Offset(x, y)); x += stepX }
                        }
                        y += stepY
                    }
                    if (pattern == "grid") {
                        var x = 0f
                        while (x < size.width) { drawLine(guide, Offset(x, 0f), Offset(x, size.height), 1f); x += stepX }
                    }
                },
        ) {
            // The editor fills the paper for text entry. The photo and ink
            // layers use the same origin and scale regardless of the active tool.
            NotebookTextView(page.optString("html"), mode == "text", ratio, { onEditor(it, null) }, onText,
                modifier = Modifier.width((NotebookWidth * ratio).dp).fillMaxHeight()) { textBottom = it }
            photos.forEach { photo ->
                key(photo.optString("id")) {
                    NotebookPhoto(photo, ratio, pageWidth, mode == "photo", photoId, selectPhoto, movePhoto)
                }
            }
            zones.forEach { zone ->
                val id = zone.getString("id")
                key(id) {
                    NotebookTextZone(
                        zone, ratio, pageWidth, mode == "text", activeZone == id,
                        onFocus = { onEditor(it, id) },
                        onText = { html -> updateZone(id) { it.put("html", html) } },
                        onMove = { point -> updateZone(id) { it.put("x", point.x).put("y", point.y) } },
                        onRemove = { removeZone(id) },
                    )
                }
            }
            if (mode == "place-text") {
                val place by rememberUpdatedState(placeText)
                Box(Modifier.matchParentSize().pointerInput(ratio) {
                    detectTapGestures { point -> place(point / (ratio * density)) }
                })
            }
            NotebookInk(page.getJSONArray("strokes"), pageWidth, mode == "ink", tool, color, width, opacity, penOnly, onTransform) { strokes ->
                val added = strokes.length() > page.getJSONArray("strokes").length()
                val newest = strokes.optJSONObject(strokes.length() - 1)
                val edges = if (added && paper.optString("layout") == "continuous" && newest != null) {
                    shapeSamples(newest.optString("tool"), strokePoints(newest))
                } else emptyList()
                onInk(
                    strokes,
                    if (edges.any { it.position.x > pageWidth - 100 }) pageWidth.roundToInt() + 500 else null,
                    if (edges.any { it.position.y > pageHeight - 100 }) pageHeight.roundToInt() + 650 else null,
                )
            }
        }
    }
}

@Composable
private fun NotebookTextView(
    html: String,
    editable: Boolean,
    ratio: Float,
    onEditor: (EditText) -> Unit,
    onText: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    insetX: Int = 65,
    insetY: Int = 60,
    requestFocus: Boolean = false,
    onTextBottom: (Float) -> Unit,
) {
    val change by rememberUpdatedState(onText)
    val measure by rememberUpdatedState(onTextBottom)
    val pixelRatio = ratio * LocalDensity.current.density
    val currentRatio by rememberUpdatedState(pixelRatio)
    val focusPosted = remember { booleanArrayOf(false) }
    AndroidView(
        factory = { context ->
            EditText(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setTextColor(android.graphics.Color.rgb(36, 35, 43))
                gravity = Gravity.TOP or Gravity.START
                isSingleLine = false
                includeFontPadding = false
                setHorizontallyScrolling(false)
                setText(notebookFromHtml(html))
                if (insetX == 0) hint = "Zone de texte"
                setOnFocusChangeListener { _, focused -> if (focused) onEditor(this) }
                fun reportHeight() {
                    val unit = currentRatio
                    if (unit > 0) layout?.let { measure(it.height / unit + insetY + 70) }
                }
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> reportHeight() }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (s != null) change(notebookToHtml(s))
                        post { reportHeight() }
                    }
                })
            }
        },
        update = { editor ->
            val px = pixelRatio
            editor.setPadding((insetX * px).roundToInt(), (insetY * px).roundToInt(), (insetX * px).roundToInt(), 0)
            editor.setTextSize(TypedValue.COMPLEX_UNIT_PX, 21 * px)
            editor.setLineSpacing(0f, 1.3f)
            if (!editable && editor.hasFocus()) editor.clearFocus()
            editor.isFocusableInTouchMode = editable
            editor.isFocusable = editable
            editor.isEnabled = editable
            editor.isClickable = editable
            editor.isLongClickable = editable
            editor.isCursorVisible = editable
            editor.showSoftInputOnFocus = editable
            if (android.os.Build.VERSION.SDK_INT >= 33) editor.isAutoHandwritingEnabled = editable
            if (requestFocus && editable && !focusPosted[0]) {
                focusPosted[0] = true
                editor.post {
                    if (editor.isAttachedToWindow && editor.isEnabled && editor.requestFocusFromTouch()) {
                        editor.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                            .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun NotebookTextZone(
    zone: JSONObject,
    ratio: Float,
    pageWidth: Float,
    editable: Boolean,
    selected: Boolean,
    onFocus: (EditText) -> Unit,
    onText: (String) -> Unit,
    onMove: (Offset) -> Unit,
    onRemove: () -> Unit,
) {
    val width = zone.optDouble("width", 360.0).toFloat().coerceIn(100f, pageWidth)
    val original = Offset(zone.optDouble("x", 0.0).toFloat(), zone.optDouble("y", 0.0).toFloat())
    var position by remember { mutableStateOf<Offset?>(null) }
    var textHeight by remember { mutableFloatStateOf(92f) }
    var removing by remember { mutableStateOf(false) }
    val at = position ?: original
    val move by rememberUpdatedState(onMove)
    Box(Modifier.offset((at.x * ratio).dp, (at.y * ratio).dp).width((width * ratio).dp)) {
        NotebookTextView(
            zone.optString("html"), editable, ratio, onFocus, onText,
            modifier = Modifier.fillMaxWidth().height((textHeight * ratio).dp)
                .then(if (editable && selected) Modifier.border(1.dp, Opuscule) else Modifier),
            insetX = 0, insetY = 2,
            requestFocus = selected,
        ) { textHeight = it.coerceAtLeast(92f) }
        if (editable && selected) {
            Row(
                Modifier.align(Alignment.TopEnd).offset(y = (-33).dp)
                    .background(Surface, RoundedCornerShape(6.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Déplacer", Modifier.pointerInput(original, width, ratio, pageWidth) {
                        detectDragGestures(
                            onDragStart = { position = original },
                            onDragCancel = { position = null },
                            onDragEnd = { position?.let(move); position = null },
                            onDrag = { change, delta ->
                                change.consume()
                                val next = (position ?: original) + delta / (density * ratio)
                                position = Offset(next.x.coerceIn(0f, pageWidth - width), next.y.coerceAtLeast(0f))
                            },
                        )
                    }.padding(horizontal = 8.dp, vertical = 7.dp),
                    color = Ink, style = MaterialTheme.typography.labelSmall,
                )
                NotebookButton("×") { removing = true }
            }
        }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Supprimer cette zone de texte ?") },
        confirmButton = { TextButton(onClick = onRemove) { Text("Supprimer") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Annuler") } },
    )
}

@Composable
private fun NotebookPhoto(
    photo: JSONObject,
    ratio: Float,
    pageWidth: Float,
    placing: Boolean,
    selected: String?,
    select: (String) -> Unit,
    move: (String, Offset) -> Unit,
) {
    val id = photo.optString("id")
    val source = photo.optString("src")
    val bitmap by produceState<Bitmap?>(null, source) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Base64.decode(source.substringAfter(','), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }
    val image = bitmap ?: return
    val width = photo.optDouble("width", 580.0).toFloat()
    val original = Offset(photo.optDouble("x", 0.0).toFloat(), photo.optDouble("y", 0.0).toFloat())
    var preview by remember { mutableStateOf<Offset?>(null) }
    val position = preview ?: original
    val movePhoto by rememberUpdatedState(move)
    Column(
        Modifier.offset((position.x * ratio).dp, (position.y * ratio).dp)
            .width((width * ratio).dp)
            .graphicsLayer { rotationZ = photo.optInt("rotation").toFloat() }
            .then(if (placing && selected == id) Modifier.border(2.dp, Opuscule) else Modifier)
            .then(if (placing) Modifier.clickable { select(id) }.pointerInput(original, width, ratio) {
                detectDragGestures(
                    onDragStart = { select(id); preview = original },
                    onDragCancel = { preview = null },
                    onDragEnd = { preview?.let { movePhoto(id, it) }; preview = null },
                    onDrag = { change, delta ->
                        change.consume()
                        val next = (preview ?: original) + delta / (ratio * density)
                        preview = Offset(next.x.coerceIn(0f, (pageWidth - width).coerceAtLeast(0f)), next.y.coerceAtLeast(0f))
                    },
                )
            } else Modifier),
    ) {
        Image(image.asImageBitmap(), "Photo du carnet", Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
        photo.optString("caption").takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xFF25232D), style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
private fun BoxScope.NotebookInk(
    strokes: JSONArray,
    pageWidth: Float,
    enabled: Boolean,
    tool: String,
    color: String,
    width: Int,
    opacity: Float,
    penOnly: Boolean,
    onTransform: (NotebookTransform) -> Unit,
    onChange: (JSONArray) -> Unit,
) {
    var live by remember { mutableStateOf<NotebookPenStroke?>(null) }
    var inkSize by remember { mutableStateOf(IntSize.Zero) }
    val input = remember { NotebookPenInput() }
    val capture = remember { RequestDisallowInterceptTouchEvent() }
    LaunchedEffect(enabled) {
        if (!enabled) {
            input.reset()
            live = null
        }
    }
    val existing = remember(strokes.toString()) {
        strokes.objects().map { stroke ->
            val points = strokePoints(stroke)
            Triple(stroke, if (isShapeTool(stroke.optString("tool"))) points else smoothInkPoints(points), stroke.optDouble("width", 4.0).toFloat())
        }
    }
    fun commit(stroke: NotebookPenStroke) {
        if (stroke.tool == "eraser") {
            val remaining = existing.filterNot { (saved, points, thickness) ->
                val targets = shapeSamples(saved.optString("tool"), points)
                stroke.points.any { sample ->
                    targets.indices.any { index ->
                        val start = targets[(index - 1).coerceAtLeast(0)].position
                        val delta = targets[index].position - start
                        val origin = sample.position - start
                        val t = ((origin.x * delta.x + origin.y * delta.y) / delta.getDistanceSquared().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val offset = origin - delta * t
                        hypot(offset.x, offset.y) <= 16 + thickness / 2
                    }
                }
            }
            if (remaining.size != strokes.length()) onChange(JSONArray(remaining.map { it.first }))
            return
        }
        val savedPoints = if (isShapeTool(stroke.tool)) listOf(stroke.points.first(), stroke.points.last()) else stroke.points
        val points = JSONArray(savedPoints.map { point ->
            JSONObject().put("x", (point.position.x * 10).roundToInt() / 10.0)
                .put("y", (point.position.y * 10).roundToInt() / 10.0).put("p", point.pressure)
        })
        val saved = JSONObject().put("id", UUID.randomUUID().toString()).put("tool", stroke.tool)
            .put("color", stroke.color).put("width", if (stroke.tool == "highlighter") stroke.width * 5 else stroke.width)
            .put("opacity", stroke.opacity)
            .put("points", points)
        onChange(JSONArray(strokes.objects()).put(saved))
    }
    val inputModifier = if (enabled) {
        Modifier.pointerInteropFilter(requestDisallowInterceptTouchEvent = capture) { event ->
            input.onMotionEvent(event, inkSize.width, inkSize.height, tool, color, width, penOnly,
                capture = { capture(it) }, preview = { live = it }, commit = ::commit, logicalWidth = pageWidth,
                opacity = opacity, transform = onTransform)
        }
    } else Modifier
    InkCanvas(Modifier.matchParentSize().onSizeChanged { inkSize = it }.then(inputModifier)) {
        val scale = size.width / pageWidth
        fun render(points: List<InkPoint>, style: String, ink: Color, strokeWidth: Float, opacity: Float) {
            if (points.isEmpty()) return
            val baseWidth = if (style == "eraser") 34f else strokeWidth
            if (isShapeTool(style)) {
                val start = points.first().position * scale
                val end = points.last().position * scale
                val thickness = baseWidth * scale
                val outline = androidx.compose.ui.graphics.drawscope.Stroke(thickness, cap = StrokeCap.Round)
                when (style) {
                    "line" -> drawLine(ink, start, end, thickness, StrokeCap.Round, alpha = opacity)
                    "circle" -> drawCircle(ink, (end - start).getDistance(), start, alpha = opacity, style = outline)
                    "rectangle" -> {
                        val topLeft = Offset(minOf(start.x, end.x), minOf(start.y, end.y))
                        drawRect(ink, topLeft, androidx.compose.ui.geometry.Size(kotlin.math.abs(end.x - start.x), kotlin.math.abs(end.y - start.y)),
                            alpha = opacity, style = outline)
                    }
                }
                return
            }
            if (style == "highlighter" || style == "eraser") {
                val path = Path().apply { smoothSide(points.map { it.position * scale }) }
                if (points.size == 1) drawCircle(ink, baseWidth * scale / 2, points.first().position * scale, alpha = opacity)
                else drawPath(path, ink, alpha = opacity, style = androidx.compose.ui.graphics.drawscope.Stroke(baseWidth * scale, cap = StrokeCap.Round))
                return
            }
            val thickness = baseWidth * scale
            val path = pressureOutline(points.map { it.copy(position = it.position * scale) }, thickness)
            drawPath(path, ink, alpha = opacity)
        }
        existing.forEach { (stroke, points, strokeWidth) ->
            val tool = stroke.optString("tool")
            render(points, tool, colorOf(stroke.optString("color")), strokeWidth,
                stroke.optDouble("opacity", defaultInkOpacity(tool).toDouble()).toFloat().coerceIn(0f, 1f))
        }
        live?.let { stroke ->
            val thickness = stroke.width.toFloat() * if (stroke.tool == "highlighter") 5f else 1f
            val points = if (isShapeTool(stroke.tool)) stroke.points else smoothInkPoints(stroke.points)
            render(points, stroke.tool, colorOf(stroke.color), thickness, stroke.opacity)
        }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
private fun strokePoints(stroke: JSONObject): List<InkPoint> =
    stroke.optJSONArray("points")?.objects().orEmpty().map {
        InkPoint(Offset(it.optDouble("x").toFloat(), it.optDouble("y").toFloat()), it.optDouble("p", .5).toFloat())
    }
private fun colorOf(value: String, fallback: Color = Color.Black): Color =
    runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(fallback)
