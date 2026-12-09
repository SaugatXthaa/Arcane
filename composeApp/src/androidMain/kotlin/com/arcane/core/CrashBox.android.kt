package com.arcane.core

/* Android actual — no-op. Android crashes surface through the standard
 * logcat/ANR channels; the black box exists for the iOS SideStore/ESign
 * signing-and-kill class of deaths that Android cannot have. */
actual object CrashBox {
    actual fun install() {}
    actual fun markStage(stage: String) {}
    actual fun collect(): String? = null
    actual fun clear() {}
}
