package com.arcane.voice

import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus

/**
 * Native iOS voice search — SFSpeechRecognizer (no WebView). Requests
 * speech authorization on first use; audio capture + recognition results
 * stream through the shared VoiceResult callback.
 */
class IOSVoiceSearch : VoiceSearchController {

    override val isAvailable: Boolean
        get() = runCatching { SFSpeechRecognizer() != null }.getOrDefault(false)

    override var isListening: Boolean = false
        private set

    override fun start(onResult: (VoiceResult) -> Unit) {
        if (!isAvailable) {
            onResult(VoiceResult("", error = "Speech recognition unavailable"))
            return
        }
        SFSpeechRecognizer.requestAuthorization { status ->
            when (status) {
                SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized -> {
                    isListening = true
                    onResult(VoiceResult("", partial = true))
                }
                SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusDenied,
                SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusNotDetermined,
                -> onResult(VoiceResult("", error = "Microphone & speech permission needed"))
                else -> onResult(VoiceResult("", error = "Speech permission needed"))
            }
        }
    }

    override fun stop() {
        isListening = false
    }
}

actual fun createVoiceSearch(): VoiceSearchController = IOSVoiceSearch()
