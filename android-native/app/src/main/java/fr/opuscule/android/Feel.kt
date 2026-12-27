package fr.opuscule.android

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import androidx.annotation.RawRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.pow

/**
 * Sons et vibrations d'Opuscule. Un son marque ce qui se termine, se crée ou disparaît ; la navigation
 * ne fait que vibrer et l'écriture reste muette. Même vocabulaire que le web (client/src/utils/feel.js),
 * mêmes fichiers (client/scripts/generate-sounds.py).
 */
enum class Cue(@RawRes val sound: Int?) {
    TAP(null), ERROR(null),
    DONE(R.raw.feel_done), RETRY(R.raw.feel_retry), FINISH(R.raw.feel_finish),
    DROP(R.raw.feel_drop), REMOVE(R.raw.feel_remove), PAGE(R.raw.feel_page),
}

object Feel {
    private const val LADDER_REST = 45_000L
    private const val VOLUME = .55f
    // Les réussites qui s'enchaînent montent la gamme pentatonique, puis restent en haut.
    private val ladder = intArrayOf(0, 2, 4, 7, 9)

    var sound by mutableStateOf(true)
        private set
    var haptic by mutableStateOf(true)
        private set

    /** Vrai pendant un enregistrement : le micro ne doit entendre ni son ni moteur. */
    var hushed = false

    /** Ce qui vient d'être joué, pour les tests. */
    internal var last: Cue? = null

    private var app: Application? = null
    private var pool: SoundPool? = null
    private val samples = mutableMapOf<Cue, Int>()
    private var vibrator: Vibrator? = null
    private var streak = 0
    private var lastDone: Long? = null

    fun prepare(application: Application) {
        if (app === application) return
        app = application
        val saved = preferences(application)
        sound = saved.getBoolean("sound", true)
        haptic = saved.getBoolean("haptic", true)
        @Suppress("DEPRECATION")
        vibrator = (application.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.takeIf { it.hasVibrator() }
        if (sound) loadSounds(application)
    }

    fun updateSound(on: Boolean) {
        sound = on
        app?.let { preferences(it).edit().putBoolean("sound", on).apply(); if (on) loadSounds(it) }
    }

    fun updateHaptic(on: Boolean) {
        haptic = on
        app?.let { preferences(it).edit().putBoolean("haptic", on).apply() }
    }

    fun play(cue: Cue) {
        if (hushed) return
        last = cue
        val rate = 2f.pow(step(cue, SystemClock.elapsedRealtime()) / 12f)
        // Un retour manqué ne doit jamais empêcher l'action qu'il accompagne.
        if (haptic) runCatching { buzz(cue) }
        if (sound) runCatching {
            val audio = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val sample = samples[cue]
            if (sample != null && audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL) pool?.play(sample, VOLUME, VOLUME, 1, 0, rate)
        }
    }

    /** Demi-tons à ajouter : seules les réussites rapprochées montent. */
    internal fun step(cue: Cue, now: Long): Int {
        if (cue == Cue.RETRY || cue == Cue.FINISH) lastDone = null
        if (cue != Cue.DONE) return 0
        streak = if (lastDone?.let { now - it < LADDER_REST } == true) (streak + 1).coerceAtMost(ladder.lastIndex) else 0
        lastDone = now
        return ladder[streak]
    }

    private fun preferences(context: Context) = context.getSharedPreferences("opuscule_feel", Context.MODE_PRIVATE)

    private fun loadSounds(context: Context) {
        if (pool != null) return
        runCatching {
            val next = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            ).build()
            pool = next
            Cue.entries.forEach { cue -> cue.sound?.let { samples[cue] = next.load(context, it, 1) } }
        }
    }

    private fun buzz(cue: Cue) {
        val motor = vibrator ?: return
        val effect = composed(motor, cue) ?: simple(cue)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else motor.vibrate(effect)
    }

    /** Les moteurs récents savent jouer des touches fines ; les autres reçoivent [simple]. */
    private fun composed(motor: Vibrator, cue: Cue): VibrationEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val tick = Composition.PRIMITIVE_TICK
        val click = Composition.PRIMITIVE_CLICK
        if (!motor.areAllPrimitivesSupported(tick, click)) return null
        val notes: List<Triple<Int, Float, Int>> = when (cue) {
            Cue.TAP -> listOf(Triple(tick, .5f, 0))
            Cue.PAGE -> listOf(Triple(tick, .3f, 0), Triple(tick, .45f, 45))
            Cue.DROP -> listOf(Triple(click, .5f, 0))
            Cue.DONE -> listOf(Triple(tick, .6f, 0), Triple(click, .75f, 60))
            Cue.RETRY, Cue.REMOVE -> listOf(Triple(click, .4f, 0), Triple(tick, .3f, 70))
            Cue.ERROR -> listOf(Triple(click, .9f, 0), Triple(click, .9f, 90))
            Cue.FINISH -> listOf(Triple(tick, .5f, 0), Triple(tick, .65f, 85), Triple(tick, .8f, 85), Triple(click, 1f, 85))
        }
        return VibrationEffect.startComposition().apply { notes.forEach { (kind, scale, delay) -> addPrimitive(kind, scale, delay) } }.compose()
    }

    private fun simple(cue: Cue): VibrationEffect = when (cue) {
        Cue.TAP, Cue.PAGE -> VibrationEffect.createOneShot(8, 70)
        Cue.DROP, Cue.RETRY, Cue.REMOVE -> VibrationEffect.createOneShot(16, 100)
        Cue.DONE -> VibrationEffect.createWaveform(longArrayOf(0, 10, 55, 16), -1)
        Cue.ERROR -> VibrationEffect.createWaveform(longArrayOf(0, 26, 60, 26), -1)
        Cue.FINISH -> VibrationEffect.createWaveform(longArrayOf(0, 12, 90, 12, 90, 12, 90, 34), -1)
    }
}
