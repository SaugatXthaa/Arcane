package com.arcane.core.net

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.okhttp.OkHttp

actual fun createPlatformHttpClientEngineFactory(): HttpClientEngineFactory<*> = OkHttp
