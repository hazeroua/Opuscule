package fr.opuscule.android.ui

import fr.opuscule.android.Feel
import fr.opuscule.android.Cue
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileCreationKind
import java.time.LocalTime

private enum class WorkspaceView(val title: String, val icon: ImageVector) {
    HOME("Accueil", Glyphs.Home), REVIEW("Réviser", Glyphs.Quiz), ORGANIZE("Organiser", Glyphs.CalendarMonth),
    ARTICLES("Articles", Glyphs.Newspaper), TIMELINE("Frise historique", Glyphs.HistoryEdu),
    FILE("Fichiers", Glyphs.FolderOpen), SETTINGS("Réglages", Glyphs.Tune);

    companion object { val places = entries.filter { it != FILE && it != SETTINGS } }
}

@Composable
internal fun TabletWorkspace(state: AppState) {
    var view by remember { mutableStateOf(WorkspaceView.HOME) }
    var selected by remember { mutableStateOf<String?>(null) }
    var tabs by remember { mutableStateOf(linkedMapOf<String, String>()) }
    var linkedTrail by remember { mutableStateOf<List<String>>(emptyList()) }
    var sidebar by rememberSaveable { mutableStateOf(true) }
    var fullScreen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf<FileCreationKind?>(null) }
    var capture by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf<OrganizationSection?>(null) }
    val navigation = remember { NotebookNavigation() }
    val snackbar = remember { SnackbarHostState() }
    val sidebarState = rememberSaveableStateHolder()
    val tabScroll = rememberScrollState()
    val immersive = fullScreen && view == WorkspaceView.FILE
    val window = LocalActivity.current?.window

    DisposableEffect(window, immersive) {
        if (window == null || !immersive) return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val behavior = controller.systemBarsBehavior
        val bars = WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(bars)
        onDispose {
            controller.show(bars)
            controller.systemBarsBehavior = behavior
        }
    }

    fun returnToFiles() {
        navigation.leave {
            val previous = linkedTrail.lastOrNull { it in tabs }
            if (previous != null) {
                selected = previous
                linkedTrail = linkedTrail.take(linkedTrail.lastIndexOf(previous))
            } else {
                linkedTrail = emptyList()
                fullScreen = false
                sidebar = true
                view = WorkspaceView.HOME
            }
        }
    }

    fun backFromDocument() {
        if (fullScreen) fullScreen = false else returnToFiles()
    }

    fun show(target: WorkspaceView) {
        if (target == view) return
        navigation.leave { fullScreen = false; view = target }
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
                if (selected == null) {
                    fullScreen = false
                    view = WorkspaceView.HOME
                }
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
    BackHandler(enabled = view != WorkspaceView.HOME) {
        if (view == WorkspaceView.FILE) backFromDocument()
        else show(WorkspaceView.HOME)
    }

    val accent = Opuscule
    val warm = Coral
    val cool = KnowledgeBlue
    Scaffold(
        modifier = Modifier.background(Backdrop).drawBehind {
            fun glow(color: Color, x: Float, y: Float, alpha: Float) = drawRect(Brush.radialGradient(
                listOf(color.copy(alpha = alpha), Color.Transparent), Offset(size.width * x, size.height * y), size.maxDimension * .5f))
            glow(accent, 0f, 0f, .2f)
            glow(warm, .04f, 1f, .14f)
            glow(cool, 1f, 1f, .1f)
        },
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = if (immersive) WindowInsets.displayCutout else WindowInsets.safeDrawing,
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            val sidebarWidth = if (maxWidth < 760.dp) 226.dp else 268.dp
            val sheet = RoundedCornerShape(24.dp)
            Row(Modifier.fillMaxSize().padding(if (immersive) 0.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!immersive) Column(Modifier.width(if (sidebar) sidebarWidth else 60.dp).fillMaxHeight().glass(sheet, 24.dp, elevation = 6.dp)) {
                    if (sidebar) {
                        Box(Modifier.weight(1f)) {
                            sidebarState.SaveableStateProvider("file-tree") {
                                FilesScreen(
                                    state, { open(it) }, workspace = true, selectedFile = selected.takeIf { view == WorkspaceView.FILE },
                                    top = {
                                        Row(Modifier.fillMaxWidth().height(58.dp).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OpusculeLogo(compact = true)
                                            Text("Opuscule", Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleLarge)
                                            IconButton(onClick = { sidebar = false }) {
                                                Icon(Glyphs.ViewSidebar, "Réduire la barre latérale", tint = Muted, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                    },
                                    places = {
                                        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
                                            WorkspaceView.places.forEach { item -> Place(item, view == item) { show(item) } }
                                        }
                                    },
                                    requested = creating,
                                    onRequestTaken = { creating = null },
                                )
                            }
                        }
                        HorizontalDivider(color = Ink.copy(alpha = .08f))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).clickable(role = Role.Button) { show(WorkspaceView.SETTINGS) }.padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(32.dp).clip(CircleShape).background(OpusculeSoft), contentAlignment = Alignment.Center) {
                                    Text(state.user?.username?.take(1)?.uppercase().orEmpty(), color = Opuscule, style = MaterialTheme.typography.labelLarge)
                                }
                                Text(state.user?.username.orEmpty(), Modifier.padding(start = 9.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            IconButton(onClick = { navigation.leave { capture = true } }) {
                                Icon(Glyphs.Lightbulb, "Capturer", tint = Muted, modifier = Modifier.size(21.dp))
                            }
                        }
                    } else Column(
                        Modifier.fillMaxSize().padding(vertical = 8.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(onClick = { sidebar = true }) { Icon(Glyphs.ViewSidebar, "Déployer la barre latérale", tint = Muted, modifier = Modifier.size(20.dp)) }
                        WorkspaceView.places.forEach { item -> RailButton(item.icon, item.title, view == item) { show(item) } }
                        RailButton(Glyphs.Lightbulb, "Capturer", false) { navigation.leave { capture = true } }
                        RailButton(WorkspaceView.SETTINGS.icon, WorkspaceView.SETTINGS.title, view == WorkspaceView.SETTINGS) { show(WorkspaceView.SETTINGS) }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().then(
                    if (immersive) Modifier else Modifier.shadow(6.dp, sheet, ambientColor = Color(0xFF231455), spotColor = Color(0xFF231455)).clip(sheet),
                ).background(Canvas)) {
                    if (tabs.isNotEmpty() && !immersive) {
                        Row(
                            Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(Modifier.weight(1f).horizontalScroll(tabScroll),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                tabs.forEach { (id, name) ->
                                    val active = view == WorkspaceView.FILE && selected == id
                                    Row(
                                        Modifier.height(36.dp).clip(RoundedCornerShape(12.dp)).background(if (active) OpusculeSoft else Color.Transparent)
                                            .clickable(role = Role.Tab) { Feel.play(Cue.TAP); open(id) }.padding(start = 13.dp, end = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(name, Modifier.widthIn(max = 170.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            color = if (active) Opuscule else Muted, style = MaterialTheme.typography.labelLarge)
                                        IconButton(onClick = { close(id) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Glyphs.Close, "Fermer $name", tint = Muted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                            if (view == WorkspaceView.FILE) IconButton(onClick = { Feel.play(Cue.TAP); fullScreen = true }) {
                                Icon(Glyphs.OpenInFull, "Plein écran", tint = Muted, modifier = Modifier.size(20.dp))
                            }
                        }
                        HorizontalDivider(color = Divider)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (view) {
                            WorkspaceView.HOME -> WorkspaceHome(
                                state.user?.username.orEmpty(),
                                create = { sidebar = true; creating = it },
                                capture = { capture = true },
                                review = { show(WorkspaceView.REVIEW) },
                            )
                            WorkspaceView.FILE -> selected?.let { id ->
                                key(id) {
                                    FileViewerScreen(state, id, ::backFromDocument, { open(it, fromLink = true) }, navigation, fullScreen = immersive) { file ->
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
            if (immersive) IconButton(
                onClick = { Feel.play(Cue.TAP); fullScreen = false },
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Surface),
            ) {
                Icon(Glyphs.CloseFullscreen, "Quitter le plein écran", tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
        if (capture) QuickCaptureSheet(state) { capture = false }
    }
}

@Composable
private fun Place(item: WorkspaceView, active: Boolean, open: () -> Unit) {
    val tint = if (active) Opuscule else Ink
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(if (active) Opuscule.copy(alpha = .13f) else Color.Transparent)
            .selectable(active, role = Role.Tab) { Feel.play(Cue.TAP); open() }.padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(item.icon, null, tint = if (active) Opuscule else Muted, modifier = Modifier.size(20.dp))
        Text(item.title, Modifier.padding(start = 11.dp), color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun RailButton(icon: ImageVector, label: String, active: Boolean, open: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (active) Opuscule.copy(alpha = .13f) else Color.Transparent)
            .selectable(active, role = Role.Tab) { Feel.play(Cue.TAP); open() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (active) Opuscule else Muted, modifier = Modifier.size(22.dp)) }
}

/** A quiet first page: who, and the four things one opens a tablet for. */
@Composable
private fun BoxScope.WorkspaceHome(name: String, create: (FileCreationKind) -> Unit, capture: () -> Unit, review: () -> Unit) {
    val greeting = if (LocalTime.now().hour in 5..17) "Bonjour" else "Bonsoir"
    Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(28.dp)) {
        OpusculeLogo()
        Text("$greeting $name", Modifier.padding(top = 22.dp), style = MaterialTheme.typography.displaySmall)
        Text("Qu’est-ce que tu veux garder aujourd’hui ?", Modifier.padding(top = 6.dp, bottom = 26.dp),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Literata), color = Muted)
        val actions = listOf<Triple<Pair<String, ImageVector>, Color, () -> Unit>>(
            Triple("Nouvelle note" to Glyphs.Description, Opuscule) { create(FileCreationKind.NOTE) },
            Triple("Nouveau carnet" to Glyphs.Notebook, Opuscule) { create(FileCreationKind.NOTEBOOK) },
            Triple("Capturer" to Glyphs.Lightbulb, Sage, capture),
            Triple("Réviser" to Glyphs.Quiz, Coral, review),
        )
        actions.chunked(2).forEach { pair ->
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (label, hue, act) ->
                    Row(
                        Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(18.dp)).background(Surface).clickable(role = Role.Button, onClick = act).padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(softOf(hue)), contentAlignment = Alignment.Center) {
                            Icon(label.second, null, tint = hue, modifier = Modifier.size(21.dp))
                        }
                        Text(label.first, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
