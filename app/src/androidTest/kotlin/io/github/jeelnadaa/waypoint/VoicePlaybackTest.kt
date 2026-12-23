package io.github.jeelnadaa.waypoint

import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        assertEquals("text to speech status", TextToSpeech.SUCCESS, status)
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
            assertTrue("line $i starts", wait(20) { player.speaking.value === line })
            assertTrue("line $i ends", wait(30) { player.speaking.value !== line })
            Log.i("VoicePlaybackTest", "line $i took ${SystemClock.uptimeMillis() - from} ms")
        }
    }

    /** Android closes the speech service whenever it likes: for an update, or for want of memory. */
    @Test fun aSpeechServiceThatDiesMidSentenceDoesNotSilenceTheApp() = runBlocking {
        val player = app.graph.voicePlayer
        val sergeant = app.graph.voices.byId("sergeant")!!
        val sentence = Utterance("In five hundred metres, turn left onto the long road that leads past the old station and over the bridge to the other side of the river.", null, "Guide")
        instrumentation.runOnMainSync { player.say(sentence) }
        assertTrue("the sentence starts", wait(20) { player.speaking.value === sentence })
        SystemClock.sleep(2_500)
        Shots.shell("am force-stop com.google.android.tts")
        assertTrue("the sentence ends", wait(25) { player.speaking.value !== sentence })
        for (event in listOf("turn_right", "arrive")) {
            val clip = sergeant.clips(event, "now").first().let { Utterance(it.text, sergeant.location.path(it.file), "Sergeant") }
            instrumentation.runOnMainSync { player.say(clip) }
            assertTrue("$event is spoken", wait(10) { player.speaking.value === clip })
            assertTrue("$event ends", wait(15) { player.speaking.value !== clip })
        }
        // And the phone's voice is back for the next sentence.
        val next = Utterance("Turn right.", null, "Guide")
        instrumentation.runOnMainSync { player.say(next) }
        assertTrue("the phone speaks again", wait(20) { player.speaking.value === next })
        assertTrue("and finishes", wait(20) { player.speaking.value !== next })
    }

    @Test fun aDownloadedVoiceIsHeard() = runBlocking {
        Shots.needInternet()
        val player = app.graph.voicePlayer
        val kind = io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE
        app.graph.packs.ensure(kind, "sage")
        val sage = checkNotNull(app.graph.voices.byId("sage")) { "sage did not arrive: ${app.graph.packs.state.value.find(kind, "sage")}" }
        for (event in listOf("depart", "turn_left", "arrive")) {
            val clip = sage.clips(event, "now").first().let { Utterance(it.text, sage.location.path(it.file), "Sage") }
            val from = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync { player.say(clip) }
            assertTrue("$event starts", wait(10) { player.speaking.value === clip })
            assertTrue("$event ends", wait(20) { player.speaking.value !== clip })
            val took = SystemClock.uptimeMillis() - from
            Log.i("VoicePlaybackTest", "sage $event took $took ms")
            assertTrue("$event was played, not skipped ($took ms)", took > 1_900)
        }
    }

    private fun wait(seconds: Int, condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (SystemClock.uptimeMillis() < end) { if (condition()) return true; SystemClock.sleep(30) }
        return condition()
    }
}
