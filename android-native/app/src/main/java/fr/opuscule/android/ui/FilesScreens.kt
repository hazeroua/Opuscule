package fr.opuscule.android.ui

import fr.opuscule.android.Feel
import fr.opuscule.android.Cue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import fr.opuscule.android.data.FileCreationKind
import fr.opuscule.android.data.FileNode
import fr.opuscule.android.data.NotebookRevision
import fr.opuscule.android.data.decodeNotebookJson
import fr.opuscule.android.data.looksLikeNotebook
import fr.opuscule.android.data.parseNotebook
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun FilesScreen(
    state: AppState,
    openOverlay: (String) -> Unit,
    openArticles: (() -> Unit)? = null,
    workspace: Boolean = false,
    selectedFile: String? = null,
    top: @Composable () -> Unit = {},
    places: @Composable () -> Unit = {},
    requested: FileCreationKind? = null,
    onRequestTaken: () -> Unit = {},
) {
    val token = state.token ?: return
    var roots by remember { mutableStateOf<List<FileNode>>(emptyList()) }
    var expanded by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var creationMenu by remember { mutableStateOf(false) }
    var creation by remember { mutableStateOf<Pair<FileCreationKind, FileNode?>?>(null) }
    var unlock by remember { mutableStateOf<FileNode?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun load() = scope.launch {
        loading = true
        error = null
        runCatching { state.api.files(token) }
            .onSuccess {
                roots = it
            }
            .onFailure { error = it.message }
        loading = false
    }
    LaunchedEffect(state.filesRevision) { load() }
    LaunchedEffect(requested) {
        if (requested != null) {
            creation = requested to null
            onRequestTaken()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (workspace) {
                top()
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box {
                        Row(
                            Modifier.height(42.dp).clip(RoundedCornerShape(13.dp)).background(Opuscule).clickable(role = Role.Button) { creationMenu = true }
                                .padding(start = 10.dp, end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val on = MaterialTheme.colorScheme.onPrimary
                            Icon(Glyphs.Add, null, tint = on, modifier = Modifier.size(18.dp))
                            Text("Créer", color = on, style = MaterialTheme.typography.labelLarge)
                        }
                        FileCreationMenu(creationMenu, { creationMenu = false }) { creation = it to null }
                    }
                    BasicTextField(
                        query, { query = it },
                        Modifier.weight(1f),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink),
                        cursorBrush = SolidColor(Opuscule),
                        decorationBox = { field ->
                            Row(Modifier.fillMaxWidth().height(42.dp).background(Ink.copy(alpha = .07f), RoundedCornerShape(13.dp)).padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Glyphs.Search, null, tint = Muted, modifier = Modifier.size(17.dp))
                                Box(Modifier.weight(1f).padding(start = 7.dp)) {
                                    if (query.isEmpty()) Text("Rechercher", style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1)
                                    field()
                                }
                            }
                        },
                    )
                }
                places()
                Text("Mes fichiers", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 5.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
            } else ScreenHeader("Bibliothèque", subtitle = "Vos notes et vos lectures") {
                Box {
                    IconButton(onClick = { creationMenu = true }, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(OpusculeSoft)) {
                        Icon(Glyphs.Add, "Créer un fichier", tint = Opuscule)
                    }
                    FileCreationMenu(creationMenu, { creationMenu = false }) { creation = it to null }
                }
            }
            openArticles?.let {
                LibraryModeSwitch(false, selectFiles = {}, selectArticles = it)
            }
            if (!workspace) OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                placeholder = { Text("Rechercher un fichier") },
                leadingIcon = { Icon(Glyphs.Search, null, tint = Muted) },
                singleLine = true,
                shape = RoundedCornerShape(15.dp),
            )
            if (!workspace) Spacer(Modifier.height(10.dp))
            when {
                loading -> LoadingPane()
                error != null -> ErrorPane(error.orEmpty(), ::load)
                roots.isEmpty() -> EmptyPane("Aucun fichier", "Créez votre premier fichier.", Glyphs.Description, "Créer") { creationMenu = true }
                else -> {
                    val rows = visibleFiles(roots, expanded.toSet(), query)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = if (workspace) 8.dp else 16.dp, end = if (workspace) 8.dp else 16.dp,
                        top = if (workspace) 2.dp else 8.dp, bottom = 8.dp + LocalDockInset.current)) {
                        items(rows, key = { it.id }) { file ->
                            FileRow(
                                file,
                                expanded.contains(file.id),
                                workspace = workspace,
                                selected = selectedFile == file.id,
                                create = { creation = it to file },
                                onClick = {
                                    when {
                                        file.isFolder && file.locked -> unlock = file
                                        file.isFolder -> expanded = ArrayList(if (expanded.contains(file.id)) expanded - file.id else expanded + file.id)
                                        else -> {
                                            focusManager.clearFocus(force = true)
                                            keyboard?.hide()
                                            openOverlay(file.id)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    creation?.let { (kind, parent) ->
        FileNameDialog(kind, parent?.name, dismiss = { creation = null }) { title ->
            runCatching { state.api.createFile(token, title, kind, parent?.id) }
                .onSuccess { id ->
                    Feel.play(Cue.DROP)
                    creation = null
                    if (parent != null && parent.id !in expanded) expanded = ArrayList(expanded + parent.id)
                    load()
                    if (kind != FileCreationKind.FOLDER) openOverlay(id)
                }
                .onFailure(state::handle)
        }
    }
    unlock?.let { folder ->
        UnlockDialog(folder.name, { unlock = null }) { password ->
            scope.launch {
                runCatching { state.api.openEncryptedFolder(token, folder.id, password) }
                    .onSuccess { unlock = null; expanded = ArrayList(expanded + folder.id); load() }
                    .onFailure(state::handle)
            }
        }
    }
}

@Composable
private fun FileRow(file: FileNode, expanded: Boolean, workspace: Boolean, selected: Boolean, create: (FileCreationKind) -> Unit, onClick: () -> Unit) {
    val canCreate = file.isFolder && file.canEdit && !file.locked
    var createMenu by remember { mutableStateOf(false) }
    val accent = Opuscule
    val rowColor = if (workspace && selected) accent.copy(alpha = .13f) else if (selected) OpusculeSoft else Color.Transparent
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(if (workspace) 11.dp else 16.dp)).background(rowColor).combinedClickable(
                onClick = onClick,
                onLongClickLabel = if (canCreate) "Créer dans ce dossier" else null,
                onLongClick = if (canCreate) ({ createMenu = true }) else null,
            )
                .padding(start = if (workspace) (10 + file.depth * 14).dp else (6 + file.depth * 18).dp,
                    end = 8.dp, top = if (workspace) 9.dp else 10.dp, bottom = if (workspace) 9.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(if (workspace) 19.dp else 38.dp).clip(RoundedCornerShape(12.dp))
                .background(if (workspace) Color.Transparent else fileAccentSoft(file)), contentAlignment = Alignment.Center) {
                val icon = when {
                    file.isFolder && expanded && !file.locked -> Glyphs.FolderOpen
                    else -> fileIcon(file)
                }
                val tint = fileAccent(file)
                Icon(icon, null, tint = tint, modifier = Modifier.size(if (workspace) 17.dp else 20.dp))
            }
            Spacer(Modifier.width(if (workspace) 8.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name.replace(Regex("\\.(md|json|xlsx)$", RegexOption.IGNORE_CASE), ""),
                    style = if (workspace) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                    color = if (selected) accent else Ink, fontWeight = if (selected || file.isFolder) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!workspace && !file.isFolder) Text(fileKind(file), style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
            if (file.locked) Icon(Glyphs.Lock, "Verrouillé", tint = Muted, modifier = Modifier.size(19.dp))
            else if (file.isFolder) Icon(if (expanded) Glyphs.ExpandMore else Glyphs.ChevronRight, null,
                tint = Muted, modifier = Modifier.size(if (workspace) 16.dp else 24.dp))
        }
        FileCreationMenu(createMenu, { createMenu = false }, create)
    }
}

@Composable
internal fun FileViewerScreen(
    state: AppState,
    id: String,
    onBack: () -> Unit,
    openLinkedFile: (String) -> Unit = {},
    navigation: NotebookNavigation? = null,
    fullScreen: Boolean = false,
    onFileLoaded: (FileDetail) -> Unit = {},
) {
    val token = state.token ?: return
    var detail by remember(id) { mutableStateOf<FileDetail?>(null) }
    var loading by remember(id) { mutableStateOf(true) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    fun load() = scope.launch {
        loading = true
        error = null
        runCatching { state.api.file(token, id) }
            .onSuccess { detail = it; onFileLoaded(it) }
            .onFailure { error = it.message }
        loading = false
    }
    LaunchedEffect(id) { load() }
    BackHandler(onBack = onBack)
    fun openWikiLink(target: String) = scope.launch {
        runCatching { state.api.resolveWikiLink(token, target) }
            .onSuccess { linkedId ->
                if (linkedId == null) state.notify("Le fichier « $target » est introuvable.", "warning")
                else openLinkedFile(linkedId)
            }
            .onFailure(state::handle)
    }

    detail?.takeIf { !loading && error == null && it.name.endsWith(".json", true) }?.let { file ->
        val decoded = remember(file.content) { decodeNotebookJson(file.content) }
        val notebook = remember(file.content) { looksLikeNotebook(file.content, decoded) }
        if (notebook) {
            val parsed = remember(file.content) { parseNotebook(file.content) }
            if (parsed != null) NotebookScreen(state, file, parsed, onBack, navigation, fullScreen)
            else NotebookRecoveryScreen(state, file, true, onBack, navigation == null, fullScreen, ::load)
            return
        }
        if (decoded == null && file.content.trimStart().removePrefix("\uFEFF").trimStart().startsWith("{")) {
            NotebookRecoveryScreen(state, file, false, onBack, navigation == null, fullScreen, ::load)
            return
        }
    }
    val markdown = detail
    if (markdown != null && markdown.name.endsWith(".md", true) && !isGraph(markdown)) {
        MarkdownFileEditor(state, markdown, onBack, navigation, fullScreen, openLinkedFile, ::openWikiLink)
        return
    }

    DetailScaffold(
        detail?.name?.removeSuffix(".md")?.removeSuffix(".json") ?: "Fichier",
        onBack,
        action = {
            val current = detail
            if (current != null && usesStructuredReader(current)) {
                TextButton(onClick = {
                    runCatching { browser.openUri("${state.api.publicBaseUrl}/app/files/${android.net.Uri.encode(id)}") }
                        .onFailure { state.notify("Impossible d’ouvrir l’éditeur web.", "error") }
                }) { Text("Ouvrir sur le web") }
            }
        },
        applyStatusInset = navigation == null,
        showTopBar = !fullScreen,
    ) { padding ->
        when {
            loading -> Box(Modifier.fillMaxSize().padding(padding)) { LoadingPane() }
            error != null -> Box(Modifier.fillMaxSize().padding(padding)) { ErrorPane(error.orEmpty(), ::load) }
            detail != null -> Box(Modifier.fillMaxSize().padding(padding)) { FileReader(detail!!, ::openWikiLink) }
        }
    }
}

@Composable
private fun NotebookRecoveryScreen(
    state: AppState, file: FileDetail, notebook: Boolean, onBack: () -> Unit, statusInset: Boolean, fullScreen: Boolean, reload: () -> Unit,
) {
    val token = state.token ?: return
    val scope = rememberCoroutineScope()
    var revision by remember(file.contentVersion) { mutableStateOf<NotebookRevision?>(null) }
    var message by remember(file.contentVersion) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun recover(restore: NotebookRevision? = null) = scope.launch {
        saving = true
        message = null
        runCatching {
            if (restore == null) {
                revision = state.api.notebookRecovery(token, file.id)
                if (revision == null) message = "Aucune version de carnet lisible n’a été trouvée dans l’historique."
            } else {
                state.api.updateFile(token, file.copy(contentVersion = restore.baseVersion), restore.content)
                reload()
            }
        }.onFailure {
            message = it.message ?: "Impossible de consulter l’historique."
            revision = null
        }
        saving = false
    }
    DetailScaffold(file.name.removeSuffix(".json"), onBack, applyStatusInset = statusInset, showTopBar = !fullScreen) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (notebook) "Le contenu de ce carnet est illisible." else "Le contenu de ce fichier JSON est illisible.",
                style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = reload, enabled = !saving) { Text("Recharger") }
            if (file.canEdit) {
                val candidate = revision
                if (candidate == null) TextButton(onClick = { recover() }, enabled = !saving) { Text("Chercher une version précédente") }
                else {
                    Text("Version du ${candidate.createdAt.replace('T', ' ').take(16)}", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { recover(candidate) }, enabled = !saving) { Text("Restaurer cette version") }
                }
            }
            message?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun FileReader(file: FileDetail, onWikiLink: (String) -> Unit) {
    val json = remember(file.content) { runCatching { JSONObject(file.content) }.getOrNull() }
    val kind = json?.optString("philoweek_type")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        when {
            kind == "graph" || isGraph(file) -> GraphReader(file.content, json, onWikiLink)
            file.name.endsWith(".md", true) -> MarkdownView(stripFrontmatter(file.content), onWikiLink = onWikiLink)
            kind == "questionnaire" -> QuestionnaireReader(json, onWikiLink)
            kind == "definitions" -> DefinitionsReader(json, onWikiLink)
            kind == "actor_network" -> ActorNetworkReader(json, onWikiLink)
            kind == "spreadsheet" || file.name.endsWith(".xlsx", true) -> SpreadsheetReader(json)
            json != null -> GenericJsonReader(json)
            else -> MarkdownView(file.content, onWikiLink = onWikiLink)
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun isGraph(file: FileDetail): Boolean =
    file.content.contains("```philoweek-graph") || Regex("(?m)^philoweek_type:\\s*graph\\s*$").containsMatchIn(file.content)

private fun usesStructuredReader(file: FileDetail): Boolean =
    file.name.endsWith(".json", true) || file.name.endsWith(".xlsx", true) || isGraph(file)

@Composable
private fun QuestionnaireReader(json: JSONObject, onWikiLink: (String) -> Unit) {
    ReaderTitle(json.optString("title", "Questionnaire"), json.optString("description"), Glyphs.Quiz)
    val array = json.optJSONArray("questions") ?: JSONArray()
    val rows = array.jsonObjects()
    rows.forEachIndexed { index, row ->
        Column(Modifier.fillMaxWidth().animateContentSize().padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Question ${index + 1}", style = MaterialTheme.typography.labelMedium, color = Opuscule)
            MarkdownView(row.optString("prompt"), onWikiLink = onWikiLink)
            if (row.optString("answer").isNotBlank()) MarkdownView(row.optString("answer"), onWikiLink = onWikiLink)
        }
        if (index < rows.lastIndex) HorizontalDivider(color = Divider)
    }
}

@Composable
private fun DefinitionsReader(json: JSONObject, onWikiLink: (String) -> Unit) {
    ReaderTitle(json.optString("title", "Définitions"), json.optString("description"), Glyphs.MenuBook)
    val array = json.optJSONArray("definitions") ?: JSONArray()
    array.jsonObjects().forEachIndexed { index, row ->
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(row.optString("term", row.optString("word")), style = MaterialTheme.typography.titleLarge)
            MarkdownView(row.optString("definition"), onWikiLink = onWikiLink)
            row.optString("example").takeIf(String::isNotBlank)?.let { MarkdownView(it, onWikiLink = onWikiLink) }
        }
        if (index < array.length() - 1) HorizontalDivider(color = Divider)
    }
}

@Composable
private fun ActorNetworkReader(json: JSONObject, onWikiLink: (String) -> Unit) {
    ReaderTitle(json.optString("title", "Réseau d’acteurs"), json.optString("description"), Glyphs.Groups)
    val array = json.optJSONArray("nodes") ?: JSONArray()
    array.jsonObjects().forEachIndexed { index, row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.Top) {
            val image = row.optJSONArray("images")?.optJSONObject(0)?.optString("src").orEmpty()
            if (image.isNotBlank()) {
                AsyncImage(image, row.optString("name"), Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)))
                Spacer(Modifier.width(13.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.optString("name", row.optString("title")), style = MaterialTheme.typography.titleMedium)
                row.optString("subtitle").takeIf(String::isNotBlank)?.let { Text(it, color = Opuscule, style = MaterialTheme.typography.bodyMedium) }
                row.optString("summary", row.optString("details")).takeIf(String::isNotBlank)?.let { MarkdownView(it, onWikiLink = onWikiLink) }
            }
        }
        if (index < array.length() - 1) HorizontalDivider(color = Divider)
    }
}

@Composable
private fun SpreadsheetReader(json: JSONObject?) {
    if (json == null) {
        ReaderTitle("Tableur", "Aperçu indisponible", Glyphs.Calculate)
        return
    }
    val sheets = json.optJSONArray("sheets") ?: JSONArray()
    ReaderTitle(json.optString("title", "Tableur"), "${sheets.length()} feuille(s)", Glyphs.Calculate)
    sheets.jsonObjects().forEach { sheet ->
        SurfaceGroup {
            Text(sheet.optString("name", "Feuille"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 11.dp))
            val cells = sheet.optJSONObject("cells")
            if (cells == null || cells.length() == 0) Text("Feuille vide", color = Muted, modifier = Modifier.padding(bottom = 11.dp))
            else cells.keys().asSequence().take(8).forEach { key ->
                val cell = cells.optJSONObject(key)
                val value = cell?.opt("value") ?: cell?.opt("input") ?: cells.opt(key)
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(key, Modifier.width(60.dp), color = Muted, style = MaterialTheme.typography.labelMedium)
                    Text(value?.toString().orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun GraphReader(content: String, parsed: JSONObject?, onWikiLink: (String) -> Unit) {
    val block = Regex("```philoweek-graph\\s*([\\s\\S]*?)```").find(content)?.groupValues?.getOrNull(1)
    val json = parsed ?: block?.let { runCatching { JSONObject(it) }.getOrNull() }
    ReaderTitle(json?.optString("title", "Graphe d’idées") ?: "Graphe d’idées", "Vue mobile des cartes", Glyphs.AccountTree)
    val nodes = json?.optJSONArray("nodes").jsonObjects()
    nodes.forEachIndexed { index, row ->
        SurfaceGroup {
            Text(row.optString("type", "Idée"), style = MaterialTheme.typography.labelMedium, color = Opuscule, modifier = Modifier.padding(top = 10.dp))
            Text(row.optString("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 5.dp))
            row.optString("body").takeIf(String::isNotBlank)?.let { MarkdownView(it, Modifier.padding(bottom = 10.dp), onWikiLink) }
        }
        if (index < nodes.lastIndex) Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun GenericJsonReader(json: JSONObject) {
    ReaderTitle(json.optString("title", "Document Opuscule"), json.optString("description", "Fichier structuré"), Glyphs.Description)
    json.keys().asSequence().filterNot { it in setOf("title", "description", "content", "nodes", "questions", "definitions", "sheets") }.take(12).forEach { key ->
        val value = json.opt(key)
        if (value !is JSONObject && value !is JSONArray) {
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Text(key.replace('_', ' '), Modifier.weight(.42f), color = Muted, style = MaterialTheme.typography.bodyMedium)
                Text(value?.toString().orEmpty(), Modifier.weight(.58f), style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider(color = Divider)
        }
    }
}

@Composable
private fun ReaderTitle(title: String, description: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(OpusculeSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Opuscule)
        }
        Column(Modifier.padding(start = 13.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (description.isNotBlank()) Text(description, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun FileCreationMenu(expanded: Boolean, dismiss: () -> Unit, create: (FileCreationKind) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        FileCreationKind.entries.forEach { kind ->
            DropdownMenuItem(
                text = { Text(kind.label) },
                leadingIcon = { Icon(kind.icon, null, tint = kind.accent(), modifier = Modifier.size(20.dp)) },
                onClick = { dismiss(); create(kind) })
        }
    }
}

private val FileCreationKind.icon: ImageVector get() = when (this) {
    FileCreationKind.NOTE -> Glyphs.Description
    FileCreationKind.NOTEBOOK -> Glyphs.Notebook
    FileCreationKind.GRAPH -> Glyphs.AccountTree
    FileCreationKind.ACTORS -> Glyphs.Groups
    FileCreationKind.QUESTIONNAIRE -> Glyphs.Question
    FileCreationKind.DEFINITIONS -> Glyphs.MenuBook
    FileCreationKind.SPREADSHEET -> Glyphs.Calculate
    FileCreationKind.FOLDER -> Glyphs.Folder
}

@Composable
private fun FileCreationKind.accent(): Color = when (this) {
    FileCreationKind.NOTE, FileCreationKind.NOTEBOOK -> Opuscule
    FileCreationKind.GRAPH, FileCreationKind.ACTORS -> KnowledgeBlue
    FileCreationKind.QUESTIONNAIRE, FileCreationKind.DEFINITIONS -> Coral
    FileCreationKind.SPREADSHEET -> Sage
    FileCreationKind.FOLDER -> Muted
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileNameDialog(kind: FileCreationKind, parent: String?, dismiss: () -> Unit, create: suspend (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = { if (!creating) dismiss() }, containerColor = ReadingPaper) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(kind.label, style = MaterialTheme.typography.headlineMedium)
            if (parent != null) Text("Dans $parent", color = Muted)
            OpusculeField(name, { name = it }, "Nom")
            PrimaryButton(if (creating) "Création…" else "Créer", {
                if (creating) return@PrimaryButton
                creating = true
                scope.launch {
                    try { create(name.trim()) } finally { creating = false }
                }
            }, Modifier.fillMaxWidth(), name.isNotBlank() && !creating)
        }
    }
}

@Composable
private fun UnlockDialog(name: String, dismiss: () -> Unit, unlock: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss,
        icon = { Icon(Glyphs.Key, null, tint = Opuscule) },
        title = { Text("Ouvrir $name") },
        text = { OutlinedTextField(password, { password = it }, label = { Text("Mot de passe du coffre") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()) },
        confirmButton = { TextButton(onClick = { unlock(password) }, enabled = password.isNotBlank()) { Text("Ouvrir", color = Opuscule) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Annuler", color = Muted) } },
        shape = RoundedCornerShape(22.dp),
        containerColor = Canvas,
    )
}

private fun visibleFiles(roots: List<FileNode>, expanded: Set<String>, query: String): List<FileNode> {
    if (query.isNotBlank()) return flattenFiles(roots).filter { it.name.contains(query.trim(), ignoreCase = true) }
    val result = mutableListOf<FileNode>()
    fun walk(nodes: List<FileNode>) {
        nodes.forEach {
            result += it
            if (it.isFolder && expanded.contains(it.id)) walk(it.children)
        }
    }
    walk(roots)
    return result
}

fun flattenFiles(roots: List<FileNode>): List<FileNode> = buildList {
    fun walk(nodes: List<FileNode>) {
        nodes.forEach { add(it); walk(it.children) }
    }
    walk(roots)
}

/** What a file holds. The server says so; an older server leaves only the name to go by. */
private fun FileNode.contentKind(): String = when {
    name.endsWith(".xlsx", true) -> "spreadsheet"
    kind != null -> kind
    name.endsWith(".md", true) -> "note"
    name.contains("definition", true) -> "definitions"
    name.contains("réseau", true) || name.contains("network", true) -> "actor-network"
    else -> "data"
}

private fun fileIcon(file: FileNode): ImageVector = when {
    file.isFolder && file.locked -> Glyphs.Lock
    file.isFolder -> Glyphs.Folder
    else -> when (file.contentKind()) {
        "note" -> Glyphs.Description
        "notebook" -> Glyphs.Notebook
        "graph" -> Glyphs.AccountTree
        "spreadsheet" -> Glyphs.Calculate
        "definitions" -> Glyphs.MenuBook
        "actor-network" -> Glyphs.Groups
        "questionnaire" -> Glyphs.Question
        else -> Glyphs.DataObject
    }
}

private fun fileKind(file: FileNode): String = when (file.contentKind()) {
    "note" -> "Note"
    "notebook" -> "Carnet"
    "graph" -> "Graphe d’idées"
    "spreadsheet" -> "Tableur"
    "definitions" -> "Définitions"
    "actor-network" -> "Réseau d’acteurs"
    "questionnaire" -> "Questionnaire"
    else -> "Données"
}

@Composable
private fun fileAccent(file: FileNode): Color = if (file.isFolder) Muted else when (file.contentKind()) {
    "note", "notebook" -> Opuscule
    "graph", "actor-network" -> KnowledgeBlue
    "spreadsheet" -> Sage
    "definitions", "questionnaire" -> Coral
    else -> Muted
}

@Composable
private fun fileAccentSoft(file: FileNode): Color = softOf(fileAccent(file))

internal fun stripFrontmatter(value: String): String =
    value.replace(Regex("^---\\s*[\\s\\S]*?\\s*---\\s*"), "")

private fun JSONArray?.jsonObjects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
