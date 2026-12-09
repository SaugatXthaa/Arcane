package com.arcane.voice

actual fun createVoiceSearch(): VoiceSearchController = AndroidVoiceSearch()
