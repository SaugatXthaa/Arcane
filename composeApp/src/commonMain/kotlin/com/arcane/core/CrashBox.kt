package com.arcane.core

/* In-app crash black box — the device-only iOS crash discriminator.
 *
 * Pattern ported verbatim from Scriptura (the proven same-language app that
 * fixed this exact "crashes on open" class on SideStore-installed devices).
 *
 * The iOS app can die on the user's device while the CI simulator survives on
 * the same code. Death classes that leave NO Kotlin exception and NO ObjC
 * NSException — POSIX signal faults (Metal/Skia, std::terminate), jetsam, and
 * external kills (broken re-sign page enforcement, watchdog, expired
 * profile) — need a persistent black box to discriminate:
 *
 *   - Uncaught Kotlin exceptions -> "ar_crash_kotlin" (hook below)
 *   - 4 Hz heartbeat "t=<ms> avail=<jetsam headroom>MB" -> "ar_hb"
 *   - Lifecycle stage ("boot"/"boot-ui"/"compose"/"active"/"ui-ready") -> "ar_stage"
 *   - Stage timeline "boot@+12ms boot-ui@+38ms ..." -> "ar_hist"
 *
 * [collect] assembles the verdict the NEXT launch shows in a dialog: a
 * captured exception + heartbeat, or — when the run died in the foreground
 * with no trace — the external-kill report with the numbers that discriminate
 * a broken re-sign (1-3 s uptime, healthy memory) from a jetsam kill
 * (shrinking headroom) from an expired profile.
 *
 * Android is unaffected: the actual is a no-op (null report, ever). */
expect object CrashBox {
    /** Installs platform crash capture. Call once before any UI is created. */
    fun install()

    /** Marks a startup stage (boot/compose/ui-ready/...) for forensics. */
    fun markStage(stage: String)

    /** Report text from the previous run, or null when nothing to report. */
    fun collect(): String?

    /** Clears the stored report (called when the user dismisses it). */
    fun clear()
}
