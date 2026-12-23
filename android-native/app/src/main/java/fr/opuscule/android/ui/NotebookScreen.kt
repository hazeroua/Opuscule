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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.RequestDisallowInterceptTouchEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
private val tools = linkedMapOf("pen" to "Stylo", "highlighter" to "Fluo", "pencil" to "Crayon", "eraser" to "Gomme")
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
    val token = state.token ?: return
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var remote by remember(file.id) { mutableStateOf(file) }
    var book by remember(file.id) { mutableStateOf(parsed) }
    var lastSaved by remember(file.id) { mutableStateOf(parsed) }
    var saving by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("text") }
    var pageIndex by remember { mutableIntStateOf(0) }
    var renderedHeight by remember { mutableFloatStateOf(NotebookHeight) }
    var tool by remember { mutableStateOf("pen") }
    var color by remember { mutableStateOf(inkColors.first()) }
    var width by remember { mutableIntStateOf(4) }
    var penOnly by remember { mutableStateOf(false) }
    var photoId by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf<EditText?>(null) }
    var undo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
    var redo by remember { mutableStateOf<List<JSONArray>>(emptyList()) }
    val scroll = rememberScrollState()
    val pages = book.getJSONArray("pages")
    val page = pages.getJSONObject(pageIndex)
    val pageId = page.getString("id")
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
    val extend by rememberUpdatedState(::extendSheet)
    LaunchedEffect(continuous, editable, pageId) {
        if (continuous && editable) {
            snapshotFlow { scroll.value > 0 && scroll.maxValue - scroll.value < 60 }
                .distinctUntilChanged().collect { atEnd -> if (atEnd) extend() }
        }
    }

    fun save(after: (() -> Unit)? = null) {
        if (saving) return
        if (book === lastSaved) {
            after?.invoke()
            return
        }
        val snapshot = book
        saving = true
        scope.launch {
            runCatching { state.api.updateFile(token, remote, snapshot.toString()) }
                .onSuccess {
                    remote = it
                    lastSaved = snapshot
                    if (book === snapshot) after?.invoke()
                }
                .onFailure(state::handle)
            saving = false
        }
    }

    val requestLeave by rememberUpdatedState<( () -> Unit) -> Unit> { action -> save(action) }
    DisposableEffect(navigation, file.id) {
        navigation?.beforeLeaving = { action -> requestLeave(action) }
        onDispose { navigation?.beforeLeaving = null }
    }

    fun openPage(index: Int) {
        editText = null
        photoId = null
        undo = emptyList()
        redo = emptyList()
        renderedHeight = NotebookHeight
        pageIndex = index
        scope.launch { scroll.scrollTo(0) }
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
        editPage { it.put("html", notebookToHtml(editor.text)) }
    }

    fun putInk(strokes: JSONArray) = editPage { it.put("strokes", strokes) }
    if (book !== lastSaved) BackHandler { save(onBack) }

    Column(Modifier.fillMaxSize().background(Canvas).imePadding()) {
        if (navigation == null) Row(
            Modifier.fillMaxWidth().background(Surface)
                .statusBarsPadding()
                .height(42.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NotebookButton("‹") { save(onBack) }
            Text(book.optString("title", file.name), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleSmall)
            if (editable) NotebookButton(if (saving) "Enregistrement…" else "Enregistrer", enabled = !saving && book !== lastSaved) { save() }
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
                    "ink" -> {
                        NotebookMenu(tools.getValue(tool), tools.values.toList()) { index ->
                            val oldTool = tool
                            tool = tools.keys.elementAt(index)
                            if (tool == "highlighter") color = "#ffd334"
                            else if (oldTool == "highlighter") color = inkColors.first()
                        }
                        NotebookColorMenu("Couleur", inkColors) { color = it }
                        NotebookMenu("Trait $width", listOf("1", "3", "4", "6", "10", "16", "24")) { width = listOf(1, 3, 4, 6, 10, 16, 24)[it] }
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
                            item.put("width", size).put("x", item.optInt("x").coerceAtMost(1000 - size))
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
                    NotebookMenu("Espacement", spacings.map { "$it px" }) { index ->
                        change { it.getJSONObject("paper").put("spacing", spacings[index]) }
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
            if (editable && continuous) NotebookButton("+ Espace") {
                extendSheet()
            }
            if (editable && !continuous) NotebookButton("+ Page") {
                val index = pages.length()
                change { it.getJSONArray("pages").put(notebookPage()) }
                openPage(index)
            }
            if (editable && navigation != null) {
                NotebookButton(if (saving) "Enregistrement…" else "Enregistrer", enabled = !saving && book !== lastSaved) { save() }
            }
        }
        HorizontalDivider(color = Divider)
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll, enabled = mode != "ink")
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            key(pageId) {
                NotebookSheet(
                    page, paper, if (editable) mode else "read", tool, color, width, penOnly, photoId,
                    onEditor = { editText = it },
                    onText = { html -> editPage { it.put("html", html) } },
                    onHeight = { renderedHeight = it },
                    selectPhoto = { photoId = it },
                    movePhoto = { id, position ->
                        editPage { target ->
                            target.getJSONArray("photos").objects().find { it.optString("id") == id }
                                ?.put("x", position.x.roundToInt())?.put("y", position.y.roundToInt())
                        }
                    },
                    onInk = { next, growTo ->
                        undo = undo.takeLast(39) + page.getJSONArray("strokes")
                        redo = emptyList()
                        editPage {
                            it.put("strokes", next)
                            if (growTo != null) it.put("height", growTo)
                        }
                    },
                )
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
    mode: String,
    tool: String,
    color: String,
    width: Int,
    penOnly: Boolean,
    photoId: String?,
    onEditor: (EditText) -> Unit,
    onText: (String) -> Unit,
    onHeight: (Float) -> Unit,
    selectPhoto: (String) -> Unit,
    movePhoto: (String, Offset) -> Unit,
    onInk: (JSONArray, Int?) -> Unit,
) {
    val photos = page.getJSONArray("photos").objects()
    var textBottom by remember { mutableFloatStateOf(0f) }
    val pageHeight = maxOf(NotebookHeight, page.optDouble("height", 0.0).toFloat(), textBottom, photos.maxOfOrNull {
        val width = it.optDouble("width", 580.0)
        val height = width / it.optDouble("ratio", 1.0).coerceAtLeast(.1)
        val extent = if (it.optInt("rotation") % 180 != 0) (height + width) / 2 else height
        (it.optDouble("y", 0.0) + extent + 60).toFloat()
    } ?: 0f)
    LaunchedEffect(pageHeight) { onHeight(pageHeight) }
    BoxWithConstraints(Modifier.widthIn(max = 900.dp).fillMaxWidth()) {
        val ratio = maxWidth.value / NotebookWidth
        val spacing = paper.optInt("spacing", 28).coerceIn(12, 80)
        val pattern = paper.optString("kind")
        Box(
            Modifier.fillMaxWidth().height((pageHeight * ratio).dp).clipToBounds()
                .background(colorOf(paper.optString("color"), Color.White))
                .drawBehind {
                    val step = spacing * size.width / NotebookWidth
                    if (step <= 0f) return@drawBehind
                    val guide = Color(0x55818096)
                    var y = 0f
                    while (y < size.height) {
                        if (pattern == "lined" || pattern == "grid") drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f)
                        if (pattern == "dots") {
                            var x = 0f
                            while (x < size.width) { drawCircle(guide, 1.3f, Offset(x, y)); x += step }
                        }
                        y += step
                    }
                    if (pattern == "grid") {
                        var x = 0f
                        while (x < size.width) { drawLine(guide, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                    }
                },
        ) {
            // The editor fills the paper for text entry. The photo and ink
            // layers use the same origin and scale regardless of the active tool.
            NotebookTextView(page.optString("html"), mode == "text", ratio, onEditor, onText) { textBottom = it }
            photos.forEach { photo ->
                key(photo.optString("id")) {
                    NotebookPhoto(photo, ratio, mode == "photo", photoId, selectPhoto, movePhoto)
                }
            }
            NotebookInk(page.getJSONArray("strokes"), mode == "ink", tool, color, width, penOnly) { strokes ->
                val newest = strokes.optJSONObject(strokes.length() - 1)?.optJSONArray("points")
                val nearBottom = newest?.objects()?.any { it.optInt("y") > pageHeight - 100 } == true
                val grow = paper.optString("layout") == "continuous" && strokes.length() > page.getJSONArray("strokes").length() && nearBottom
                onInk(strokes, if (grow) pageHeight.roundToInt() + 650 else null)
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
    onTextBottom: (Float) -> Unit,
) {
    val change by rememberUpdatedState(onText)
    val measure by rememberUpdatedState(onTextBottom)
    val currentRatio by rememberUpdatedState(ratio)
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
                setOnFocusChangeListener { _, focused -> if (focused) onEditor(this) }
                fun reportHeight() {
                    val density = resources.displayMetrics.density
                    val unit = currentRatio * density
                    if (unit > 0) layout?.let { measure(it.height / unit + 155) }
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
            val px = editor.resources.displayMetrics.density * ratio
            editor.setPadding((65 * px).roundToInt(), (60 * px).roundToInt(), (65 * px).roundToInt(), 0)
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
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun NotebookPhoto(
    photo: JSONObject,
    ratio: Float,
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
                        preview = Offset(next.x.coerceIn(0f, (NotebookWidth - width).coerceAtLeast(0f)), next.y.coerceAtLeast(0f))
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
    enabled: Boolean,
    tool: String,
    color: String,
    width: Int,
    penOnly: Boolean,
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
            val points = stroke.getJSONArray("points").objects().map {
                InkPoint(Offset(it.optDouble("x").toFloat(), it.optDouble("y").toFloat()), it.optDouble("p", .5).toFloat())
            }
            Triple(stroke, points, stroke.optDouble("width", 4.0).toFloat())
        }
    }
    fun commit(stroke: NotebookPenStroke) {
        if (stroke.tool == "eraser") {
            val remaining = existing.filterNot { (_, targets, thickness) ->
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
        val points = JSONArray(stroke.points.map { point ->
            JSONObject().put("x", point.position.x.roundToInt()).put("y", point.position.y.roundToInt()).put("p", point.pressure)
        })
        val saved = JSONObject().put("id", UUID.randomUUID().toString()).put("tool", stroke.tool)
            .put("color", stroke.color).put("width", if (stroke.tool == "highlighter") stroke.width * 5 else stroke.width)
            .put("points", points)
        onChange(JSONArray(strokes.objects()).put(saved))
    }
    val inputModifier = if (enabled) {
        Modifier.pointerInteropFilter(requestDisallowInterceptTouchEvent = capture) { event ->
            input.onMotionEvent(event, inkSize.width, inkSize.height, tool, color, width, penOnly,
                capture = { capture(it) }, preview = { live = it }, commit = ::commit)
        }
    } else Modifier
    InkCanvas(Modifier.matchParentSize().onSizeChanged { inkSize = it }.then(inputModifier)) {
        val scale = size.width / NotebookWidth
        fun render(points: List<InkPoint>, style: String, ink: Color, strokeWidth: Float) {
            val opacity = when (style) { "highlighter" -> .33f; "pencil" -> .62f; "eraser" -> .24f; else -> 1f }
            if (points.isEmpty()) return
            val baseWidth = if (style == "eraser") 34f else strokeWidth
            if (style == "highlighter" || style == "eraser") {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(points.first().position.x * scale, points.first().position.y * scale)
                    points.drop(1).forEach { lineTo(it.position.x * scale, it.position.y * scale) }
                }
                if (points.size == 1) drawCircle(ink, baseWidth * scale / 2, points.first().position * scale, alpha = opacity)
                else drawPath(path, ink, alpha = opacity, style = androidx.compose.ui.graphics.drawscope.Stroke(baseWidth * scale, cap = StrokeCap.Round))
                return
            }
            if (points.size == 1) drawCircle(ink, baseWidth * scale / 2, points.first().position * scale, alpha = opacity)
            points.zipWithNext().forEach { (from, to) ->
                drawLine(ink, from.position * scale, to.position * scale, baseWidth * scale * (.45f + to.pressure * 1.1f), StrokeCap.Round, alpha = opacity)
            }
        }
        existing.forEach { (stroke, points, strokeWidth) -> render(points, stroke.optString("tool"), colorOf(stroke.optString("color")), strokeWidth) }
        live?.let { stroke ->
            val thickness = stroke.width.toFloat() * if (stroke.tool == "highlighter") 5f else 1f
            render(stroke.points, stroke.tool, colorOf(stroke.color), thickness)
        }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
private fun colorOf(value: String, fallback: Color = Color.Black): Color =
    runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(fallback)
