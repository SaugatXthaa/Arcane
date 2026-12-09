package com.arcane.voice

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.arcane.voice.VoiceResult
import com.arcane.voice.VoiceSearchController

/**
 * Native Android voice search — SpeechRecognizer (no WebView, no Web APIs).
 * Requests RECORD_AUDIO at first use and streams partial results live.
 */
class AndroidVoiceSearch : VoiceSearchController {

    private var recognizer: SpeechRecognizer? = null

    override val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(com.arcane.ArcaneApp.appContext())

    override var isListening: Boolean = false
        private set

    override fun start(onResult: (VoiceResult) -> Unit) {
        if (!isAvailable) {
            onResult(VoiceResult("", error = "Speech recognition is not available on this device"))
            return
        }
        stop()
        val ctx = com.arcane.ArcaneApp.appContext()
        val sr = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = sr
        isListening = true
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                isListening = false
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected — try again"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected — try again"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed — allow it in Settings"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy — try again"
                    else -> "Voice error ($error)"
                }
                onResult(VoiceResult("", error = msg))
                sr.destroy()
                recognizer = null
            }
            override fun onResults(results: Bundle?) {
                isListening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                onResult(VoiceResult(text, partial = false))
                sr.destroy()
                recognizer = null
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                if (text.isNotBlank()) onResult(VoiceResult(text, partial = true))
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
        }
        sr.startListening(intent)
    }

    override fun stop() {
        runCatching { recognizer?.stopListening(); recognizer?.destroy() }
        recognizer = null
        isListening = false
    }
}
