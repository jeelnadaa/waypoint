package io.github.jeelnadaa.waypoint.core.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What makes the sound. Every call returns when the line is over, or at once with false when it could not be spoken. */
interface SpeechOutput {
    suspend fun play(clip: String): Boolean
    suspend fun speak(text: String): Boolean

    /** Other apps' music goes down while [on]. */
    fun hold(on: Boolean)
}

/**
 * Speaks one line after another. Whatever happens to one line (a lost recording, a speech service that never answers),
 * the next one is spoken: a line that cannot be played is read by the phone's voice, and if that is silent too, the
 * line's [Utterance.backup] recording is used.
 */
class SpeechQueue(
    private val scope: CoroutineScope,
    private val output: SpeechOutput,
    private val clock: () -> Long,
) {
    private class Line(val what: Utterance, val at: Long, val asked: Boolean)

    private val waiting = ArrayDeque<Line>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var current: Job? = null
    private var linger: Job? = null
    private val _speaking = MutableStateFlow<Utterance?>(null)

    /** The line being spoken right now, for the on-screen subtitle. */
    val speaking: StateFlow<Utterance?> = _speaking

    /** No guidance is spoken; the line that is running stops. Samples the owner asks for are still played. */
    var muted: Boolean = false
        set(on) {
            field = on
            if (on) stopTalking()
        }

    init {
        scope.launch { for (x in wake) speakAll() }
    }

    fun say(u: Utterance) {
        if (muted) return
        synchronized(waiting) {
            // The newest guidance matters most.
            while (waiting.size >= MAX_WAITING) waiting.removeFirst()
            waiting += Line(u, clock(), asked = false)
        }
        wake.trySend(Unit)
    }

    /** A voice sample: at once, in place of whatever is being said. */
    fun sample(u: Utterance) {
        stopTalking()
        synchronized(waiting) { waiting += Line(u, clock(), asked = true) }
        wake.trySend(Unit)
    }

    fun stopTalking() {
        synchronized(waiting) { waiting.clear() }
        current?.cancel()
    }

    private fun next(): Line? = synchronized(waiting) {
        while (true) {
            val line = waiting.removeFirstOrNull() ?: return null
            // "Turn left now" half a street too late is worse than nothing.
            if (line.asked || (!muted && clock() - line.at <= STALE_MS)) return line
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    private suspend fun speakAll() {
        var line = next() ?: return
        try {
            quietly { output.hold(true) }
            while (true) {
                val job = scope.launch { withTimeoutOrNull(LONGEST_LINE_MS) { speak(line.what) } }
                current = job
                linger?.cancel()
                _speaking.value = line.what
                job.join()
                clearSubtitle(line.what)
                line = next() ?: break
            }
        } finally {
            current = null
            quietly { output.hold(false) }
        }
    }

    private suspend fun speak(u: Utterance) {
        u.clip?.let { if (attempt { output.play(it) }) return }
        if (u.text.isNotBlank() && attempt { output.speak(u.text) }) return
        u.backup?.let { attempt { output.play(it) } }
    }

    private suspend fun attempt(what: suspend () -> Boolean): Boolean = try {
        what()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private inline fun quietly(what: () -> Unit) { try { what() } catch (_: Exception) { } }

    /** The words stay readable for a moment; the next line does not wait for that. */
    private fun clearSubtitle(u: Utterance) {
        linger = scope.launch {
            delay(SUBTITLE_LINGER_MS)
            if (_speaking.value === u) _speaking.value = null
        }
    }

    companion object {
        const val MAX_WAITING = 4
        const val STALE_MS = 8_000L
        const val LONGEST_LINE_MS = 20_000L
        const val SUBTITLE_LINGER_MS = 1_500L
    }
}
