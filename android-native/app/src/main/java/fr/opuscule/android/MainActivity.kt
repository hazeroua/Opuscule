package fr.opuscule.android

import android.Manifest
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.opuscule.android.ui.AuthScreen
import fr.opuscule.android.ui.OpusculeApp
import fr.opuscule.android.ui.OpusculeTheme
import fr.opuscule.android.ui.PenButtons

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Feel.prepare(application)
        DailyReminderScheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2049)
        setContent {
            val state: AppState = viewModel()
            OpusculeTheme(
                themeMode = state.themeMode,
                compactInterface = state.compactInterface,
                readingFontSize = state.readingFontSize,
                interfaceZoom = state.interfaceZoom,
                interfaceTextScale = state.interfaceTextScale,
                fontFamily = state.fontFamily,
            ) {
                Surface(Modifier.fillMaxSize()) {
                    Root(state)
                }
            }
        }
    }

    // The buttons of a pen arrive as movements, hovers or keys depending on the device.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = PenButtons.active?.key(event) == true ||
        super.dispatchKeyEvent(event) || PenButtons.active?.shortcut(event) == true

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        PenButtons.active?.sync(event)
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        PenButtons.active?.sync(event)
        return super.dispatchGenericMotionEvent(event)
    }
}

@Composable
private fun Root(state: AppState) {
    when {
        state.restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        state.user == null -> AuthScreen(state)
        else -> OpusculeApp(state)
    }
}
