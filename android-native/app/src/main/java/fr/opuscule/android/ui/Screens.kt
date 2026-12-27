package fr.opuscule.android.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import fr.opuscule.android.Feel
import fr.opuscule.android.Cue
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.opuscule.android.AppState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime

private enum class RootTab(val label: String, val icon: ImageVector) {
    TODAY("Aujourd’hui", Glyphs.Home),
    LIBRARY("Lire", Glyphs.FolderOpen),
    CAPTURE("Capturer", Glyphs.Add),
    REVIEW("Réviser", Glyphs.Quiz),
    YOU("Plus", Glyphs.Apps),
}

@Composable
fun AuthScreen(state: AppState) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var register by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(Canvas).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 38.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        OpusculeLogo()
        Spacer(Modifier.height(34.dp))
        Text("Opuscule", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(4.dp))
        Text("Écrire, relier, retenir.", style = MaterialTheme.typography.titleLarge, color = Opuscule)
        Spacer(Modifier.height(8.dp))
        Text(
            if (register) "Un lieu pour lire, organiser et retenir ce qui compte."
            else "Retrouvez vos notes, vos révisions et vos lectures.",
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
        )
        Spacer(Modifier.height(30.dp))
        OutlinedTextField(
            username,
            { username = it },
            Modifier.fillMaxWidth(),
            label = { Text("Identifiant") },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            password,
            { password = it },
            Modifier.fillMaxWidth(),
            label = { Text("Mot de passe") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        state.message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton(
            if (state.authBusy) "Connexion…" else if (register) "Créer mon compte" else "Continuer",
            { state.authenticate(username, password, register) },
            Modifier.fillMaxWidth(),
            !state.authBusy && username.isNotBlank() && password.length >= 10,
        )
        TextButton(onClick = { register = !register }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (register) "J’ai déjà un compte" else "Créer un compte", color = Ink)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyphs.Lock, null, tint = Muted, modifier = Modifier.size(15.dp))
            Text(" Session protégée par Android Keystore", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun OpusculeApp(state: AppState) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth.value * LocalInterfaceZoom.current >= 600f) TabletWorkspace(state)
        else PhoneWorkspace(state)
    }
}

@Composable
private fun PhoneWorkspace(state: AppState) {
    var tabName by rememberSaveable { mutableStateOf(RootTab.TODAY.name) }
    var fileStack by remember { mutableStateOf<List<String>>(emptyList()) }
    var settingsVisible by remember { mutableStateOf(false) }
    var captureVisible by remember { mutableStateOf(false) }
    var organizeTarget by remember { mutableStateOf<OrganizationSection?>(null) }
    var libraryArticles by rememberSaveable { mutableStateOf(true) }
    var timelineVisible by rememberSaveable { mutableStateOf(false) }
    var chromeHidden by remember { mutableStateOf(false) }
    var lastRootBackAt by remember { mutableLongStateOf(0L) }
    val tab = RootTab.valueOf(tabName)
    val snackbars = remember { SnackbarHostState() }
    val activity = LocalActivity.current
    val backdrop = rememberGlassBackdrop()

    BackHandler {
        when {
            timelineVisible -> timelineVisible = false
            settingsVisible -> settingsVisible = false
            captureVisible -> captureVisible = false
            fileStack.isNotEmpty() -> fileStack = fileStack.dropLast(1)
            tab != RootTab.TODAY -> tabName = RootTab.TODAY.name
            System.currentTimeMillis() - lastRootBackAt < 2_000L -> activity?.finish()
            else -> {
                lastRootBackAt = System.currentTimeMillis()
                state.notify("Appuyez encore une fois pour quitter.", "warning")
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbars.showSnackbar(it)
            state.notify(null)
        }
    }
    UsageTracker(state)

    Box(Modifier.fillMaxSize().background(Canvas)) {
        Scaffold(
            containerColor = Canvas,
            snackbarHost = {
                SnackbarHost(snackbars) { data ->
                    val color = when (state.messageTone) {
                        "error" -> Danger
                        "warning" -> Warning
                        else -> Success
                    }
                    Snackbar(
                        snackbarData = data,
                        modifier = Modifier.padding(bottom = if (chromeHidden) 0.dp else 82.dp),
                        containerColor = color,
                        contentColor = Canvas,
                    )
                }
            },
        ) { padding ->
            // Lists run under the dock; the pages that fill the screen stop above it.
            val flows = tab == RootTab.LIBRARY || tab == RootTab.YOU
            val inset = if (chromeHidden) 0.dp else 88.dp
            CompositionLocalProvider(LocalDockInset provides if (flows) inset + padding.calculateBottomPadding() else 0.dp) {
            AnimatedContent(
                tab,
                modifier = Modifier.fillMaxSize().glassSource(backdrop).background(Canvas).padding(
                    top = padding.calculateTopPadding(),
                    bottom = if (flows && !chromeHidden) 0.dp else inset + padding.calculateBottomPadding(),
                ),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "root-navigation",
            ) { current ->
                when (current) {
                    RootTab.TODAY -> TodayScreen(
                        state = state,
                        openSettings = { settingsVisible = true },
                        openReview = { tabName = RootTab.REVIEW.name },
                        openArticles = {
                            libraryArticles = true
                            tabName = RootTab.LIBRARY.name
                        },
                        openSection = {
                            organizeTarget = it
                            tabName = RootTab.YOU.name
                        },
                        openSource = { fileStack = listOf(it) },
                        openTimeline = { timelineVisible = true },
                    )
                    RootTab.LIBRARY -> if (libraryArticles) {
                        ArticlesScreen(
                            state,
                            onDetailChange = { chromeHidden = it },
                            openFiles = { libraryArticles = false },
                        )
                    } else {
                        FilesScreen(
                            state,
                            openOverlay = { fileStack = listOf(it) },
                            openArticles = { libraryArticles = true },
                        )
                    }
                    RootTab.CAPTURE -> Unit
                    RootTab.REVIEW -> ReviewScreen(state, openSource = { fileStack = listOf(it) }, onImmersiveChange = { chromeHidden = it })
                    RootTab.YOU -> OrganizationScreen(
                        state,
                        organizeTarget,
                        { organizeTarget = null },
                        onDetailChange = { chromeHidden = it },
                        openSettings = { settingsVisible = true },
                    )
                }
            }
            }
        }
        if (!chromeHidden) OpusculeDock(
            backdrop, tab,
            select = { item -> if (item == RootTab.CAPTURE) captureVisible = true else tabName = item.name },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        AnimatedVisibility(
            timelineVisible,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            HistoricalTimelineScreen(state) { timelineVisible = false }
        }
        AnimatedVisibility(
            fileStack.isNotEmpty(),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            fileStack.lastOrNull()?.let {
                FileViewerScreen(
                    state,
                    it,
                    { fileStack = fileStack.dropLast(1) },
                    { linkedId -> if (fileStack.lastOrNull() != linkedId) fileStack = fileStack + linkedId },
                )
            }
        }
        AnimatedVisibility(
            settingsVisible,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            SettingsScreen(state) { settingsVisible = false }
        }
        if (captureVisible) {
            QuickCaptureSheet(state) { captureVisible = false }
        }
    }
}

/** The floating dock: four places in one pane of glass, and Capture beside it, always one tap away. */
@Composable
private fun OpusculeDock(backdrop: GlassBackdrop, selected: RootTab, select: (RootTab) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).height(66.dp).glass(shape, 33.dp, backdrop).padding(5.dp).selectableGroup()) {
            RootTab.entries.filter { it != RootTab.CAPTURE }.forEach { item ->
                val active = item == selected
                val tint by animateColorAsState(if (active) Opuscule else Ink.copy(alpha = .72f), label = "dock-tint")
                val pill by animateColorAsState(Opuscule.copy(alpha = if (active) .14f else 0f), label = "dock-pill")
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(shape).background(pill).selectable(active, role = Role.Tab) { Feel.play(Cue.TAP); select(item) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Icon(item.icon, null, tint = tint, modifier = Modifier.size(23.dp))
                    Text(item.label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        Box(
            Modifier.size(66.dp).shadow(12.dp, CircleShape, ambientColor = Opuscule, spotColor = Opuscule).clip(CircleShape).background(Opuscule)
                .clickable(role = Role.Button) { Feel.play(Cue.TAP); select(RootTab.CAPTURE) },
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Add, "Capturer", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp)) }
    }
}

@Composable
internal fun UsageTracker(state: AppState) {
    val token = state.token ?: return
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(token) {
        val job = scope.launch {
            while (isActive) {
                delay(60_000)
                val logicalDay = LocalDateTime.now().minusHours(3).toLocalDate().toString()
                runCatching { state.api.trackUsage(token, logicalDay, 60) }
            }
        }
        onPauseOrDispose { job.cancel() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(state: AppState, onBack: () -> Unit) {
    var appearanceVisible by remember { mutableStateOf(false) }
    var readingVisible by remember { mutableStateOf(false) }
    val themeLabel = when (state.themeMode) {
        "dark" -> "Sombre"
        "light" -> "Clair"
        else -> "Système"
    }
    DetailScaffold("Réglages", onBack, applyStatusInset = true) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(58.dp).clip(CircleShape).background(Opuscule), contentAlignment = Alignment.Center) {
                    Text(
                        state.user?.username?.take(1)?.uppercase().orEmpty(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                Column(Modifier.padding(start = 14.dp)) {
                    Text(state.user?.username.orEmpty(), style = MaterialTheme.typography.titleLarge)
                    Text("Compte Opuscule", color = Muted)
                }
            }
            SurfaceGroup {
                ActionRow(
                    "Apparence",
                    "$themeLabel · ${(state.interfaceZoom * 100).toInt()} % · Police, densité, sons",
                    Glyphs.TipsAndUpdates,
                    onClick = { appearanceVisible = true },
                )
                HorizontalDivider(color = Divider)
                ActionRow(
                    "Taille de lecture",
                    "${state.readingFontSize.toInt()} sp · notes et documents",
                    Glyphs.FormatSize,
                    onClick = { readingVisible = true },
                )
                HorizontalDivider(color = Divider)
                ActionRow("Version", "${fr.opuscule.android.BuildConfig.VERSION_NAME} · Android natif", Glyphs.Description, onClick = {}, trailing = {})
            }
            SurfaceGroup {
                ActionRow("Se déconnecter", "Retirer la session de cet appareil", Glyphs.Logout, state::logout, destructive = true, trailing = {})
            }
        }
    }
    if (appearanceVisible) {
        ModalBottomSheet(
            onDismissRequest = { appearanceVisible = false },
            containerColor = ReadingPaper,
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Apparence", style = MaterialTheme.typography.headlineMedium)
                SectionLabel("Zoom de l’application · ${(state.interfaceZoom * 100).toInt()} %")
                Slider(value = state.interfaceZoom, onValueChange = state::updateInterfaceZoom, valueRange = .8f..1.3f, steps = 9)
                SectionLabel("Taille du texte · ${(state.interfaceTextScale * 100).toInt()} %")
                Slider(value = state.interfaceTextScale, onValueChange = state::updateInterfaceTextScale, valueRange = .85f..1.3f, steps = 8)
                SectionLabel("Police d’écriture")
                listOf("opuscule" to "Opuscule, lecture avec empattements", "sans" to "Sans empattement", "serif" to "Avec empattements partout", "mono" to "Chasse fixe").forEach { (font, label) ->
                    SettingsChoice(label, state.fontFamily == font) { state.updateFontFamily(font) }
                }
                TextButton(onClick = {
                    state.updateInterfaceZoom(1f)
                    state.updateInterfaceTextScale(1f)
                    state.updateFontFamily("opuscule")
                }) { Text("Réinitialiser la taille et la police") }
                SectionLabel("Thème")
                listOf(
                    "system" to "Suivre le téléphone",
                    "light" to "Clair",
                    "dark" to "Sombre",
                ).forEach { (mode, label) ->
                    SettingsChoice(label, state.themeMode == mode) { state.updateThemeMode(mode) }
                }
                SectionLabel("Densité")
                SettingsChoice("Compact · plus d’espace utile", state.compactInterface) {
                    state.updateCompactInterface(true)
                }
                SettingsChoice("Confort · éléments plus espacés", !state.compactInterface) {
                    state.updateCompactInterface(false)
                }
                SectionLabel("Sons et vibrations")
                SettingsSwitch(Glyphs.Sound, "Sons", "Tâche faite, réponse, création, page tournée", Feel.sound) {
                    Feel.updateSound(it)
                    if (it) Feel.play(Cue.DONE)
                }
                SettingsSwitch(Glyphs.Vibration, "Vibrations", "Une touche légère sous le doigt", Feel.haptic) {
                    Feel.updateHaptic(it)
                    if (it) Feel.play(Cue.DONE)
                }
                PrimaryButton("Terminé", { appearanceVisible = false }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if (readingVisible) {
        ModalBottomSheet(
            onDismissRequest = { readingVisible = false },
            containerColor = ReadingPaper,
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Taille de lecture", style = MaterialTheme.typography.headlineMedium)
                Text("Ajustez le corps du texte des notes Markdown.", color = Muted)
                Column(
                    Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .background(Surface).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Lire, comprendre, retenir.",
                        color = Ink,
                        fontSize = state.readingFontSize.sp,
                        lineHeight = (state.readingFontSize * 1.45f).sp,
                    )
                    Text("${state.readingFontSize.toInt()} sp", color = Opuscule, style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = state.readingFontSize,
                    onValueChange = state::updateReadingFontSize,
                    valueRange = 14f..25f,
                    steps = 21,
                )
                PrimaryButton("Terminé", { readingVisible = false }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SettingsSwitch(icon: ImageVector, label: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(15.dp)).background(Surface)
            .toggleable(checked, role = Role.Switch, onValueChange = change).padding(horizontal = 15.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Opuscule, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, null)
    }
}

@Composable
private fun SettingsChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(15.dp))
            .background(if (selected) OpusculeSoft else Surface)
            .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = if (selected) Opuscule else Ink, style = MaterialTheme.typography.labelLarge)
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .background(if (selected) Opuscule else Divider),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Glyphs.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
        }
    }
}
