package io.github.jeelnadaa.waypoint

import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The real player with the phone's real sound and speech services: no voice may stop the ones after it. */
@RunWith(AndroidJUnit4::class)
class VoicePlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as WaypointApp

    @Test fun thePhonesVoiceCanBeReached() {
        val answer = CountDownLatch(1)
        var status = Int.MIN_VALUE
        instrumentation.runOnMainSync { TextToSpeech(app) { status = it; answer.countDown() } }
        answer.await(30, TimeUnit.SECONDS)
        Log.i("VoicePlaybackTest", "text to speech status $status")
        assertWithMessage("text to speech status").that(status).isEqualTo(TextToSpeech.SUCCESS)
    }

    @Test fun everyVoiceLeavesTheNextOneTalking() = runBlocking {
        val player = app.graph.voicePlayer
        val sergeant = app.graph.voices.byId("sergeant")!!
        fun clip(event: String) = sergeant.clips(event, "now").first().let { Utterance(it.text, sergeant.location.path(it.file), "Sergeant") }
        val lines = listOf(
            clip("depart"), Utterance("Turn left onto Station Road.", null, "Guide"), clip("turn_left"),
            Utterance("A recording that is gone.", "/data/local/tmp/gone.ogg", "Guide"), clip("turn_right"),
            Utterance("", null, "Guide"), clip("arrive"),
        )
        for ((i, line) in lines.withIndex()) {
            val from = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync { player.say(line) }
            assertWithMessage("line $i starts").that(wait(20) { player.speaking.value === line }).isTrue()
            assertWithMessage("line $i ends").that(wait(30) { player.speaking.value !== line }).isTrue()
            Log.i("VoicePlaybackTest", "line $i took ${SystemClock.uptimeMillis() - from} ms")
        }
    }

    private fun wait(seconds: Int, condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (SystemClock.uptimeMillis() < end) { if (condition()) return true; SystemClock.sleep(30) }
        return condition()
    }
}
