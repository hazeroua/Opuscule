package fr.opuscule.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MarkdownMode(val label: String) {
    EDIT("Éditer"), SPLIT("Split"), PREVIEW("Aperçu"),
}

@Composable
internal fun MarkdownFileEditor(
    state: AppState,
    file: FileDetail,
    onBack: () -> Unit,
    navigation: NotebookNavigation?,
    openFile: (String) -> Unit,
    onWikiLink: (String) -> Unit,
) {
    var draft by rememberSaveable(file.id) { mutableStateOf(file.content) }
    var mode by rememberSaveable(file.id) {
        mutableStateOf(if (file.canEdit && stripFrontmatter(file.content).isBlank()) MarkdownMode.SPLIT else MarkdownMode.PREVIEW)
    }
    var preview by remember(file.id) { mutableStateOf(draft) }
    var zoom by rememberSaveable(file.id) { mutableFloatStateOf(1f) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val writing = rememberScrollState()
    val reading = rememberScrollState()
    val readingSize = LocalReadingFontSize.current
    val body = MaterialTheme.typography.bodyLarge
    val zoomBy: (Float) -> Unit = { zoom = (zoom * it).coerceIn(.65f, 2.1f) }
    val currentZoomBy by rememberUpdatedState(zoomBy)
    val autosave = rememberFileAutosave(state, file, draft)
    RegisterFileNavigation(navigation, file.id, autosave)
    val close = { autosave.save(onBack) }
    BackHandler { close() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var converting by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    fun toNotebook(continuous: Boolean) = autosave.save {
        converting = true
        scope.launch {
            runCatching { createNotebookFromNote(context, state, file, draft, continuous) }
                .onSuccess { state.filesRevision++; state.notify("Carnet créé. La note est conservée."); openFile(it) }
                .onFailure(state::handle)
            converting = false
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Transformer en carnet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Les titres, le code et les citations gardent les couleurs de l’aperçu. La note ne change pas.", style = MaterialTheme.typography.bodySmall, color = Muted)
                listOf(
                    Triple("Feuille continue", "Tout sur une seule longue feuille, sans coupure", true),
                    Triple("Plusieurs pages", "Des feuilles à tourner, comme un cahier", false),
                ).forEach { (label, detail, continuous) ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SurfacePressed)
                            .clickable(role = Role.Button) { choosing = false; toNotebook(continuous) }.padding(12.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, color = Ink)
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Annuler") } },
    )
    LaunchedEffect(draft, mode) {
        if (mode == MarkdownMode.SPLIT) delay(200)
        preview = draft
    }

    DetailScaffold(
        title = file.name.substringBeforeLast('.'),
        onBack = close,
        applyStatusInset = navigation == null,
        action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { choosing = true }, enabled = !converting, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, "Transformer en carnet", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { zoomBy(1f / 1.15f) }, enabled = zoom > .65f, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.ZoomOut, "Dézoomer le Markdown", modifier = Modifier.size(20.dp))
                }
                TextButton(onClick = { zoom = 1f }, contentPadding = PaddingValues(horizontal = 3.dp),
                    modifier = Modifier.widthIn(min = 45.dp)) {
                    Text("${(zoom * 100).roundToInt()} %", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = { zoomBy(1.15f) }, enabled = zoom < 2.1f, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.ZoomIn, "Zoomer le Markdown", modifier = Modifier.size(20.dp))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (file.canEdit) {
                Row(
                    Modifier.fillMaxWidth().background(Surface).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkdownMode.entries.forEach { option ->
                        TextButton(
                            onClick = {
                                if (option == MarkdownMode.PREVIEW) {
                                    focus.clearFocus()
                                    keyboard?.hide()
                                }
                                mode = option
                            },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = if (option == mode) OpusculeSoft else androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = if (option == mode) Opuscule else Ink,
                            ),
                        ) { Text(option.label, maxLines = 1) }
                    }
                    if (autosave.failed) TextButton(onClick = { autosave.save() }) { Text("Réessayer") }
                    Text(autosave.label, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                HorizontalDivider(color = Divider)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val editPane: @Composable (Modifier) -> Unit = { pane ->
                    Column(pane.background(Surface).notebookPinch(true) {
                        if (abs(it.zoom - 1f) > .001f) currentZoomBy(it.zoom)
                    }.verticalScroll(writing).padding(18.dp)) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp),
                            textStyle = body.copy(color = Ink, fontSize = body.fontSize * zoom, lineHeight = body.lineHeight * zoom),
                            cursorBrush = SolidColor(Opuscule),
                            decorationBox = { field ->
                                Box {
                                    if (draft.isEmpty()) Text("Écrire en Markdown", color = Muted)
                                    field()
                                }
                            }
                        )
                    }
                }
                val previewPane: @Composable (Modifier) -> Unit = { pane ->
                    Column(pane.background(ReadingPaper).notebookPinch(true) {
                        if (abs(it.zoom - 1f) > .001f) currentZoomBy(it.zoom)
                    }.verticalScroll(reading).padding(horizontal = 20.dp, vertical = 18.dp)) {
                        CompositionLocalProvider(LocalReadingFontSize provides (readingSize * zoom)) {
                            MarkdownView(stripFrontmatter(preview), onWikiLink = { target -> autosave.save { onWikiLink(target) } })
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
                when (if (file.canEdit) mode else MarkdownMode.PREVIEW) {
                    MarkdownMode.EDIT -> editPane(Modifier.fillMaxSize())
                    MarkdownMode.PREVIEW -> previewPane(Modifier.fillMaxSize())
                    MarkdownMode.SPLIT -> if (maxWidth >= 520.dp) {
                        Row(Modifier.fillMaxSize()) {
                            editPane(Modifier.weight(1f).fillMaxHeight())
                            VerticalDivider(color = Divider)
                            previewPane(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            editPane(Modifier.weight(1f).fillMaxWidth())
                            HorizontalDivider(color = Divider)
                            previewPane(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
