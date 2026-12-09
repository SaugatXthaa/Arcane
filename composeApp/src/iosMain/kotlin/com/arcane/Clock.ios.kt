package com.arcane.data.providers

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

@OptIn(ExperimentalForeignApi::class)
actual fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
