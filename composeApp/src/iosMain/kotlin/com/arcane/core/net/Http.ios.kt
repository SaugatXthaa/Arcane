package com.arcane.core.net

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin

actual fun createPlatformHttpClientEngineFactory(): HttpClientEngineFactory<*> = Darwin
