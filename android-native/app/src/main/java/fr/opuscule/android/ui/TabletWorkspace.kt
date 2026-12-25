package fr.opuscule.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.opuscule.android.AppState

private enum class WorkspaceView(val title: String) {
    HOME("Accueil"), FILE("Fichiers"), REVIEW("Réviser"), ORGANIZE("Organiser"),
    ARTICLES("Articles"), TIMELINE("Frise historique"), SETTINGS("Réglages"),
}

@Composable
internal fun TabletWorkspace(state: AppState) {
    var view by remember { mutableStateOf(WorkspaceView.HOME) }
    var selected by remember { mutableStateOf<String?>(null) }
    var tabs by remember { mutableStateOf(linkedMapOf<String, String>()) }
    var linkedTrail by remember { mutableStateOf<List<String>>(emptyList()) }
    var sidebar by rememberSaveable { mutableStateOf(true) }
    var functions by remember { mutableStateOf(false) }
    var capture by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf<OrganizationSection?>(null) }
    val navigation = remember { NotebookNavigation() }
    val snackbar = remember { SnackbarHostState() }
    val sidebarState = rememberSaveableStateHolder()

    fun returnToFiles() {
        navigation.leave {
            val previous = linkedTrail.lastOrNull { it in tabs }
            if (previous != null) {
                selected = previous
                linkedTrail = linkedTrail.take(linkedTrail.lastIndexOf(previous))
            } else {
                linkedTrail = emptyList()
                sidebar = true
                view = WorkspaceView.HOME
            }
        }
    }

    fun show(target: WorkspaceView) {
        if (target == view) return
        navigation.leave { view = target }
    }

    fun open(id: String, fromLink: Boolean = false) {
        if (view == WorkspaceView.FILE && selected == id) return
        navigation.leave {
            linkedTrail = if (fromLink) linkedTrail + listOfNotNull(selected) else emptyList()
            if (id !in tabs) tabs = LinkedHashMap(tabs).apply { put(id, "Fichier") }
            selected = id
            view = WorkspaceView.FILE
        }
    }

    fun close(id: String) {
        val remove = {
            val remaining = LinkedHashMap(tabs).apply { remove(id) }
            tabs = remaining
            linkedTrail = linkedTrail.filterNot { it == id }
            if (selected == id) {
                selected = remaining.keys.lastOrNull()
                if (selected == null) view = WorkspaceView.HOME
            }
        }
        if (id == selected && view == WorkspaceView.FILE) navigation.leave(remove) else remove()
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        state.notify(null)
    }
    UsageTracker(state)
    BackHandler(enabled = view != WorkspaceView.HOME || functions) {
        if (functions) functions = false
        else if (view == WorkspaceView.FILE) returnToFiles()
        else show(WorkspaceView.HOME)
    }

    Scaffold(
        containerColor = Canvas,
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
        val sidebarWidth = if (maxWidth < 760.dp) 205.dp else 254.dp
            Row(Modifier.fillMaxSize()) {
                if (sidebar) {
                    Column(Modifier.width(sidebarWidth).fillMaxHeight().background(Surface)) {
                        sidebarState.SaveableStateProvider("file-tree") {
                            FilesScreen(
                                state, { open(it) }, workspace = true, selectedFile = selected.takeIf { view == WorkspaceView.FILE },
                                openFunctions = { functions = !functions },
                                functionsContent = if (functions) ({
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                                        WorkspaceView.entries.filter { it != WorkspaceView.FILE }.chunked(2).forEach { group ->
                                            Row {
                                                group.forEach { item ->
                                                    TextButton(onClick = { show(item) }, modifier = Modifier.weight(1f)) {
                                                        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                        TextButton(onClick = { navigation.leave { capture = true } }) { Text("Capturer") }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }) else null,
                            )
                        }
                    }
                }
                Column(Modifier.width(35.dp).fillMaxHeight().background(Surface), horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = { sidebar = !sidebar }, modifier = Modifier.height(43.dp).fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Rounded.ViewSidebar, if (sidebar) "Fermer la barre latérale" else "Ouvrir la barre latérale",
                            tint = Muted, modifier = Modifier.size(18.dp))
                    }
                }
                VerticalDivider(color = Divider)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(
                        Modifier.fillMaxWidth().height(43.dp).background(Surface).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { show(WorkspaceView.HOME) }) { Text("Accueil") }
                            tabs.forEach { (id, name) ->
                                val active = view == WorkspaceView.FILE && selected == id
                                Row(
                                    Modifier.height(36.dp).background(if (active) OpusculeSoft else Surface),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        name, Modifier.widthIn(max = 170.dp).clickable { open(id) }.padding(horizontal = 11.dp, vertical = 7.dp),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                                    )
                                    IconButton(onClick = { close(id) }, modifier = Modifier.size(32.dp)) { Text("×") }
                                }
                            }
                            if (view !in listOf(WorkspaceView.HOME, WorkspaceView.FILE)) Text(view.title, Modifier.padding(horizontal = 12.dp))
                        }
                    }
                    HorizontalDivider(color = Divider)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (view) {
                            WorkspaceView.HOME -> Column(
                                Modifier.align(Alignment.Center).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("Opuscule", style = MaterialTheme.typography.headlineLarge)
                                Spacer(Modifier.height(8.dp))
                                Text("Choisis un fichier ou crée un carnet dans la barre latérale.", color = Muted)
                            }
                            WorkspaceView.FILE -> selected?.let { id ->
                                key(id) {
                                    FileViewerScreen(state, id, ::returnToFiles, { open(it, fromLink = true) }, navigation) { file ->
                                        tabs = LinkedHashMap(tabs).apply { put(id, file.name.substringBeforeLast('.')) }
                                    }
                                }
                            }
                            WorkspaceView.REVIEW -> ReviewScreen(state, openSource = { open(it) }, onImmersiveChange = {})
                            WorkspaceView.ORGANIZE -> OrganizationScreen(state, section, { section = null }, onDetailChange = {}, openSettings = { show(WorkspaceView.SETTINGS) })
                            WorkspaceView.ARTICLES -> ArticlesScreen(state, onDetailChange = {}, openFiles = { selected?.let { open(it) } ?: show(WorkspaceView.HOME) })
                            WorkspaceView.TIMELINE -> HistoricalTimelineScreen(state) { show(WorkspaceView.HOME) }
                            WorkspaceView.SETTINGS -> SettingsScreen(state) { show(WorkspaceView.HOME) }
                        }
                    }
                }
            }
        }
        if (capture) QuickCaptureSheet(state) { capture = false }
    }
}
