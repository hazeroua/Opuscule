package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.opuscule.android.BuildConfig
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.NotebookWidth
import fr.opuscule.android.data.editBook
import fr.opuscule.android.data.editBookPage
import fr.opuscule.android.data.notebookPage
import fr.opuscule.android.data.objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal class NotebookNavigation {
    var beforeLeaving: ((() -> Unit) -> Unit)? = null
    internal val cameras = mutableStateMapOf<Pair<String, String>, NotebookCamera>()
    internal val pages = mutableStateMapOf<String, Int>()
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
    parsed: JSONObject,
    onBack: () -> Unit,
    navigation: NotebookNavigation?,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var book by remember(file.id) { mutableStateOf(parsed) }
    val autosave = rememberFileAutosave(state, file, book, parsed) { it.toString() }
    RegisterFileNavigation(navigation, file.id, autosave)
    var mode by remember { mutableStateOf("ink") }
    val contextToolsScroll = remember(mode) { ScrollState(0) }
    var paperSettings by remember { mutableStateOf(false) }
    var pageIndex by remember(file.id) { mutableIntStateOf(navigation?.pages?.get(file.id) ?: 0) }
    val heights = remember(file.id) { mutableStateMapOf<String, Float>() }
    var tool by remember { mutableStateOf("pen") }
    var previousTool by remember { mutableStateOf("pen") }
    var color by remember { mutableStateOf(inkColors.first()) }
    var width by remember { mutableIntStateOf(4) }
    val opacities = remember { mutableStateMapOf<String, Float>() }
    val opacity = opacities[tool] ?: defaultInkOpacity(tool)
    var drawWithFinger by remember { mutableStateOf(false) }
    val cameras = remember(file.id) { navigation?.cameras ?: mutableStateMapOf() }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var photoId by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<NotebookTextEditor?>(null) }
    var textState by remember { mutableStateOf<NotebookTextState?>(null) }
    var newZone by remember { mutableStateOf<String?>(null) }
    val gestureClaimed = remember { booleanArrayOf(false) }
    val inkPreferences = remember { context.getSharedPreferences("notebook", android.content.Context.MODE_PRIVATE) }
    var instantInk by remember { mutableStateOf(inkPreferences.getBoolean("instant_ink", true)) }
    var activeZone by remember { mutableStateOf<String?>(null) }
    // Earlier and later versions of the page being edited: strokes, text, zones and photos together.
    var undo by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var redo by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var revision by remember { mutableIntStateOf(0) }
    val lastStep = remember { arrayOf("", 0L) }
    val pages = book.getJSONArray("pages")
    val page = pages.getJSONObject(pageIndex.coerceIn(0, pages.length() - 1))
    val pageId = page.getString("id")
    val editable = file.canEdit
    val reading = !editable || mode == "read"
    // Reading unrolls every page in one continuous scroll; editing shows a single one.
    val frames = pageFrames(if (reading) pages.objects() else listOf(page), heights)
    val pageKey = file.id to pageId
    val readKey = file.id to "lecture"
    val cameraKey = if (reading) readKey else pageKey
    // Read in placement and callbacks only: moving the sheet must not recompose the screen.
    fun camera() = cameras[cameraKey] ?: NotebookCamera()
    val pageWidth = notebookPageWidth(page)
    val renderedHeight = heights[pageId] ?: notebookPageHeight(page)
    val paper = book.getJSONObject("paper")
    val continuous = paper.optString("layout") == "continuous"
    val density = LocalDensity.current
    val inset = with(density) { Offset(16.dp.toPx(), 14.dp.toPx()) }
    val baseScale = ((viewportSize.width - 2 * inset.x).coerceIn(1f, with(density) { 900.dp.toPx() })) / NotebookWidth
    fun viewportOf(frames: List<PageFrame>) = NotebookViewport(
        Size(viewportSize.width.toFloat(), viewportSize.height.toFloat()),
        Size(frames.maxOf { it.bounds.right }, frames.last().bounds.bottom), baseScale, inset,
    )
    val viewport = viewportOf(frames)
    // Whole pixels, so that a stroke does not shift when it moves from the pen layer to the sheet.
    fun origin(camera: NotebookCamera) = viewport.origin(camera).let { Offset(it.x.roundToInt().toFloat(), it.y.roundToInt().toFloat()) }
    var layoutZoom by remember(cameraKey) { mutableFloatStateOf(camera().zoom) }
    LaunchedEffect(cameraKey) {
        // Pinching stretches the rendered sheet; it is laid out again once the zoom settles.
        snapshotFlow { (cameras[cameraKey] ?: NotebookCamera()).zoom }.collectLatest {
            if (it != layoutZoom) { delay(140); layoutZoom = it }
        }
    }

    fun change(action: (JSONObject) -> Unit) {
        book = book.editBook(action)
    }

    fun currentPage(): JSONObject = book.getJSONArray("pages").let { it.getJSONObject(pageIndex.coerceIn(0, it.length() - 1)) }

    /** Close changes sharing a [step] are undone together; an empty one stands alone, null is never undone. */
    fun editPage(id: String = pageId, step: String? = "", action: (JSONObject) -> Unit) {
        val before = currentPage()
        if (step != null && before.getString("id") == id) {
            val now = SystemClock.uptimeMillis()
            if (step.isEmpty() || step != lastStep[0] || now - lastStep[1] as Long > 1500) undo = recentHistory(undo + before)
            redo = emptyList()
            lastStep[0] = step
            lastStep[1] = now
        }
        book = book.editBookPage(id, action)
    }

    fun forgetHistory() { undo = emptyList(); redo = emptyList(); lastStep[0] = "" }

    fun extendSheet() = editPage(step = null) { it.put("height", renderedHeight.roundToInt() + 650) }
    fun widenSheet() = editPage(step = null) { it.put("width", pageWidth.roundToInt() + 500) }
    fun moveSheet(gesture: NotebookTransform, grow: Boolean = true): Float {
        val current = camera()
        val target = viewport.transform(current, gesture)
        if (grow && continuous && !reading && abs(gesture.zoom - 1f) < .02f) {
            val near = viewport.remaining(target)
            // Downwards only: the width is chosen in the paper settings.
            if (gesture.pan.y > 3 && near.y < 52) editPage(step = null) { it.put("height", maxOf(it.optInt("height"), renderedHeight.roundToInt() + 650)) }
        }
        cameras[cameraKey] = target
        return (viewport.origin(target) - viewport.origin(current)).getDistance()
    }
    // A lambda, not ::moveSheet: references to a local function compare equal across
    // recompositions, so the state would keep scrolling with the very first dimensions.
    val moveLatest by rememberUpdatedState { gesture: NotebookTransform, grow: Boolean -> moveSheet(gesture, grow) }

    val flingDecay = remember(density) { splineBasedDecay<Float>(density) }
    val fling = remember { arrayOfNulls<Job>(1) }
    fun stopFling() { fling[0]?.cancel() }
    fun startFling(velocity: Offset) {
        stopFling()
        // Along the direction of the throw: the platform curve is undefined for an axis at rest.
        val speed = velocity.getDistance()
        if (speed < with(density) { 50.dp.toPx() }) return
        val direction = velocity / speed
        fling[0] = scope.launch {
            var last = 0f
            AnimationState(0f, speed).animateDecay(flingDecay) {
                val step = value - last
                last = value
                // Stop at the edge of the sheet, when it no longer follows.
                if (step != 0f && moveLatest(NotebookTransform(direction * -step, 1f, Offset.Zero), false) < abs(step) * .1f) cancelAnimation()
            }
        }
    }

    fun releaseEditor() {
        editor?.clearFocus()
        keyboard?.hide()
        editor = null
        textState = null
        activeZone = null
        newZone = null
    }

    fun switchMode(next: String) {
        if (next == mode) return
        stopFling()
        if (mode == "text" || mode == "place-text") releaseEditor()
        val all = pageFrames(pages.objects(), heights)
        val offset = all[pageIndex.coerceIn(all.indices)].bounds.topLeft
        // Keep the same spot of the notebook in view when entering or leaving the reading mode.
        if (next == "read") cameras[readKey] = NotebookCamera(camera().zoom, viewport.visibleCenter(camera()) + offset)
        else if (mode == "read") {
            cameras[pageKey] = NotebookCamera(camera().zoom, viewport.visibleCenter(camera()) - offset)
            forgetHistory() // reading may have moved on to another page
        }
        mode = next
    }

    fun openPage(index: Int) {
        stopFling()
        if (reading) {
            val target = frames[index].bounds
            val zoom = camera().zoom
            cameras[readKey] = NotebookCamera(zoom, Offset(viewport.visibleCenter(camera()).x,
                target.top + (viewport.size.height / 2 - inset.y) / (baseScale * zoom)))
            return
        }
        releaseEditor()
        photoId = null
        forgetHistory()
        pageIndex = index
        navigation?.pages?.set(file.id, index)
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val destination = pageId
            val centerOnPaper = viewport.visibleCenter(camera())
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
                            .put("x", (centerOnPaper.x - 290).coerceIn(0f, pageWidth - 580))
                            .put("y", (centerOnPaper.y - 290 / ratio).coerceAtLeast(0.0))
                            .put("width", 580).put("ratio", ratio).put("caption", "").put("layer", "belowText")
                    }
                }.onSuccess { item ->
                    editPage(destination) { it.getJSONArray("photos").put(item) }
                    photoId = item.getString("id")
                    mode = "photo"
                }.onFailure { state.notify(it.message ?: "Photo impossible à importer", "error") }
            }
        }
    }

    fun format(action: NotebookTextEditor.() -> Unit) {
        editor?.let {
            it.requestFocus()
            it.action()
        }
    }

    fun commitInk(stroke: NotebookPenStroke): Boolean {
        // Two quick strokes can end within one frame: always build on the latest book.
        val strokes = book.getJSONArray("pages").objects().first { it.optString("id") == pageId }.getJSONArray("strokes")
        val next = applyInk(strokes, stroke, UUID.randomUUID().toString()) ?: return false
        val edges = if (continuous && stroke.tool != "eraser") shapeSamples(stroke.tool, stroke.points) else emptyList()
        editPage {
            it.put("strokes", next)
            if (edges.any { point -> point.position.y > renderedHeight - 100 }) it.put("height", renderedHeight.roundToInt() + 650)
        }
        return true
    }

    fun stepHistory(action: String) {
        if (!editable || mode == "read") return
        val back = action == "undo"
        val target = (if (back) undo else redo).lastOrNull() ?: return
        val now = currentPage()
        if (back) { undo = undo.dropLast(1); redo = redo + now } else { redo = redo.dropLast(1); undo = undo + now }
        lastStep[0] = ""
        val zones = target.optJSONArray("textBoxes")
        if (activeZone != null && zones?.objects().orEmpty().none { it.optString("id") == activeZone }) releaseEditor()
        if (target.getJSONArray("photos").objects().none { it.optString("id") == photoId }) photoId = null
        // The sheet keeps its size: it may have grown for something else.
        editPage(target.getString("id"), null) {
            it.put("strokes", target.getJSONArray("strokes")).put("photos", target.getJSONArray("photos")).put("textBoxes", zones)
        }
        revision++
    }

    fun chooseTool(next: String) {
        if (next == "highlighter") color = "#ffd334" else if (tool == "highlighter") color = inkColors.first()
        if (next != tool) previousTool = tool
        tool = next
    }

    val performPen by rememberUpdatedState { action: String ->
        when (action) {
            "next" -> if (pageIndex + 1 < pages.length()) openPage(pageIndex + 1)
            "previous" -> if (pageIndex > 0) openPage(pageIndex - 1)
            "undo", "redo" -> stepHistory(action)
            "keyboard" -> if (editable) switchMode(if (mode == "ink") "text" else "ink")
            // A click brings the tool out, a second one returns to the previous tool.
            "eraser", "highlighter" -> if (editable) {
                if (mode != "ink") { switchMode("ink"); if (tool != action) chooseTool(action) }
                else chooseTool(if (tool != action) action else previousTool.takeIf { it != action } ?: "pen")
            }
        }
    }
    val penButtons = remember { PenButtons(inkPreferences) { performPen(it) } }
    var penSettings by remember { mutableStateOf(false) }
    LaunchedEffect(penSettings) { penButtons.listening = penSettings; penButtons.heard = null }
    LaunchedEffect(penButtons.xiaomi, penButtons.squeezeTaken) {
        if (penButtons.xiaomi && penButtons.squeezeTaken && !inkPreferences.getBoolean("squeeze_steps_told", false)) {
            inkPreferences.edit().putBoolean("squeeze_steps_told", true).apply()
            penSettings = true
        }
    }
    LifecycleResumeEffect(penButtons) {
        PenButtons.active = penButtons
        penButtons.pinchSetting = XiaomiPen.setting(context, "stylus_pinch_status")
        penButtons.doubleTapSetting = XiaomiPen.setting(context, "stylus_double_click_status")
        val xiaomi = XiaomiPen(context) { penButtons.xiaomi = it }.also { it.start() }
        onPauseOrDispose {
            xiaomi.stop()
            penButtons.reset()
            if (PenButtons.active === penButtons) PenButtons.active = null
        }
    }

    var exporting by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf<NotebookExport?>(null) }
    fun export() {
        exporting = true
        scope.launch {
            runCatching { exportNotebook(context, book, file.name.replace(Regex("\\.json$", RegexOption.IGNORE_CASE), "")) }
                .onSuccess { exported = it }
                .onFailure { state.notify("Export impossible : ${it.message}", "error") }
            exporting = false
        }
    }

    if (reading) {
        val currentFrames by rememberUpdatedState(frames)
        val currentViewport by rememberUpdatedState(viewport)
        LaunchedEffect(readKey) {
            snapshotFlow {
                val camera = cameras[readKey] ?: NotebookCamera()
                val y = (currentViewport.size.height * .4f - currentViewport.origin(camera).y) / currentViewport.scale(camera)
                if (currentViewport.size.height == 0f) -1 else currentFrames.indexOfLast { it.bounds.top <= y }.coerceAtLeast(0)
            }.collect {
                if (it >= 0) {
                    pageIndex = it
                    navigation?.pages?.set(file.id, it)
                }
            }
        }
    }
    BackHandler { if (penSettings) penSettings = false else autosave.save(onBack) }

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
            Modifier.fillMaxWidth().height(48.dp).background(Surface).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editable) {
                Row(
                    Modifier.background(SurfacePressed, RoundedCornerShape(9.dp)).padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NotebookIcon(Icons.Rounded.Draw, "Stylet", selected = mode == "ink") { switchMode("ink") }
                    NotebookIcon(Icons.Rounded.Keyboard, "Clavier", selected = mode == "text" || mode == "place-text") { switchMode("text") }
                    NotebookIcon(Icons.Rounded.Image, "Photo", selected = mode == "photo") {
                        switchMode("photo")
                        photoId = photoId ?: page.getJSONArray("photos").optJSONObject(0)?.optString("id")
                    }
                    NotebookIcon(Icons.AutoMirrored.Rounded.MenuBook, "Lecture", selected = mode == "read") {
                        switchMode("read")
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(contextToolsScroll).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editable) {
                        if (mode == "ink" || mode == "text" || mode == "photo") {
                            NotebookIcon(Icons.AutoMirrored.Rounded.Undo, "Annuler", enabled = undo.isNotEmpty()) { stepHistory("undo") }
                            NotebookIcon(Icons.AutoMirrored.Rounded.Redo, "Rétablir", enabled = redo.isNotEmpty()) { stepHistory("redo") }
                        }
                        when (mode) {
                            "text" -> {
                                NotebookButton("+ Zone de texte") { releaseEditor(); mode = "place-text" }
                                val style = textState?.style
                                val active = style != null
                                val families = listOf(null, "serif", "monospace", "cursive")
                                val familyNames = listOf("Sans", "Serif", "Mono", "Manuscrite")
                                val fonts = listOf(FontFamily.SansSerif, FontFamily.Serif, FontFamily.Monospace, FontFamily.Cursive)
                                NotebookMenu("Police : ${familyNames[families.indexOf(style?.family).coerceAtLeast(0)]}", familyNames, active, fonts) { index ->
                                    format { applyStyle { it.copy(family = families[index]) } }
                                }
                                val sizes = listOf(12, 14, 16, 18, 21, 24, 28, 32, 40, 48, 64, 80)
                                NotebookMenu("Taille ${style?.size ?: NotebookTextSize}", sizes.map(Int::toString), active) { index ->
                                    format { applyStyle { it.copy(size = sizes[index]) } }
                                }
                                NotebookIcon(Icons.Rounded.FormatBold, "Gras", active, style?.bold == true) { format { toggleBold() } }
                                NotebookIcon(Icons.Rounded.FormatItalic, "Italique", active, style?.italic == true) { format { toggleItalic() } }
                                NotebookIcon(Icons.Rounded.FormatUnderlined, "Souligné", active, style?.underline == true) { format { toggleUnderline() } }
                                NotebookIcon(Icons.Rounded.FormatStrikethrough, "Barré", active, style?.strike == true) { format { toggleStrike() } }
                                NotebookColorMenu("Couleur", inkColors, style?.color?.let { "#%06x".format(it and 0xffffff) } ?: inkColors.first(), active) { value ->
                                    format { applyStyle { it.copy(color = inkColor(value)) } }
                                }
                                NotebookIcon(Icons.AutoMirrored.Rounded.FormatListBulleted, "Liste à puces", active, textState?.paragraph?.bullet == true) { format { toggleBullets() } }
                                val paragraph = textState?.paragraph
                                val kinds = listOf("Texte", "Titre 1", "Titre 2", "Titre 3", "À puces", "Numéroté", "Citation")
                                val kind = when {
                                    paragraph == null -> 0
                                    paragraph.heading > 0 -> paragraph.heading
                                    paragraph.bullet -> 4
                                    paragraph.number > 0 -> 5
                                    paragraph.quote -> 6
                                    else -> 0
                                }
                                NotebookMenu(if (kind == 0) "Paragraphe" else kinds[kind], kinds, active) { index ->
                                    if (index != kind) format {
                                        when (index) {
                                            4 -> toggleBullets()
                                            5 -> toggleNumbers()
                                            6 -> toggleQuote()
                                            else -> setHeading(index)
                                        }
                                    }
                                }
                                NotebookButton("Markdown", active) { format { convertMarkdown() } }
                                val aligns = listOf("Gauche", "Centré", "Droite")
                                NotebookMenu(aligns[textState?.paragraph?.align ?: 0], aligns, active) { index -> format { applyParagraph { it.copy(align = index) } } }
                            }
                            "place-text" -> {
                                Text("Dessine la zone sur la feuille, ou touche un endroit", style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
                                NotebookButton("Annuler") { mode = "text" }
                            }
                            "ink" -> {
                                NotebookMenu(tools.getValue(tool), tools.values.toList()) { index ->
                                    chooseTool(tools.keys.elementAt(index))
                                }
                                NotebookColorMenu("Couleur", inkColors, color) { color = it }
                                NotebookMenu("Trait $width", listOf("1", "3", "4", "6", "10", "16", "24")) { width = listOf(1, 3, 4, 6, 10, 16, 24)[it] }
                                if (tool != "eraser") {
                                    val levels = listOf(5, 15, 25, 33, 50, 62, 75, 90, 100)
                                    NotebookMenu("Opacité ${(opacity * 100).roundToInt()} %", levels.map { "$it %" }) { index ->
                                        opacities[tool] = levels[index] / 100f
                                    }
                                }
                                NotebookIcon(Icons.Rounded.TouchApp, "Dessiner au doigt", selected = drawWithFinger) { drawWithFinger = !drawWithFinger }
                            }
                            "photo" -> {
                                val selected = page.getJSONArray("photos").objects().find { it.optString("id") == photoId }
                                NotebookIcon(Icons.Rounded.AddPhotoAlternate, "Importer une photo") { photoPicker.launch("image/*") }
                                NotebookIcon(Icons.Rounded.DeleteOutline, "Supprimer la photo", enabled = selected != null) {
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
                                    val size = (item.optInt("width", 580) + delta).coerceIn(100, pageWidth.roundToInt())
                                    item.put("width", size).put("x", item.optInt("x").coerceAtMost(pageWidth.toInt() - size))
                                }
                                fun rotatePhoto(delta: Int) = updatePhoto { item ->
                                    item.put("rotation", (item.optInt("rotation") + delta + 360) % 360)
                                }
                                NotebookIcon(Icons.Rounded.PhotoSizeSelectSmall, "Réduire la photo", enabled = selected != null) { resizePhoto(-80) }
                                NotebookIcon(Icons.Rounded.OpenInFull, "Agrandir la photo", enabled = selected != null) { resizePhoto(80) }
                                NotebookIcon(Icons.Rounded.RotateLeft, "Pivoter la photo à gauche", enabled = selected != null) { rotatePhoto(-90) }
                                NotebookIcon(Icons.Rounded.RotateRight, "Pivoter la photo à droite", enabled = selected != null) { rotatePhoto(90) }
                                val layer = if (selected?.optString("layer") == "belowText") "Sous le texte" else "Sur le texte"
                                NotebookMenu(layer, listOf("Sous le texte", "Sur le texte"), enabled = selected != null) {
                                    index -> updatePhoto { it.put("layer", if (index == 0) "belowText" else "aboveText") }
                                }
                            }
                        }
                    }
                    if (editable && (mode == "ink" || mode == "text")) NotebookIcon(Icons.Rounded.SettingsRemote, "Gestes du stylet", selected = penSettings) { penSettings = !penSettings }
                    if (editable && mode != "read") {
                        NotebookIcon(Icons.Rounded.Tune, "Réglages du papier") { paperSettings = true }
                        if (!continuous) NotebookIcon(Icons.AutoMirrored.Rounded.NoteAdd, "Ajouter une page") {
                            val index = pages.length()
                            change { it.getJSONArray("pages").put(notebookPage()) }
                            openPage(index)
                        }
                    }
                    if (autosave.failed) NotebookButton("Réessayer") { autosave.save() }
                }
                if (contextToolsScroll.canScrollForward) {
                    Spacer(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(10.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, Surface))))
                }
            }
            NotebookIcon(Icons.Rounded.Download, "Exporter en JSON et en PDF", enabled = !exporting) { export() }
            if (!continuous || pages.length() > 1) {
                NotebookIcon(Icons.Rounded.ChevronLeft, "Page précédente", enabled = pageIndex > 0) { openPage(pageIndex - 1) }
                Text("${pageIndex + 1} / ${pages.length()}", style = MaterialTheme.typography.labelSmall)
                NotebookIcon(Icons.Rounded.ChevronRight, "Page suivante", enabled = pageIndex + 1 < pages.length()) { openPage(pageIndex + 1) }
            }
            NotebookZoomMenu({ camera().zoom }) { target ->
                stopFling()
                moveSheet(NotebookTransform(Offset.Zero, target / camera().zoom, viewport.center))
            }
        }
        exported?.let { files ->
            AlertDialog(
                onDismissRequest = { exported = null },
                title = { Text("Carnet exporté") },
                text = { Text("Le JSON et le PDF sont dans ${files.folder}.") },
                confirmButton = {
                    if (files.pdf != null) Row {
                        TextButton(onClick = {
                            exported = null
                            runCatching { context.startActivity(shareExport(files)) }.onFailure { state.notify("Partage impossible", "error") }
                        }) { Text("Partager") }
                        TextButton(onClick = {
                            exported = null
                            runCatching { context.startActivity(openPdf(files.pdf)) }.onFailure { state.notify("Aucune application ne lit les PDF", "error") }
                        }) { Text("Ouvrir le PDF") }
                    }
                },
                dismissButton = { TextButton(onClick = { exported = null }) { Text("Fermer") } },
            )
        }
        if (paperSettings) AlertDialog(
            onDismissRequest = { paperSettings = false },
            title = { Text("Réglages du papier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    NotebookMenu(if (continuous) "Feuille continue" else "Pages", listOf("Pages", "Feuille continue")) { index ->
                        change { it.getJSONObject("paper").put("layout", if (index == 0) "pages" else "continuous") }
                    }
                    NotebookMenu(patterns[paper.optString("kind")] ?: "Motif", patterns.values.toList()) { index ->
                        change { it.getJSONObject("paper").put("kind", patterns.keys.elementAt(index)) }
                    }
                    NotebookColorMenu("Couleur du papier", paperColors, paper.optString("color")) { value -> change { it.getJSONObject("paper").put("color", value) } }
                    if (paper.optString("kind") != "plain") {
                        val spacings = listOf(16, 22, 28, 36, 48)
                        listOf("X" to "horizontal", "Y" to "vertical").forEach { (axis, label) ->
                            val distance = paper.optInt("spacing$axis", paper.optInt("spacing", 28))
                            NotebookMenu("Espacement $label · $distance", spacings.map { "$it px" }) { index ->
                                change { it.getJSONObject("paper").put("spacing$axis", spacings[index]) }
                            }
                        }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 33) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Encre instantanée", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Switch(instantInk, {
                            instantInk = it
                            inkPreferences.edit().putBoolean("instant_ink", it).apply()
                        })
                    }
                    if (continuous) Row {
                        NotebookButton("+ Hauteur") { extendSheet() }
                        NotebookButton("+ Largeur") { widenSheet() }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { paperSettings = false }) { Text("Fermer") } },
        )
        HorizontalDivider(color = Divider)
        val currentFrames by rememberUpdatedState(frames)
        val currentViewport by rememberUpdatedState(viewport)
        // What to lay out of each page in sight, by steps of half a screen: scrolling rarely recomposes.
        val windows by remember(cameraKey) {
            derivedStateOf {
                val camera = cameras[cameraKey] ?: NotebookCamera()
                val top = currentViewport.origin(camera).y
                val scale = currentViewport.scale(camera)
                val margin = currentViewport.size.height * .5f
                currentFrames.filter { top + it.bounds.bottom * scale > -margin && top + it.bounds.top * scale < currentViewport.size.height + margin }
                    .associate { it.id to currentViewport.window(camera, layoutZoom, it.bounds) }
            }
        }
        val shown = if (viewportSize == IntSize.Zero) emptyList() else frames.filter { it.id in windows }
        Box(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewportSize = it }
                .notebookWheel { stopFling(); moveLatest(NotebookTransform(it, 1f, Offset.Zero), true) }
                .notebookPinch(
                    enabled = mode != "ink" || !editable,
                    singleFinger = mode != "place-text",
                    anyPointer = reading,
                    penPans = mode == "text",
                    blocked = { gestureClaimed[0] },
                    onStart = ::stopFling,
                    onFling = ::startFling,
                ) { moveLatest(it, true) },
        ) {
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    shown.forEach { frame ->
                        key(frame.id) {
                            NotebookSheet(
                                frame.page, paper, baseScale * layoutZoom / density.density, if (reading) "read" else mode, photoId, activeZone, newZone, windows.getValue(frame.id),
                                NotebookSheetActions(
                                    editor = { view, zone -> editor = view; activeZone = zone },
                                    textState = { textState = it },
                                    deselect = ::releaseEditor,
                                    height = { heights[frame.id] = it },
                                    grab = { gestureClaimed[0] = it },
                                    place = { area ->
                                        val id = UUID.randomUUID().toString()
                                        editPage { target ->
                                            val zones = target.optJSONArray("textBoxes") ?: JSONArray().also { target.put("textBoxes", it) }
                                            zones.put(JSONObject().put("id", id).put("x", area.left.toDouble()).put("y", area.top.toDouble())
                                                .put("width", area.width.toDouble()).put("height", area.height.toDouble()).put("html", ""))
                                        }
                                        activeZone = id
                                        newZone = id
                                        mode = "text"
                                    },
                                    updateZone = { id, step, update ->
                                        editPage(frame.id, if (step.isEmpty()) "" else "$id $step") { it.optJSONArray("textBoxes")?.objects()?.find { zone -> zone.optString("id") == id }?.let(update) }
                                    },
                                    removeZone = { id ->
                                        releaseEditor()
                                        editPage(frame.id) { target ->
                                            target.put("textBoxes", JSONArray(target.optJSONArray("textBoxes")?.objects().orEmpty().filterNot { it.optString("id") == id }))
                                        }
                                    },
                                    selectPhoto = { photoId = it },
                                    movePhoto = { id, position ->
                                        editPage { target ->
                                            target.getJSONArray("photos").objects().find { it.optString("id") == id }
                                                ?.put("x", position.x.roundToInt())?.put("y", position.y.roundToInt())
                                        }
                                    },
                                    resizePhoto = { id, width ->
                                        editPage { target ->
                                            target.getJSONArray("photos").objects().find { it.optString("id") == id }?.let {
                                                val size = width.roundToInt().coerceIn(100, pageWidth.roundToInt())
                                                it.put("width", size).put("x", it.optInt("x").coerceIn(0, pageWidth.roundToInt() - size))
                                            }
                                        }
                                    },
                                    history = ::stepHistory,
                                    revision = revision,
                                ),
                            )
                        }
                    }
                },
            ) { children, constraints ->
                val sheets = children.map { it.measure(Constraints()) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val camera = camera()
                    val origin = origin(camera)
                    val scale = viewport.scale(camera)
                    sheets.forEachIndexed { index, sheet ->
                        val bounds = shown[index].bounds
                        val stretch = camera.zoom / layoutZoom
                        val shift = windowShift(windows.getValue(shown[index].id), baseScale * layoutZoom)
                        sheet.placeWithLayer((origin.x + bounds.left * scale + shift.x * stretch).roundToInt(), (origin.y + bounds.top * scale + shift.y * stretch).roundToInt()) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = camera().zoom / layoutZoom
                            scaleY = scaleX
                        }
                    }
                }
            }
            if (mode == "ink" && editable && viewportSize != IntSize.Zero) key(instantInk) {
                val strokes = page.getJSONArray("strokes")
                AndroidView(
                    factory = { NotebookInkView(it, instantInk) },
                    update = { view ->
                        view.tool = tool
                        view.color = color
                        view.strokeWidth = width
                        view.opacity = opacity
                        view.penOnly = !drawWithFinger
                        view.heldTool = penButtons::land
                        view.frame = { camera().let { InkFrame(origin(it), viewport.scale(it), pageWidth, renderedHeight) } }
                        view.onStroke = ::commitInk
                        view.onTransform = { moveLatest(it, true) }
                        view.onTouchStart = ::stopFling
                        view.onFling = ::startFling
                        view.strokesShown(strokes)
                    },
                    onRelease = { it.release() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (penSettings) NotebookPenPanel(penButtons) { penSettings = false }
        }
    }
}

/** Not a dialog: another window would receive the pen's signals instead of the activity. */
@Composable
private fun BoxScope.NotebookPenPanel(pen: PenButtons, close: () -> Unit) {
    Box(Modifier.matchParentSize().background(Color(0x55000000)).pointerInput(Unit) { detectTapGestures { close() } })
    Column(
        Modifier.align(Alignment.TopCenter).padding(12.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(14.dp)).background(Surface)
            .pointerInput(Unit) { detectTapGestures {} }.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tester mon stylet", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Ink)
            NotebookButton("Fermer", onClick = close)
        }
        Text(
            if (pen.xiaomi) "Ton stylet est tactile, sans bouton : pince-le une fois, tape-le deux fois ou glisse le doigt dessus."
            else "Approche le stylet de l’écran, puis appuie sur un bouton, pince-le ou glisse le doigt dessus.",
            style = MaterialTheme.typography.bodySmall, color = Muted,
        )
        if (pen.xiaomi && !pen.squeezeTaken && "squeeze" !in pen.received) Text(
            "Le réglage de la tablette est bon. Pince le stylet une fois pour vérifier.", style = MaterialTheme.typography.labelLarge, color = Opuscule)
        if (pen.squeezeTaken && (pen.xiaomi || pen.pinchSetting != null)) Column(
            Modifier.fillMaxWidth().background(OpusculeSoft, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(if (pen.pinchSetting == 0) "Le pincement est désactivé sur la tablette" else "Le pincement ouvre le menu de HyperOS", style = MaterialTheme.typography.labelLarge, color = Opuscule)
            listOf(
                "Opuscule ne peut pas changer ce réglage à ta place. À faire une seule fois :",
                "1. Ouvre Paramètres de la tablette › Stylet et clavier › Stylet › Actions (les noms peuvent varier un peu).",
                "2. Pincer : choisis la roue des couleurs, ou toute autre action que le panneau de raccourcis. Jamais « Désactivé ».",
                "3. Taper deux fois : choisis une action différente de celle du pincement, pas « Désactivé » non plus.",
                "4. Reviens ici et pince le stylet : « Signal reçu » doit s’afficher.",
            ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Ink) }
            val context = LocalContext.current
            NotebookButton("Ouvrir les réglages du stylet", selected = true) { XiaomiPen.openPenSettings(context) }
        }
        val heard = pen.heard
        Text(
            if (heard == null) "En attente d’un signal…" else "Signal reçu : ${penSourceName(heard)}",
            Modifier.fillMaxWidth().background(if (heard == null) SurfacePressed else OpusculeSoft, RoundedCornerShape(8.dp)).padding(10.dp),
            color = if (heard == null) Muted else Opuscule, style = MaterialTheme.typography.labelLarge,
        )
        // A Focus Pen Pro has no button: they only show if one is pressed, on another pen.
        val shown = (if (pen.xiaomi) xiaomiGestures + listOf("primary", "secondary").filter { it in pen.received } else listOf("primary", "secondary")) +
            pen.actions.keys.filter { it.startsWith("key:") || it == heard || it == "tertiary" || it == "tail" }.sorted()
        shown.distinct().forEach { source ->
            Row(
                Modifier.fillMaxWidth().background(if (source == heard) OpusculeSoft else Color.Transparent, RoundedCornerShape(8.dp)).padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(penSourceName(source), style = MaterialTheme.typography.labelMedium, color = Ink)
                    if (pen.xiaomi && source in xiaomiGestures) Text(
                        when {
                            source == "squeeze" && pen.squeezeTaken -> "Gardé par la tablette"
                            source == "doubletap" && pen.doubleTapSetting == 0 -> "Désactivé sur la tablette"
                            source == "doubletap" && pen.doubleTapSetting != null && pen.doubleTapSetting == pen.pinchSetting -> "Même action que le pincement sur la tablette : change l’une des deux"
                            source in pen.received -> "Déjà reçu"
                            else -> "Pas encore reçu"
                        }, style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                NotebookMenu(penActions[pen.actions[source]] ?: "Rien", penActions.values.toList()) { pen.assign(source, penActions.keys.elementAt(it)) }
            }
        }
        Text("Mode d’emploi", style = MaterialTheme.typography.titleSmall, color = Ink)
        (if (pen.xiaomi) listOf(
            "Pince une fois : la gomme sort, un second pincement rend l’outil précédent.",
            "Garde le stylet pincé en écrivant : la gomme ne dure que ce temps-là.",
            "Tape deux fois dessus : le dernier geste est annulé.",
            "Glisse le doigt dessus : la page change.",
        ) else listOf(
            "Garde le bouton enfoncé et écris : la gomme ou le surligneur ne dure que ce temps-là.",
            "Clique sans écrire : l’outil reste choisi, un second clic rend le précédent.",
            "L’embout gomme efface toujours, sans réglage.",
            "Un signal inconnu s’ajoute à cette liste dès qu’il est reçu. Si rien ne s’affiche, la tablette garde ce bouton pour elle : regarde ses réglages de stylet.",
        )).plus("En mode Clavier, glisse le stylet pour te déplacer et touche une zone pour y écrire.")
            .forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Ink) }
        if (pen.xiaomi) Text(
            "Opuscule ${BuildConfig.VERSION_NAME} · pincement ${pen.pinchSetting ?: "?"} · double tape ${pen.doubleTapSetting ?: "?"} · reçus : ${pen.received.joinToString { penSourceName(it) }.ifEmpty { "aucun" }}",
            style = MaterialTheme.typography.bodySmall, color = Muted,
        )
    }
}

/** The last versions of a page, fewer when its text is very long: each keeps its own copy of what was edited. */
internal fun recentHistory(versions: List<JSONObject>): List<JSONObject> {
    val texts = java.util.IdentityHashMap<String, Unit>()
    var size = 0L
    val kept = versions.asReversed().take(80).takeWhile { version ->
        version.optJSONArray("textBoxes")?.objects().orEmpty().forEach { val html = it.optString("html"); if (texts.put(html, Unit) == null) size += html.length }
        size < 6_000_000
    }
    return kept.asReversed().ifEmpty { versions.takeLast(1) }
}

internal class PageFrame(val page: JSONObject, val bounds: Rect) {
    val id: String = page.getString("id")
}

/** Pages stacked from top to bottom and centered, in sheet units. */
internal fun pageFrames(pages: List<JSONObject>, heights: Map<String, Float>): List<PageFrame> {
    val widest = pages.maxOf(::notebookPageWidth)
    var top = 0f
    return pages.map { page ->
        val left = (widest - notebookPageWidth(page)) / 2
        val height = maxOf(heights[page.getString("id")] ?: 0f, notebookPageHeight(page))
        PageFrame(page, Rect(left, top, left + notebookPageWidth(page), top + height)).also { top += height + 24f }
    }
}

/** Reads the zoom by itself so that pinching does not recompose the whole notebook. */
@Composable
private fun NotebookZoomMenu(zoom: () -> Float, select: (Float) -> Unit) {
    val options = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f)
    NotebookMenu("${(zoom() * 100).roundToInt()} %", options.map { "${(it * 100).roundToInt()} %" }) { select(options[it]) }
}

@Composable
private fun NotebookIcon(
    icon: ImageVector, label: String, enabled: Boolean = true, selected: Boolean? = null, onClick: () -> Unit,
) {
    val accent = if (LocalIsDarkTheme.current) Color(0xFFD8CCFF) else Color(0xFF5534A2)
    val shape = RoundedCornerShape(7.dp)
    val action = if (selected == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        else Modifier.selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
    Box(
        Modifier.size(38.dp).clip(shape).background(if (selected == true) accent.copy(alpha = .14f) else Color.Transparent).then(action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (!enabled) Muted.copy(alpha = .45f) else if (selected == true) accent else Ink, modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun NotebookButton(label: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.height(38.dp).background(if (selected) OpusculeSoft else Color.Transparent, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (!enabled) Muted.copy(alpha = .45f) else if (selected) Opuscule else Ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun NotebookMenu(label: String, options: List<String>, enabled: Boolean = true, fonts: List<FontFamily>? = null, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NotebookButton("$label ▾", enabled) { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEachIndexed { index, option -> DropdownMenuItem(text = { Text(option, fontFamily = fonts?.get(index)) }, onClick = { expanded = false; select(index) }) }
        }
    }
}

@Composable
private fun NotebookColorMenu(label: String, colors: List<String>, current: String, enabled: Boolean = true, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NotebookButton("$label ▾", enabled) { expanded = true }
            Box(Modifier.size(14.dp).background(Color(inkColor(current)), RoundedCornerShape(4.dp)).border(1.dp, Divider, RoundedCornerShape(4.dp)))
        }
        DropdownMenu(expanded, { expanded = false }) {
            Row(Modifier.padding(6.dp)) {
                colors.forEach { color ->
                    Box(Modifier.size(34.dp).padding(3.dp).background(Color(inkColor(color)), RoundedCornerShape(8.dp))
                        .border(1.dp, Divider, RoundedCornerShape(8.dp)).clickable(onClickLabel = color) { expanded = false; select(color) })
                }
            }
        }
    }
}
