package com.arcane.voice

/**
 * Voice search — native speech recognition on both platforms:
 * Android SpeechRecognizer, iOS SFSpeechRecognizer. Returns recognized text
 * for the search field.
 */
data class VoiceResult(val text: String, val partial: Boolean = false, val error: String? = null)

interface VoiceSearchController {
    val isAvailable: Boolean
    val isListening: Boolean
    fun start(onResult: (VoiceResult) -> Unit)
    fun stop()
}

expect fun createVoiceSearch(): VoiceSearchController
