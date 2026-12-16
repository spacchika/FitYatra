package com.fityatra.app.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Speaks with the phone's text-to-speech engine and listens with its speech recognizer.
 * Everything runs on the main thread; callbacks arrive there too. Speech recognition may use
 * the network depending on the device's recognizer.
 */
class VoiceIO(context: Context) {
    enum class State { IDLE, SPEAKING, LISTENING }

    private val main = Handler(Looper.getMainLooper())
    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pending = ArrayDeque<Pair<String, () -> Unit>>()
    private var onDone: (() -> Unit)? = null
    private var recognizer: SpeechRecognizer? = null

    var onState: (State) -> Unit = {}
    /** Live partial transcript while listening. */
    var onPartial: (String) -> Unit = {}
    /** Microphone level 0..1 while listening, for the orb animation. */
    var onLevel: (Float) -> Unit = {}

    val canListen: Boolean get() = SpeechRecognizer.isRecognitionAvailable(app)

    init {
        tts = TextToSpeech(app) { status ->
            main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale.getDefault().takeIf { tts?.isLanguageAvailable(it) ?: -1 >= TextToSpeech.LANG_AVAILABLE } ?: Locale.US
                    tts?.setSpeechRate(1.05f)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { main.post { finishSpeaking() } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { main.post { finishSpeaking() } }
                    })
                }
                // Flush anything queued while the engine started.
                val queued = pending.toList(); pending.clear()
                queued.forEach { (t, d) -> speak(t, d) }
            }
        }
    }

    /** Speaks [text], then calls [done]. If speech is unavailable, [done] is called right away. */
    fun speak(text: String, done: () -> Unit = {}) {
        stopListening()
        val engine = tts
        if (engine == null) { done(); return }
        if (!ttsReady) { pending += text to done; return }
        onDone = done
        onState(State.SPEAKING)
        val r = engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), UUID.randomUUID().toString())
        if (r != TextToSpeech.SUCCESS) finishSpeaking()
    }

    private fun finishSpeaking() {
        val d = onDone
        onDone = null
        onState(State.IDLE)
        d?.invoke()
    }

    fun stopSpeaking() {
        pending.clear()
        onDone = null
        tts?.stop()
        onState(State.IDLE)
    }

    /** Listens for one utterance. [result] gets the best transcript, or null if nothing was heard. */
    fun listen(result: (String?) -> Unit) {
        if (!canListen) { result(null); return }
        stopSpeaking()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(app).also { recognizer = it }
        var delivered = false
        fun deliver(text: String?) {
            if (delivered) return
            delivered = true
            onLevel(0f)
            onState(State.IDLE)
            result(text)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { onState(State.LISTENING) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { deliver(null) }
            override fun onResults(results: Bundle?) {
                deliver(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
            override fun onPartialResults(partial: Bundle?) {
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        onState(State.LISTENING)
        r.startListening(intent)
    }

    fun stopListening() {
        recognizer?.cancel()
        onLevel(0f)
    }

    fun release() {
        stopSpeaking()
        recognizer?.destroy(); recognizer = null
        tts?.shutdown(); tts = null
    }
}
