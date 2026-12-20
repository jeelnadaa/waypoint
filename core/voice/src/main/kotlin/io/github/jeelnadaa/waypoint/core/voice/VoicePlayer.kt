package io.github.jeelnadaa.waypoint.core.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Plays utterances one after another on the navigation audio stream. Music is ducked while the
 * voice speaks (transient focus, may duck) and restored right after. Recorded clips play with
 * MediaPlayer; fallback text is spoken by the phone's TextToSpeech.
 */
class VoicePlayer(context: Context) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { }
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Channel<Utterance>(capacity = 8)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val _speaking = MutableStateFlow<Utterance?>(null)

    /** The line being spoken right now, for the on-screen subtitle. */
    val speaking: StateFlow<Utterance?> = _speaking

    var muted: Boolean = false

    init {
        scope.launch {
            for (u in queue) {
                if (muted) continue
                _speaking.value = u
                audio.requestAudioFocus(focus)
                runCatching { val clip = u.clip; if (clip != null) playClip(clip) else speak(u.text) }
                audio.abandonAudioFocusRequest(focus)
                kotlinx.coroutines.delay(SUBTITLE_LINGER_MS)
                if (_speaking.value == u) _speaking.value = null
            }
        }
    }

    fun say(u: Utterance) {
        // Drop stale lines if the queue is full: the newest guidance matters most.
        if (queue.trySend(u).isFailure) {
            queue.tryReceive()
            queue.trySend(u)
        }
    }

    private suspend fun playClip(path: String) = suspendCancellableCoroutine { cont ->
        val player = MediaPlayer()
        cont.invokeOnCancellation { runCatching { player.release() } }
        try {
            if (path.startsWith("/")) {
                player.setDataSource(path) // downloaded pack
            } else {
                app.assets.openFd(path).use { fd -> player.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
            }
            player.setAudioAttributes(attributes)
            player.setOnCompletionListener { it.release(); if (cont.isActive) cont.resume(Unit) }
            player.setOnErrorListener { mp, _, _ -> mp.release(); if (cont.isActive) cont.resume(Unit); true }
            player.prepare()
            player.start()
        } catch (e: Exception) {
            player.release()
            if (cont.isActive) cont.resume(Unit)
        }
    }

    private suspend fun speak(text: String) {
        val engine = tts ?: initTts() ?: return
        suspendCancellableCoroutine { cont ->
            val id = "wp-${System.nanoTime()}"
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
            })
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        }
    }

    private suspend fun initTts(): TextToSpeech? = suspendCancellableCoroutine { cont ->
        var created: TextToSpeech? = null
        created = TextToSpeech(app) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                created?.setAudioAttributes(attributes)
                created?.language = Locale.getDefault()
                tts = created
            }
            if (cont.isActive) cont.resume(if (ttsReady) created else null)
        }
    }

    fun release() {
        queue.close()
        tts?.shutdown()
        tts = null
    }

    private companion object {
        const val SUBTITLE_LINGER_MS = 1_500L
    }
}
