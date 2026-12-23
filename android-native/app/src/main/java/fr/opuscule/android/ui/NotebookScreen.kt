package fr.opuscule.android.ui

import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.Base64
import android.widget.EditText
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas as DrawingCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.key
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun NotebookScreen(state: AppState, file: FileDetail, onBack: () -> Unit, onSaved: (FileDetail) -> Unit) {
    val token = state.token ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var book by remember(file.id) { mutableStateOf(JSONObject(file.content)) }
    var dirty by remember(file.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf("pen") }
    var inkColor by remember { mutableStateOf("#222222") }
    var inkWidth by remember { mutableStateOf(3) }
    var activeEditor by remember { mutableStateOf<EditText?>(null) }
    var activeEditorIndex by remember { mutableStateOf(-1) }
    val canEdit = file.canEdit

    fun change(action: (JSONObject) -> Unit) {
        val next = JSONObject(book.toString())
        action(next)
        book = next
        dirty = true
    }
    fun addBlock(type: String, extra: (JSONObject) -> Unit = {}) {
        change { data ->
            val block = JSONObject().put("id", UUID.randomUUID().toString()).put("type", type)
            extra(block)
            data.getJSONArray("blocks").put(block)
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                var sample = 1
                while (max(options.outWidth, options.outHeight) / sample > 1600) sample *= 2
                options.inJustDecodeBounds = false
                options.inSampleSize = sample
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: error("Photo illisible")
                val output = ByteArrayOutputStream()
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, output)
                bitmap.recycle()
                val src = "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                if (src.length > 3_000_000) error("Photo trop volumineuse")
                addBlock("image") { it.put("src", src).put("caption", "") }
            }.onFailure { state.notify(it.message ?: "Photo impossible à importer", "error") }
        }
    }
    fun format(style: String) {
        val editor = activeEditor ?: return
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(start)
        if (start == end) return
        val span: Any = when (style) {
            "bold" -> StyleSpan(Typeface.BOLD)
            "italic" -> StyleSpan(Typeface.ITALIC)
            "underline" -> UnderlineSpan()
            "large" -> AbsoluteSizeSpan(28, true)
            "small" -> AbsoluteSizeSpan(14, true)
            "serif" -> TypefaceSpan("serif")
            "mono" -> TypefaceSpan("monospace")
            "purple" -> ForegroundColorSpan(android.graphics.Color.parseColor("#6b3ab4"))
            "blue" -> ForegroundColorSpan(android.graphics.Color.parseColor("#2563a6"))
            else -> ForegroundColorSpan(android.graphics.Color.parseColor("#bb3854"))
        }
        editor.text.setSpan(span, start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (activeEditorIndex >= 0) change { data ->
            data.getJSONArray("blocks").getJSONObject(activeEditorIndex)
                .put("html", Html.toHtml(editor.text, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE))
        }
    }
    fun close() {
        if (!dirty) { onBack(); return }
        scope.launch {
            saving = true
            runCatching { state.api.updateFile(token, file, book.toString(2)) }
                .onSuccess { onSaved(it); dirty = false; onBack() }
                .onFailure(state::handle)
            saving = false
        }
    }
    BackHandler(enabled = dirty) { close() }
    DetailScaffold(
        book.optString("title", file.name.removeSuffix(".json")),
        ::close,
        action = {
            if (canEdit) IconButton(onClick = {
                scope.launch {
                    saving = true
                    runCatching { state.api.updateFile(token, file, book.toString(2)) }
                        .onSuccess { onSaved(it); dirty = false; state.notify("Carnet enregistré") }
                        .onFailure(state::handle)
                    saving = false
                }
            }, enabled = dirty && !saving) { Icon(Icons.Rounded.Save, "Enregistrer") }
        },
        applyStatusInset = true,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            if (canEdit) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { addBlock("text") { it.put("html", "<p></p>") } }) { Text("+ Texte") }
                    TextButton(onClick = { photoPicker.launch("image/*") }) { Text("+ Photo") }
                    TextButton(onClick = { addBlock("drawing") { it.put("strokes", JSONArray()) } }) { Text("+ Dessin") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("plain" to "Blanc", "lined" to "Lignes", "dots" to "Points", "grid" to "Grille").forEach { (kind, label) ->
                        TextButton(onClick = { change { it.getJSONObject("paper").put("kind", kind) } }) { Text(label, color = if (book.optJSONObject("paper")?.optString("kind") == kind) Opuscule else Muted) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Fond", Modifier.padding(top = 12.dp), color = Muted)
                    listOf("#ffffff", "#fff8df", "#edf6ff", "#f2edfa", "#eef8ed").forEach { value ->
                        TextButton(onClick = { change { it.getJSONObject("paper").put("color", value) } }) { Text("●", color = parseColor(value)) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("bold" to "G", "italic" to "I", "underline" to "S", "large" to "A+", "small" to "A−", "serif" to "Serif", "mono" to "Mono", "purple" to "●", "blue" to "●", "red" to "●").forEach { (style, label) ->
                        TextButton(onClick = { format(style) }, modifier = Modifier.weight(1f)) { Text(label, color = when (style) { "purple" -> Color(0xFF6B3AB4); "blue" -> Color(0xFF2563A6); "red" -> Color(0xFFBB3854); else -> Ink }) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("pen" to "Stylo", "highlighter" to "Fluo", "pencil" to "Crayon", "eraser" to "Gomme").forEach { (value, label) ->
                        TextButton(onClick = { tool = value }, modifier = Modifier.weight(1f)) { Text(label, color = if (tool == value) Opuscule else Muted) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    listOf("#222222", "#6b3ab4", "#2563a6", "#bb3854", "#248057", "#e7b629").forEach { value ->
                        TextButton(onClick = { inkColor = value }) { Text("●", color = parseColor(value)) }
                    }
                    TextButton(onClick = { inkWidth = (inkWidth + 2).coerceAtMost(21) }) { Text("Trait $inkWidth") }
                }
            }
            val paper = book.optJSONObject("paper") ?: JSONObject()
            val paperColor = parseColor(paper.optString("color", "#ffffff"))
            Column(
                Modifier.fillMaxWidth().padding(8.dp).background(paperColor).drawBehind {
                    val kind = paper.optString("kind", "plain")
                    val step = paper.optInt("spacing", 28).coerceIn(16, 48).dp.toPx()
                    val guide = Color(0x668D8BA6)
                    if (kind == "lined" || kind == "grid") {
                        var y = step
                        while (y < size.height) { drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                    }
                    if (kind == "grid") {
                        var x = step
                        while (x < size.width) { drawLine(guide, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                    }
                    if (kind == "dots") {
                        var x = step
                        while (x < size.width) { var y = step; while (y < size.height) { drawCircle(guide, 1.5f, Offset(x, y)); y += step }; x += step }
                    }
                }.border(1.dp, Color.LightGray)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val blocks = book.optJSONArray("blocks") ?: JSONArray()
                for (index in 0 until blocks.length()) {
                    val block = blocks.optJSONObject(index) ?: continue
                    key(block.optString("id")) { Column {
                        if (canEdit) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { if (index > 0) change { data -> val arr = data.getJSONArray("blocks"); val a = arr.get(index - 1); arr.put(index - 1, arr.get(index)); arr.put(index, a) } }, enabled = index > 0) { Text("↑") }
                            TextButton(onClick = { if (index < blocks.length() - 1) change { data -> val arr = data.getJSONArray("blocks"); val a = arr.get(index + 1); arr.put(index + 1, arr.get(index)); arr.put(index, a) } }, enabled = index < blocks.length() - 1) { Text("↓") }
                            TextButton(onClick = { change { data -> val arr = data.getJSONArray("blocks"); val next = JSONArray(); for (i in 0 until arr.length()) if (i != index) next.put(arr.get(i)); data.put("blocks", next) } }) { Text("×") }
                        }
                        when (block.optString("type")) {
                            "text" -> NotebookText(block.optString("html"), canEdit, { activeEditor = it; activeEditorIndex = index }) { html -> change { it.getJSONArray("blocks").getJSONObject(index).put("html", html) } }
                            "image" -> {
                                val bytes = remember(block.optString("src")) { runCatching { Base64.decode(block.optString("src").substringAfter(','), Base64.DEFAULT) }.getOrNull() }
                                val bitmap = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                                if (bitmap != null) androidx.compose.foundation.Image(bitmap.asImageBitmap(), "Photo du carnet", Modifier.fillMaxWidth())
                                if (canEdit) OutlinedTextField(block.optString("caption"), { value -> change { it.getJSONArray("blocks").getJSONObject(index).put("caption", value) } }, Modifier.fillMaxWidth(), label = { Text("Légende") })
                                else if (block.optString("caption").isNotBlank()) Text(block.optString("caption"))
                            }
                            "drawing" -> NotebookDrawing(block, tool, inkColor, inkWidth, canEdit) { strokes -> change { it.getJSONArray("blocks").getJSONObject(index).put("strokes", strokes) } }
                        }
                    } }
                }
                Spacer(Modifier.height(100.dp))
            }
        }
    }
}

@Composable
private fun NotebookText(html: String, canEdit: Boolean, onFocus: (EditText) -> Unit, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val currentChange = remember { mutableStateOf(onChange) }
    currentChange.value = onChange
    AndroidView(factory = {
        EditText(context).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setTextColor(android.graphics.Color.BLACK)
            textSize = 17f
            minHeight = (80 * resources.displayMetrics.density).roundToInt()
            setText(Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT))
            isEnabled = canEdit
            setOnFocusChangeListener { _, focused -> if (focused) onFocus(this) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { if (s != null) currentChange.value(Html.toHtml(s, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)) }
            })
        }
    }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun NotebookDrawing(block: JSONObject, tool: String, inkColor: String, inkWidth: Int, canEdit: Boolean, onChange: (JSONArray) -> Unit) {
    val strokes = block.optJSONArray("strokes") ?: JSONArray()
    var live by remember(block.optString("id")) { mutableStateOf<List<Offset>>(emptyList()) }
    DrawingCanvas(Modifier.fillMaxWidth().height(300.dp).border(1.dp, Color.LightGray)
        .pointerInput(canEdit, tool, inkColor, inkWidth, block.toString()) {
            if (!canEdit) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = Offset(down.position.x * 1000 / size.width, down.position.y * 450 / size.height)
                if (tool == "eraser") {
                    val next = JSONArray()
                    for (i in 0 until strokes.length()) {
                        val stroke = strokes.getJSONObject(i)
                        val points = stroke.optJSONArray("points") ?: JSONArray()
                        val near = (0 until points.length()).any { p -> val q = points.getJSONObject(p); kotlin.math.hypot(q.optDouble("x") - start.x, q.optDouble("y") - start.y) < 30 }
                        if (!near) next.put(stroke)
                    }
                    onChange(next)
                } else {
                    live = listOf(start)
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        live = live + Offset(change.position.x * 1000 / size.width, change.position.y * 450 / size.height)
                        pressed = change.pressed
                        change.consume()
                    }
                    val points = JSONArray()
                    live.forEach { points.put(JSONObject().put("x", it.x.roundToInt()).put("y", it.y.roundToInt()).put("p", 0.5)) }
                    val stroke = JSONObject().put("id", UUID.randomUUID().toString()).put("tool", tool).put("color", inkColor).put("width", if (tool == "highlighter") inkWidth * 5 else inkWidth).put("points", points)
                    val next = JSONArray(strokes.toString()).put(stroke)
                    live = emptyList()
                    onChange(next)
                }
            }
        }) {
        fun render(points: List<Offset>, color: Color, width: Float, alpha: Float) {
            if (points.isEmpty()) return
            val path = Path().apply { moveTo(points[0].x * size.width / 1000, points[0].y * size.height / 450); points.drop(1).forEach { lineTo(it.x * size.width / 1000, it.y * size.height / 450) } }
            drawPath(path, color, alpha = alpha, style = Stroke(width = width * size.width / 1000, cap = StrokeCap.Round))
            if (points.size == 1) drawCircle(color, width * size.width / 2000, Offset(points[0].x * size.width / 1000, points[0].y * size.height / 450), alpha = alpha)
        }
        for (i in 0 until strokes.length()) {
            val stroke = strokes.optJSONObject(i) ?: continue
            val points = stroke.optJSONArray("points") ?: continue
            render((0 until points.length()).mapNotNull { p -> points.optJSONObject(p)?.let { Offset(it.optDouble("x").toFloat(), it.optDouble("y").toFloat()) } }, parseColor(stroke.optString("color", "#222222")), stroke.optDouble("width", 3.0).toFloat(), when (stroke.optString("tool")) { "highlighter" -> .35f; "pencil" -> .65f; else -> 1f })
        }
        render(live, parseColor(inkColor), (if (tool == "highlighter") inkWidth * 5 else inkWidth).toFloat(), if (tool == "highlighter") .35f else 1f)
    }
    if (canEdit) TextButton(onClick = { val next = JSONArray(); for (i in 0 until strokes.length() - 1) next.put(strokes.get(i)); onChange(next) }, enabled = strokes.length() > 0) { Text("Annuler le dernier trait") }
}

private fun parseColor(value: String): Color = runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(Color.White)
