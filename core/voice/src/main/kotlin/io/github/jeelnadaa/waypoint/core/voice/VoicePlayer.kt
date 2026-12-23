package io.github.jeelnadaa.waypoint.core.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Speaks on the navigation audio stream. Music is ducked while the voice speaks (transient focus, may duck) and
 * restored right after. Recorded clips play with MediaPlayer; other text is spoken by the phone's TextToSpeech.
 */
class VoicePlayer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val output = PhoneOutput(context.applicationContext)
    private val queue = SpeechQueue(scope, output, SystemClock::elapsedRealtime)

    val speaking: StateFlow<Utterance?> = queue.speaking

    /** False once the phone turned out to have no voice of its own; null until it was needed. */
    val phoneCanSpeak: StateFlow<Boolean?> = output.canSpeak
    var muted: Boolean by queue::muted

    fun say(u: Utterance) = queue.say(u)

    /** A voice sample the owner asked for: heard at once, also while guidance is muted. */
    fun sample(u: Utterance) = queue.sample(u)
}

private class PhoneOutput(private val app: Context) : SpeechOutput {
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { }
        .build()
    private var tts: TextToSpeech? = null
    private var ttsFailedAt: Long? = null
    val canSpeak = MutableStateFlow<Boolean?>(null)

    override fun hold(on: Boolean) {
        if (on) audio.requestAudioFocus(focus) else audio.abandonAudioFocusRequest(focus)
    }

    override suspend fun play(clip: String): Boolean {
        val player = MediaPlayer()
        try {
            if (clip.startsWith("/")) {
                player.setDataSource(clip) // downloaded pack
            } else {
                app.assets.openFd(clip).use { fd -> player.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
            }
            player.setAudioAttributes(attributes)
            player.prepare()
            // A player that never reports its end must not hold up the lines after it.
            return withTimeoutOrNull(player.duration.coerceAtLeast(0) + SLACK_MS) {
                suspendCancellableCoroutine { cont ->
                    player.setOnCompletionListener { if (cont.isActive) cont.resume(true) }
                    player.setOnErrorListener { _, what, extra ->
                        Log.w(TAG, "Recording stopped: $what/$extra")
                        if (cont.isActive) cont.resume(false)
                        true
                    }
                    player.start()
                }
            } ?: true.also { Log.w(TAG, "Recording did not report its end") }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Recording not played: ${e.message}")
            return false
        } finally {
            player.release()
        }
    }

    private suspend fun speakOnce(text: String): Boolean {
        val engine = engine() ?: return false
        val started = CompletableDeferred<Boolean>()
        val done = CompletableDeferred<Boolean>()
        val id = "wp-${System.nanoTime()}"
        fun end(ok: Boolean) { started.complete(ok); done.complete(ok) }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { if (utteranceId == id) started.complete(true) }
            override fun onDone(utteranceId: String?) { if (utteranceId == id) end(true) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId == id) end(true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { if (utteranceId == id) end(false) }
        })
        try {
            val accepted = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
            if (!accepted || withTimeoutOrNull(TTS_START_MS) { started.await() } != true) {
                Log.w(TAG, "The phone's voice did not start (accepted: $accepted)")
                giveUp(engine)
                return false
            }
            // A service that Android closes in the middle of a line never reports its end.
            var quiet = 0
            while (withTimeoutOrNull(TTS_CHECK_MS) { done.await() } == null) {
                quiet = if (engine.isSpeaking) 0 else quiet + 1
                if (quiet >= 3) { Log.w(TAG, "The phone's voice was cut off"); giveUp(engine); return true }
            }
            return done.await()
        } finally {
            if (!done.isCompleted) runCatching { engine.stop() }
        }
    }

    /** Android may have closed the speech service meanwhile (an update, little memory): then it is opened once more. */
    override suspend fun speak(text: String): Boolean {
        val wasOpen = tts != null
        if (speakOnce(text)) return true
        if (!wasOpen) return false
        ttsFailedAt = null
        return speakOnce(text)
    }

    /** The speech service, or null when the phone has none. It is asked again after a while, not for every line. */
    private suspend fun engine(): TextToSpeech? {
        tts?.let { return it }
        ttsFailedAt?.let { if (SystemClock.elapsedRealtime() - it < TTS_RETRY_MS) return null }
        val status = CompletableDeferred<Int>()
        val engine = TextToSpeech(app) { status.complete(it) }
        val ok = withTimeoutOrNull(TTS_INIT_MS) { status.await() } == TextToSpeech.SUCCESS
        if (!ok) {
            Log.w(TAG, "The phone has no voice to speak with")
            giveUp(engine)
            return null
        }
        engine.setAudioAttributes(attributes)
        // The sentences are English; a phone set to another language must not read them with that language's sounds.
        val mine = Locale.getDefault()
        val wanted = listOfNotNull(mine.takeIf { it.language == "en" }, Locale.forLanguageTag("en-IN"), Locale.US)
        wanted.firstOrNull { engine.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
        tts = engine
        ttsFailedAt = null
        canSpeak.value = true
        return engine
    }

    private fun giveUp(engine: TextToSpeech) {
        runCatching { engine.shutdown() }
        tts = null
        ttsFailedAt = SystemClock.elapsedRealtime()
        canSpeak.value = false
    }

    private companion object {
        const val TAG = "VoicePlayer"
        const val SLACK_MS = 2_000L
        const val TTS_INIT_MS = 6_000L
        const val TTS_START_MS = 5_000L
        const val TTS_CHECK_MS = 400L
        const val TTS_RETRY_MS = 60_000L
    }
}
