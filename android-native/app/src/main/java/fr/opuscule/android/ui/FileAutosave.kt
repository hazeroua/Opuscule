package fr.opuscule.android.ui

import androidx.compose.runtime.*
import fr.opuscule.android.AppState
import fr.opuscule.android.data.FileDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class FileAutosave<T>(
    private val state: AppState,
    private var remote: FileDetail,
    private val scope: CoroutineScope,
    initialContent: T,
    private val serialize: (T) -> String,
    private val content: () -> T,
) {
    private val saves = Mutex()
    private var saved by mutableStateOf(initialContent)
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    val dirty get() = content() != saved
    val label get() = when {
        failed -> "Enregistrement impossible"
        saving -> "Enregistrement…"
        dirty -> "Modifications en attente"
        else -> "Enregistré"
    }

    fun save(after: (() -> Unit)? = null) {
        scope.launch {
            saves.withLock {
                val token = state.token ?: return@withLock
                if (!remote.canEdit || !dirty) {
                    after?.invoke()
                    return@withLock
                }
                saving = true
                failed = false
                try {
                    do {
                        val snapshot = content()
                        remote = state.api.updateFile(token, remote, withContext(Dispatchers.Default) { serialize(snapshot) })
                        saved = snapshot
                    } while (after != null && dirty)
                    after?.invoke()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failed = true
                    state.handle(error)
                } catch (_: OutOfMemoryError) {
                    // The draft stays open and the next change tries again: better than losing everything.
                    failed = true
                    state.notify("Ce fichier est trop lourd pour la mémoire de la tablette. Retire ou réduis des photos.", "error")
                } finally {
                    saving = false
                }
            }
        }
    }
}

@Composable
internal fun rememberFileAutosave(state: AppState, file: FileDetail, content: String): FileAutosave<String> =
    rememberFileAutosave(state, file, content, file.content) { it }

@Composable
internal fun <T> rememberFileAutosave(state: AppState, file: FileDetail, content: T, initialContent: T, serialize: (T) -> String): FileAutosave<T> {
    val latest by rememberUpdatedState(content)
    val scope = rememberCoroutineScope()
    val autosave = remember(file.id) { FileAutosave(state, file, scope, initialContent, serialize) { latest } }
    LaunchedEffect(content, file.canEdit) {
        if (file.canEdit && autosave.dirty) {
            delay(850)
            autosave.save()
        }
    }
    return autosave
}

@Composable
internal fun RegisterFileNavigation(navigation: NotebookNavigation?, fileId: String, autosave: FileAutosave<*>) {
    DisposableEffect(navigation, fileId, autosave) {
        navigation?.beforeLeaving = { action -> autosave.save(action) }
        onDispose { navigation?.beforeLeaving = null }
    }
}
