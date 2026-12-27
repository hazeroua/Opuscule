package fr.opuscule.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeelTest {
    @Test
    fun closeSuccessesClimbThenRest() {
        Feel.step(Cue.RETRY, 0)
        assertEquals(listOf(0, 2, 4, 7, 9, 9), (1..6).map { Feel.step(Cue.DONE, it * 1_000L) })
        Feel.step(Cue.RETRY, 7_000)
        assertEquals(0, Feel.step(Cue.DONE, 8_000))
        assertEquals("une longue pause repart du bas", 0, Feel.step(Cue.DONE, 80_000))
    }

    @Test
    fun choicesSurviveAndTheMicrophoneHearsNothing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Feel.prepare(app)
        Feel.updateSound(false)
        Feel.updateHaptic(false)
        val saved = app.getSharedPreferences("opuscule_feel", 0)
        assertFalse(saved.getBoolean("sound", true) || saved.getBoolean("haptic", true))
        Feel.updateSound(true)
        Feel.updateHaptic(true)
        assertTrue(Feel.sound && Feel.haptic)

        Feel.last = null
        Feel.hushed = true
        Feel.play(Cue.DONE)
        assertNull(Feel.last)
        Feel.hushed = false
        Cue.entries.forEach { Feel.play(it); assertEquals(it, Feel.last) }
    }
}
