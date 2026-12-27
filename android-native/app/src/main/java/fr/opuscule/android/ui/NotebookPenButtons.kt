package fr.opuscule.android.ui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Same names and rules as notebookPen.js on the web.
internal val penActions = linkedMapOf(
    "none" to "Rien", "eraser" to "Gomme", "highlighter" to "Surligneur", "pan" to "Déplacer la feuille", "undo" to "Annuler",
    "redo" to "Rétablir", "next" to "Page suivante", "previous" to "Page précédente", "keyboard" to "Stylet ⇄ Clavier",
)
private val heldActions = setOf("eraser", "highlighter", "pan")
internal val penSources = linkedMapOf(
    "primary" to "Bouton du bas", "secondary" to "Bouton du haut", "tertiary" to "Troisième bouton", "tail" to "Bouton du bout",
    "squeeze" to "Pincer le stylet", "doubletap" to "Double tape", "slideup" to "Glisser vers le haut", "slidedown" to "Glisser vers le bas",
)
private val defaultActions = mapOf(
    "primary" to "highlighter", "secondary" to "eraser", "squeeze" to "eraser", "doubletap" to "undo", "slideup" to "previous", "slidedown" to "next",
)
internal val xiaomiGestures = listOf("squeeze", "doubletap", "slideup", "slidedown")

internal fun penSourceName(source: String): String = penSources[source]
    ?: "Touche " + KeyEvent.keyCodeToString(source.removePrefix("key:").toIntOrNull() ?: 0).removePrefix("KEYCODE_")

/** Keys that belong to typing or to the system, never to a pen. */
private val ordinaryKeys = setOf(
    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_LANGUAGE_SWITCH,
    KeyEvent.KEYCODE_UNKNOWN,
)

/** What the barrel of the Focus Pen Pro really sends, whatever key name the tablet gives it. */
private val focusPenScans = mapOf(189 to "squeeze", 96 to "doubletap", 73 to "slideup", 81 to "slidedown")

internal fun penKey(event: KeyEvent, device: String? = event.device?.name): String? {
    if (device?.contains("Focus Pen", ignoreCase = true) == true) focusPenScans[event.scanCode]?.let { return it }
    val gamepad = event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)
    return when (event.keyCode) {
        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> "primary"
        KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> "secondary"
        KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> "tertiary"
        KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL -> "tail"
        // HyperOS reports the gestures of the Focus Pen Pro as these keys.
        KeyEvent.KEYCODE_BUTTON_7 -> if (gamepad) null else "squeeze"
        KeyEvent.KEYCODE_BUTTON_8 -> if (gamepad) null else "doubletap"
        KeyEvent.KEYCODE_BUTTON_9 -> if (gamepad) null else "slideup"
        KeyEvent.KEYCODE_BUTTON_10 -> if (gamepad) null else "slidedown"
        else -> if (gamepad || event.keyCode in ordinaryKeys || KeyEvent.isModifierKey(event.keyCode) || event.unicodeChar != 0 ||
            event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) null else "key:${event.keyCode}"
    }
}

/** "undo", "redo" or null. */
internal fun notebookHistoryKey(event: KeyEvent): String? = when {
    !(event.isCtrlPressed || event.isMetaPressed) || event.isAltPressed -> null
    event.keyCode == KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) "redo" else "undo"
    event.keyCode == KeyEvent.KEYCODE_Y -> "redo"
    else -> null
}

/** Held, a tool lasts while the button is down; clicked, it stays until the next click. */
internal class PenButtons(private val preferences: SharedPreferences? = null, private val perform: (String) -> Unit) {
    private class Press(val action: String) { var used = false }

    val actions = mutableStateMapOf<String, String>().apply {
        putAll(defaultActions)
        // Version 1.14.0 stored "none" for a double tap as soon as it was heard, without anyone choosing it.
        if (preferences != null && !preferences.contains("pen_doubletap")) preferences.edit().putBoolean("pen_doubletap", true).apply {
            if (preferences.getString(Prefix + "doubletap", null) == "none") remove(Prefix + "doubletap")
        }.apply()
        preferences?.all?.forEach { (key, value) -> if (key.startsWith(Prefix) && value in penActions) put(key.removePrefix(Prefix), value as String) }
    }
    /** While the settings are open, signals are shown instead of acting. */
    var listening by mutableStateOf(false)
    var heard by mutableStateOf<String?>(null)
    var xiaomi by mutableStateOf(false)
    /** What the tablet does itself with a squeeze and a double tap, null when it does not tell; see [XiaomiPen.setting]. */
    var pinchSetting by mutableStateOf<Int?>(null)
    var doubleTapSetting by mutableStateOf<Int?>(null)
    /** Signals that reached the application at least once, on this tablet. */
    var received by mutableStateOf(preferences?.getStringSet("pen_received", null)?.toSet().orEmpty())
        private set
    /** HyperOS keeps the squeeze for its shortcut panel, or did until proven otherwise. */
    val squeezeTaken get() = pinchSetting == ShortcutPanel || pinchSetting == 0 || (pinchSetting == null && "squeeze" !in received)
    private val down = LinkedHashMap<String, Press>()
    private val released = HashMap<String, Long>()
    private var buttons = 0

    fun assign(source: String, action: String) {
        actions[source] = action
        preferences?.edit()?.putString(Prefix + source, action)?.apply()
    }

    fun press(source: String, time: Long = Long.MAX_VALUE) {
        if (source in down) return
        if (source == "squeeze" && pinchSetting == ShortcutPanel) pinchSetting = null
        if (source !in received) {
            received = received + source
            preferences?.edit()?.putStringSet("pen_received", received)?.apply()
        }
        // Android can announce the same press twice: with the pen's movement, then as a key.
        if (time - (released[source] ?: Long.MIN_VALUE / 2) in 0 until 60) { down[source] = Press("none"); return }
        if (listening) {
            down[source] = Press("none")
            heard = source
            if (source !in actions) assign(source, "none")
            return
        }
        val action = actions[source] ?: "none"
        down[source] = Press(action)
        if (action != "none" && action !in heldActions) perform(action)
    }

    fun release(source: String, time: Long = Long.MIN_VALUE / 2) {
        val press = down.remove(source) ?: return
        released[source] = time
        if (!press.used && (press.action == "eraser" || press.action == "highlighter")) perform(press.action)
    }

    /** Buttons are only known through the movements of the pen, on or above the screen. */
    fun sync(event: MotionEvent) {
        val type = event.getToolType(event.actionIndex)
        if (type != MotionEvent.TOOL_TYPE_STYLUS && type != MotionEvent.TOOL_TYPE_ERASER) return
        val now = event.buttonState
        listOf(
            "primary" to (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY),
            "secondary" to (MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_TERTIARY),
        ).forEach { (source, mask) ->
            if (now and mask != 0 && buttons and mask == 0) press(source, event.eventTime)
            else if (now and mask == 0 && buttons and mask != 0) release(source, event.eventTime)
        }
        buttons = now
    }

    /** True when the key was a pen signal in use, which nothing else should receive. */
    fun key(event: KeyEvent): Boolean {
        val source = penKey(event) ?: return false
        if (!listening && source !in down && (actions[source] ?: "none") == "none") return false
        // Gestures repeat while they last: they act once.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) press(source, event.eventTime)
        else if (event.action == KeyEvent.ACTION_UP) release(source, event.eventTime)
        return true
    }

    /** Ctrl+Z and Ctrl+Y, once nothing with the focus wanted them. */
    fun shortcut(event: KeyEvent): Boolean {
        val action = notebookHistoryKey(event) ?: return false
        if (event.action == KeyEvent.ACTION_DOWN) perform(action)
        return true
    }

    /** What the pen does as it lands: a tool, "pan", "none" for a mere click, or null for the chosen tool. */
    fun land(): String? {
        var held: String? = null
        down.values.forEach { press ->
            press.used = true
            held = if (press.action in heldActions) press.action else held ?: if (press.action == "none") null else "none"
        }
        return held
    }

    fun reset() { down.clear(); buttons = 0 }

    companion object {
        private const val Prefix = "pen."
        const val ShortcutPanel = 5
        /** The notebook on screen. The activity sends it every pen event first. */
        var active: PenButtons? = null
    }
}

/**
 * The Focus Pen Pro only sends its gestures to applications registered with a HyperOS service.
 * Xiaomi does not document it; the calls below come from observing open source readers and note apps.
 * Anywhere else the service is missing and nothing happens.
 */
internal class XiaomiPen(private val context: Context, private val connected: (Boolean) -> Unit) : ServiceConnection {
    private var service: IBinder? = null
    private var bound = false
    private val callback = object : Binder() {
        init { attachInterface(null, "$Engine.IPencilEngineCallback") }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != 1) return super.onTransact(code, data, reply, flags)
            reply?.writeNoException()
            return true
        }
    }

    fun start() {
        if (bound) return
        val intent = Intent().setComponent(ComponentName(Package, "$Engine.PencilEngineManagerService"))
        bound = runCatching { context.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) runCatching { context.unbindService(this) }
    }

    fun stop() {
        // Not unregistered: the service keeps one registration per process and may refuse a second one.
        service?.let { engine -> runCatching { call(engine, 3) { writeInt(2); writeInt(0) } } }
        askForSqueeze(false)
        service = null
        if (bound) runCatching { context.unbindService(this) }
        bound = false
        connected(false)
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        service = binder ?: return
        // Refused when this process is already registered, which is fine.
        runCatching {
            val named = Settings.System.getString(context.contentResolver, "stylus_pencil_engine_version") == "0.3.2"
            call(binder, if (named) 4 else 1) {
                writeStrongBinder(callback)
                if (named) writeString(context.packageName)
            }
        }
        connected(runCatching { call(binder, 3) { writeInt(2); writeInt(1) } == 0 }.getOrDefault(false))
        askForSqueeze(true)
    }

    /** What Mi Canvas calls to receive the squeeze itself. HyperOS may ignore it from other applications. */
    @SuppressLint("PrivateApi")
    private fun askForSqueeze(on: Boolean) {
        runCatching {
            val manager = Class.forName("miui.hardware.input.MiuiInputManager")
            manager.getMethod("enableStylusCaseForApp", String::class.java, Boolean::class.javaPrimitiveType)
                .invoke(manager.getMethod("getInstance").invoke(null), context.packageName, on)
        }
    }

    override fun onServiceDisconnected(name: ComponentName?) { service = null; connected(false) }
    override fun onBindingDied(name: ComponentName?) = stop()

    private fun call(engine: IBinder, code: Int, arguments: Parcel.() -> Unit): Int {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken("$Engine.IPencilEngine")
            data.arguments()
            check(engine.transact(code, data, reply, 0))
            reply.readException()
            return if (code == 3) reply.readInt() else 0
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val Package = "com.xiaomi.touchservice"
        private const val Engine = "$Package.pencilengine"

        /** The action chosen in the settings of the tablet: 0 is off, 5 the shortcut panel, which applications never hear of. */
        fun setting(context: Context, name: String): Int? = runCatching { Settings.System.getInt(context.contentResolver, name) }.getOrNull()

        fun openPenSettings(context: Context) {
            listOf(
                Intent().setClassName("com.miui.securitycore", "com.miui.miinput.stylus.StylusPinchSettingsActivity"),
                Intent("com.miui.miinput.action.KEYBOARD_AND_STYLUS_SETTINGS").setPackage("com.miui.securitycore"),
                Intent(Settings.ACTION_SETTINGS),
            ).firstOrNull { runCatching { context.startActivity(it) }.isSuccess }
        }
    }
}
