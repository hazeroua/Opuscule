package fr.opuscule.android

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.opuscule.android.data.ApiClient
import fr.opuscule.android.data.ApiException
import fr.opuscule.android.data.ReviewSource
import fr.opuscule.android.data.SecureTokenStore
import fr.opuscule.android.data.User
import kotlinx.coroutines.launch

class AppState(application: Application) : AndroidViewModel(application) {
    val api = ApiClient()
    private val tokenStore = SecureTokenStore(application)
    private val appearancePreferences =
        application.getSharedPreferences("opuscule_appearance", Application.MODE_PRIVATE)
    private val capturePreferences =
        application.getSharedPreferences("opuscule_capture", Application.MODE_PRIVATE)

    var user by mutableStateOf<User?>(null)
        private set
    var restoring by mutableStateOf(true)
        private set
    var authBusy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    /** Changes when a file is created outside of the file list. */
    var filesRevision by mutableIntStateOf(0)
    var messageTone by mutableStateOf("success")
        private set
    var compactInterface by mutableStateOf(appearancePreferences.getBoolean("compact_interface", true))
        private set
    var themeMode by mutableStateOf(appearancePreferences.getString("theme_mode", "dark") ?: "dark")
        private set
    var interfaceZoom by mutableStateOf(appearancePreferences.getFloat("interface_zoom", 1f).coerceIn(.8f, 1.3f))
        private set
    var interfaceTextScale by mutableStateOf(appearancePreferences.getFloat("interface_text_scale", 1f).coerceIn(.85f, 1.3f))
        private set
    var fontFamily by mutableStateOf(appearancePreferences.getString("interface_font", "opuscule") ?: "opuscule")
        private set
    var readingFontSize by mutableStateOf(
        appearancePreferences.getFloat("reading_font_size", 17.5f).coerceIn(14f, 25f)
    )
        private set
    var definitionTargetId by mutableStateOf(capturePreferences.getString("definition_target_id", null))
        private set
    var definitionTargetLabel by mutableStateOf(capturePreferences.getString("definition_target_label", null))
        private set

    var token: String? = null
        private set

    init {
        viewModelScope.launch {
            token = tokenStore.load()
            if (token != null) {
                runCatching { api.me(token!!) }
                    .onSuccess {
                        user = it
                    }
                    .onFailure { clearSession() }
            }
            restoring = false
        }
    }

    fun authenticate(username: String, password: String, register: Boolean) {
        if (authBusy) return
        viewModelScope.launch {
            authBusy = true
            message = null
            runCatching { api.authenticate(username.trim(), password, register) }
                .onSuccess { (nextUser, nextToken) ->
                    token = nextToken
                    user = nextUser
                    tokenStore.save(nextToken)
                }
                .onFailure { message = it.userMessage() }
            authBusy = false
        }
    }

    fun logout() {
        val current = token
        clearSession()
        if (current != null) viewModelScope.launch { runCatching { api.logout(current) } }
    }

    fun notify(value: String?, tone: String = "success", cue: Cue? = if (tone == "error") Cue.ERROR else null) {
        if (value != null) cue?.let(Feel::play)
        message = value
        if (value != null) messageTone = tone
    }

    fun updateCompactInterface(compact: Boolean) {
        compactInterface = compact
        appearancePreferences.edit().putBoolean("compact_interface", compact).apply()
    }

    fun updateThemeMode(mode: String) {
        themeMode = mode.takeIf { it in setOf("system", "light", "dark") } ?: "system"
        appearancePreferences.edit().putString("theme_mode", themeMode).apply()
    }

    fun updateReadingFontSize(size: Float) {
        readingFontSize = size.coerceIn(14f, 25f)
        appearancePreferences.edit().putFloat("reading_font_size", readingFontSize).apply()
    }

    fun updateInterfaceZoom(value: Float) {
        interfaceZoom = value.coerceIn(.8f, 1.3f)
        appearancePreferences.edit().putFloat("interface_zoom", interfaceZoom).apply()
    }

    fun updateInterfaceTextScale(value: Float) {
        interfaceTextScale = value.coerceIn(.85f, 1.3f)
        appearancePreferences.edit().putFloat("interface_text_scale", interfaceTextScale).apply()
    }

    fun updateFontFamily(value: String) {
        fontFamily = if (value in listOf("sans", "serif", "mono")) value else "opuscule"
        appearancePreferences.edit().putString("interface_font", fontFamily).apply()
    }

    fun selectDefinitionTarget(source: ReviewSource) {
        definitionTargetId = source.id
        definitionTargetLabel = source.path.ifBlank { source.title }
        capturePreferences.edit()
            .putString("definition_target_id", definitionTargetId)
            .putString("definition_target_label", definitionTargetLabel)
            .apply()
    }

    fun handle(error: Throwable) {
        if (error is ApiException && error.status == 401) clearSession()
        message = error.userMessage()
        messageTone = "error"
        Feel.play(Cue.ERROR)
    }

    private fun clearSession() {
        token = null
        user = null
        tokenStore.clear()
    }
}

fun Throwable.userMessage(): String = message?.takeIf { it.isNotBlank() } ?: "Une erreur est survenue."
