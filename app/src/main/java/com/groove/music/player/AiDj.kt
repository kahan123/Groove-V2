package com.groove.music.player

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.groove.music.data.remote.ai.GrooveAi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The AI DJ: as each song starts, a short line about it in the phone's own text-to-speech voice,
 * with the music lowered underneath. Lines come from Groove AI using only the songs' details.
 */
@Singleton
class AiDj @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val ai: GrooveAi,
    private val playback: PlaybackController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + com.groove.music.Guard.handler)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var job: Job? = null
    private var waitingLine: String? = null

    fun setEnabled(on: Boolean) {
        if (on) start() else stop()
    }

    init {
        // The host's DJ talks to everyone in the room.
        scope.launch { playback.roomLines.collect { line -> speak(line) } }
    }

    private fun voice() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                val engine = tts ?: return@TextToSpeech
                val ok = engine.setLanguage(Locale("en", "IN"))
                if (ok < 0) engine.setLanguage(Locale.US)
                engine.setSpeechRate(1.03f)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        scope.launch { playback.duck(true) }
                    }
                    override fun onDone(utteranceId: String?) {
                        scope.launch { playback.duck(false) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        scope.launch { playback.duck(false) }
                    }
                })
                waitingLine?.let { waitingLine = null; speak(it) }
            }
        }
    }

    private fun start() {
        if (job != null) return
        voice()
        job = scope.launch {
            var prepared: Pair<String, String>? = null
            var fetching: String? = null
            var spokenFor: String? = null
            playback.playerState
                .map { Triple(it.currentTrack, it.queue.getOrNull(it.currentIndex + 1), it.isPlaying) }
                .distinctUntilChanged { a, b -> a.first?.id == b.first?.id && a.second?.id == b.second?.id && a.third == b.third }
                .collect { (current, next, playing) ->
                    current ?: return@collect
                    // Speak the line written for this song as it starts.
                    val ready = prepared
                    if (playing && ready != null && ready.first == current.id && spokenFor != current.id) {
                        spokenFor = current.id
                        prepared = null
                        speak(ready.second)
                        playback.jam.share(ready.second)
                    }
                    // Write the next song's line while this one plays.
                    if (next != null && prepared?.first != next.id && fetching != next.id) {
                        fetching = next.id
                        launch {
                            runCatching { ai.dj(next, current) }.onSuccess { prepared = next.id to it }
                            if (fetching == next.id) fetching = null
                        }
                    }
                }
        }
    }

    private fun speak(line: String) {
        if (line.isBlank()) return
        if (!ttsReady) {
            waitingLine = line
            return voice()
        }
        val engine = tts ?: return
        engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, "groove-dj-${System.currentTimeMillis()}")
    }

    private fun stop() {
        job?.cancel()
        job = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        playback.duck(false)
    }
}
