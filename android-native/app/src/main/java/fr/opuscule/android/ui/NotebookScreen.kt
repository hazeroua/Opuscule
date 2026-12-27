package fr.opuscule.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.horizontalScroll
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
    var undo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
    var redo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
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

    fun editPage(id: String = pageId, action: (JSONObject) -> Unit) { book = book.editBookPage(id, action) }

    fun extendSheet() = editPage { it.put("height", renderedHeight.roundToInt() + 650) }
    fun widenSheet() = editPage { it.put("width", pageWidth.roundToInt() + 500) }
    fun moveSheet(gesture: NotebookTransform, grow: Boolean = true): Float {
        val current = camera()
        val target = viewport.transform(current, gesture)
        if (grow && continuous && !reading && abs(gesture.zoom - 1f) < .02f) {
            val near = viewport.remaining(target)
            val growX = gesture.pan.x > 3 && near.x < 52
            val growY = gesture.pan.y > 3 && near.y < 52
            if (growX || growY) editPage {
                if (growX) it.put("width", maxOf(it.optInt("width"), pageWidth.roundToInt() + 500))
                if (growY) it.put("height", maxOf(it.optInt("height"), renderedHeight.roundToInt() + 650))
            }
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
        else if (mode == "read") cameras[pageKey] = NotebookCamera(camera().zoom, viewport.visibleCenter(camera()) - offset)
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
        undo = emptyList()
        redo = emptyList()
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
        undo = undo.takeLast(39) + strokes
        redo = emptyList()
        editPage {
            it.put("strokes", next)
            if (edges.any { point -> point.position.x > pageWidth - 100 }) it.put("width", pageWidth.roundToInt() + 500)
            if (edges.any { point -> point.position.y > renderedHeight - 100 }) it.put("height", renderedHeight.roundToInt() + 650)
        }
        return true
    }

    fun putInk(strokes: JSONArray) = editPage { it.put("strokes", strokes) }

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
                                val aligns = listOf("Gauche", "Centré", "Droite")
                                NotebookMenu(aligns[textState?.paragraph?.align ?: 0], aligns, active) { index -> format { applyParagraph { it.copy(align = index) } } }
                            }
                            "place-text" -> {
                                Text("Dessine la zone sur la feuille, ou touche un endroit", style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
                                NotebookButton("Annuler") { mode = "text" }
                            }
                            "ink" -> {
                                NotebookMenu(tools.getValue(tool), tools.values.toList()) { index ->
                                    val oldTool = tool
                                    tool = tools.keys.elementAt(index)
                                    if (tool == "highlighter") color = "#ffd334"
                                    else if (oldTool == "highlighter") color = inkColors.first()
                                }
                                NotebookColorMenu("Couleur", inkColors, color) { color = it }
                                NotebookMenu("Trait $width", listOf("1", "3", "4", "6", "10", "16", "24")) { width = listOf(1, 3, 4, 6, 10, 16, 24)[it] }
                                if (tool != "eraser") {
                                    val levels = listOf(5, 15, 25, 33, 50, 62, 75, 90, 100)
                                    NotebookMenu("Opacité ${(opacity * 100).roundToInt()} %", levels.map { "$it %" }) { index ->
                                        opacities[tool] = levels[index] / 100f
                                    }
                                }
                                NotebookIcon(Icons.AutoMirrored.Rounded.Undo, "Annuler le trait", enabled = undo.isNotEmpty()) {
                                    redo = redo + page.getJSONArray("strokes")
                                    putInk(undo.last())
                                    undo = undo.dropLast(1)
                                }
                                NotebookIcon(Icons.AutoMirrored.Rounded.Redo, "Rétablir le trait", enabled = redo.isNotEmpty()) {
                                    undo = undo + page.getJSONArray("strokes")
                                    putInk(redo.last())
                                    redo = redo.dropLast(1)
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
        val visible by remember(cameraKey) {
            derivedStateOf {
                val camera = cameras[cameraKey] ?: NotebookCamera()
                val top = currentViewport.origin(camera).y
                val scale = currentViewport.scale(camera)
                val margin = currentViewport.size.height * .5f
                currentFrames.filter { top + it.bounds.bottom * scale > -margin && top + it.bounds.top * scale < currentViewport.size.height + margin }
                    .map { it.id }
            }
        }
        val shown = if (viewportSize == IntSize.Zero) emptyList() else frames.filter { it.id in visible }
        Box(
            Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewportSize = it }
                .notebookWheel { stopFling(); moveLatest(NotebookTransform(it, 1f, Offset.Zero), true) }
                .notebookPinch(
                    enabled = mode != "ink" || !editable,
                    singleFinger = mode != "place-text",
                    anyPointer = reading,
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
                                frame.page, paper, baseScale * layoutZoom / density.density, if (reading) "read" else mode, photoId, activeZone, newZone,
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
                                    updateZone = { id, update ->
                                        editPage(frame.id) { it.optJSONArray("textBoxes")?.objects()?.find { zone -> zone.optString("id") == id }?.let(update) }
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
                        sheet.placeWithLayer((origin.x + bounds.left * scale).roundToInt(), (origin.y + bounds.top * scale).roundToInt()) {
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
        }
    }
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
