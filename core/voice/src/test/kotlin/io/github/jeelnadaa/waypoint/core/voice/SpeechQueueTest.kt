package io.github.jeelnadaa.waypoint.core.voice

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechQueueTest {
    /** Clips take one second. "gone" cannot be played, "stuck" never ends, "crash" throws. */
    private class Output(var phone: Phone = Phone.WORKS) : SpeechOutput {
        enum class Phone { WORKS, SILENT, STUCK }
        val heard = mutableListOf<String>()
        var held = 0
        override suspend fun play(clip: String): Boolean {
            when (clip) {
                "gone" -> return false
                "stuck" -> awaitCancellation()
                "crash" -> error("broken player")
            }
            heard += clip
            delay(1_000)
            return true
        }
        override suspend fun speak(text: String): Boolean = when (phone) {
            Phone.WORKS -> { heard += "phone: $text"; delay(1_000); true }
            Phone.SILENT -> false
            Phone.STUCK -> CompletableDeferred<Boolean>().await()
        }
        override fun hold(on: Boolean) { held += if (on) 1 else -1 }
    }

    private fun line(clip: String?, text: String = "words", backup: String? = null) = Utterance(text, clip, "Guide", backup)
    private fun TestScope.queue(out: Output) = SpeechQueue(backgroundScope, out) { currentTime }

    @Test fun linesFollowEachOtherAndMusicComesBackOnce() = runTest {
        val out = Output(); val q = queue(out)
        q.say(line("a")); q.say(line("b")); runCurrent()
        assertThat(q.speaking.value?.clip).isEqualTo("a")
        assertThat(out.held).isEqualTo(1)
        // The second line does not wait until the first subtitle is gone.
        advanceTimeBy(1_001)
        assertThat(q.speaking.value?.clip).isEqualTo("b")
        advanceTimeBy(1_001)
        assertThat(out.held).isEqualTo(0)
        advanceTimeBy(2_000)
        assertThat(q.speaking.value).isNull()
        assertThat(out.heard).containsExactly("a", "b").inOrder()
    }

    @Test fun nothingSilencesTheLinesAfterIt() = runTest {
        for (phone in Output.Phone.entries) for (clip in listOf(null, "gone", "stuck", "crash")) {
            val out = Output(phone); val q = queue(out)
            q.say(line(clip)); advanceTimeBy(SpeechQueue.LONGEST_LINE_MS + 100)
            q.say(line("next")); advanceTimeBy(1_100)
            assertThat(out.heard).contains("next")
            assertThat(out.held).isEqualTo(0)
        }
    }

    @Test fun aLostRecordingIsReadByThePhoneAndASilentPhoneByTheBuiltInVoice() = runTest {
        val works = Output(); queue(works).say(line("gone", "Turn left", "built-in")); advanceUntilIdle(); runCurrent(); advanceTimeBy(3_000)
        assertThat(works.heard).containsExactly("phone: Turn left")
        val silent = Output(Output.Phone.SILENT); queue(silent).say(line(null, "Turn left", "built-in")); advanceTimeBy(3_000)
        assertThat(silent.heard).containsExactly("built-in")
    }

    @Test fun muteStopsGuidanceButNotASampleAndSoundComesBack() = runTest {
        val out = Output(); val q = queue(out)
        q.say(line("long")); q.say(line("waiting")); runCurrent()
        q.muted = true; advanceTimeBy(100)
        assertThat(out.held).isEqualTo(0)
        q.say(line("guidance")); advanceTimeBy(3_000)
        q.sample(line("sample")); advanceTimeBy(3_000)
        q.muted = false
        q.say(line("again")); advanceTimeBy(3_000)
        assertThat(out.heard).containsExactly("long", "sample", "again").inOrder()
    }

    @Test fun aSampleComesAtOnceAndOldGuidanceIsDropped() = runTest {
        val out = Output(); val q = queue(out)
        q.say(line("a")); q.say(line("b")); advanceTimeBy(300)
        q.sample(line("sage")); advanceTimeBy(300)
        q.sample(line("outlaw")); advanceTimeBy(3_000)
        assertThat(out.heard).containsExactly("a", "sage", "outlaw").inOrder()
        out.heard.clear()
        // Stuck for longer than a turn is worth announcing.
        q.say(line("stuck")); runCurrent(); q.say(line("too late")); advanceTimeBy(SpeechQueue.LONGEST_LINE_MS + 100)
        q.say(line("in time")); advanceTimeBy(1_100)
        assertThat(out.heard).containsExactly("in time")
    }

    @Test fun onlyTheNewestLinesWait() = runTest {
        val out = Output(); val q = queue(out)
        q.say(line("now")); runCurrent()
        (1..7).forEach { q.say(line("$it")) }
        advanceTimeBy(6_000)
        assertThat(out.heard).containsExactly("now", "4", "5", "6", "7").inOrder()
    }
}
