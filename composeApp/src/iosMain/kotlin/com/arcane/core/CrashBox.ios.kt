package com.arcane.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook
import kotlin.time.TimeSource

@OptIn(ExperimentalForeignApi::class)
private fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

/* iOS crash black box backed by NSUserDefaults (survives process death when
 * synchronized before the abort). This is the Kotlin-only variant used by the
 * framework-free single-binary ARCANE executable (the pure-Kotlin
 * UIApplicationMain entry in AppLauncher.kt): it captures uncaught Kotlin
 * exceptions, lifecycle stages with a relative timeline, and a 4 Hz
 * heartbeat with jetsam headroom. collect() assembles the forensic verdict. */

private const val KEY_CRASH_KOTLIN = "ar_crash_kotlin"
private const val KEY_HB = "ar_hb"
private const val KEY_HB_PREV = "ar_hb_prev"
private const val KEY_STAGE = "ar_stage"
private const val KEY_PREV_STAGE = "ar_prev_stage"
private const val KEY_HIST = "ar_hist"
private const val KEY_HIST_PREV = "ar_hist_prev"
private const val KEY_T0 = "ar_t0"

/* Stages written by the entry point and App(): "boot" (process started),
 * "boot-ui" (UIApplicationMain delegate launched), "compose" (first
 * composition runs), "ui-ready" (after the first rendered frame),
 * "active"/"suspended" (lifecycle). A leftover foreground stage with no
 * crash keys means the process died without leaving an app-level trace. */
private val FOREGROUND_STAGES = setOf(
    "boot", "boot-ui", "compose", "active", "ui-ready",
)

/* A silent foreground death (SIGKILL class — no exception, no signal) is
 * ROUTINE: the user swiped the app away, or iOS reclaimed memory. Only an
 * EARLY silent death is diagnostic (signature page-hash enforcement /
 * launch failure): the session must have been alive shorter than this to
 * earn the full forensic banner. */
private const val EARLY_DEATH_MS = 15_000L

@OptIn(ExperimentalNativeApi::class)
actual object CrashBox {

    /* Fallback time base for the stage timeline when the entry point's t0 is
     * missing — captures this object's load time, so relative deltas between
     * stages stay meaningful. */
    private val fallbackMark = TimeSource.Monotonic.markNow()

    actual fun install() {
        /* Uncaught Kotlin exceptions print and abort the process; this hook is
         * the only chance to persist the stack before death. It runs instead
         * of the default termination path, so persist FIRST, synchronously. */
        try {
            setUnhandledExceptionHook { t ->
                val text = buildString {
                    append("Uncaught Kotlin exception: ")
                    append(t::class.simpleName ?: "Throwable")
                    append("\nmessage: ")
                    append(t.message ?: "(none)")
                    append("\n")
                    append(t.stackTraceToString())
                }
                runCatching {
                    NSUserDefaults.standardUserDefaults.setObject(text, KEY_CRASH_KOTLIN)
                    NSUserDefaults.standardUserDefaults.synchronize()
                }
            }
        } catch (_: Throwable) {
            // hook unsupported on this runtime — nothing else to do here
        }
    }

    actual fun markStage(stage: String) {
        runCatching {
            val d = NSUserDefaults.standardUserDefaults
            d.setObject(stage, KEY_STAGE)
            appendStageHistory(d, stage)
            d.synchronize()
        }
    }

    /* Stage timeline — "boot@+12ms boot-ui@+38ms ...". Written by the entry
     * point and App() into one shared key so the report shows the exact
     * sequence and spacing of the dying run's startup steps. */
    private fun appendStageHistory(d: NSUserDefaults, stage: String) {
        val t0 = d.doubleForKey(KEY_T0)
        val atMs = if (t0 > 0) {
            nowMillis() - t0.toLong()
        } else {
            fallbackMark.elapsedNow().inWholeMilliseconds
        }
        val cur = d.stringForKey(KEY_HIST)
        val parts = cur?.split(" ")?.filter { it.isNotBlank() }?.toMutableList() ?: mutableListOf()
        parts.add("${stage}@+${atMs}ms")
        while (parts.size > 32) parts.removeAt(0)
        d.setObject(parts.joinToString(" "), KEY_HIST)
    }

    actual fun collect(): String? = runCatching {
        val d = NSUserDefaults.standardUserDefaults
        val kt = d.stringForKey(KEY_CRASH_KOTLIN)
        val hb = d.stringForKey(KEY_HB_PREV) ?: d.stringForKey(KEY_HB)
        val prevStage = d.stringForKey(KEY_PREV_STAGE)
        val hist = d.stringForKey(KEY_HIST_PREV) ?: d.stringForKey(KEY_HIST)
        val ver = d.stringForKey("ar_ver") ?: "?"

        if (kt != null) {
            return@runCatching buildString {
                append("CRASH REPORT — captured from the previous run\n")
                append("(app v$ver — the exception below killed the app)\n")
                append("──────────────────────────────\n")
                if (hb != null) append("Last heartbeat: ").append(hb).append("\n")
                if (hist != null) append("Stage timeline: ").append(hist).append("\n")
                append(kt)
            }
        }
        /* No exception captured: the previous process was SIGKILLed from
         * outside (uncatchable by design). Only an EARLY death is
         * diagnostic — later kills are the user swiping away or the OS
         * reclaiming memory, which is routine and must stay quiet. */
        if (prevStage != null && prevStage in FOREGROUND_STAGES) {
            val uptimeMs = parseHeartbeatUptimeMs(hb)
            if (uptimeMs != null && uptimeMs >= EARLY_DEATH_MS) return@runCatching null

            /* Jetsam headroom at the last-alive instant — the heartbeat
             * record carries "avail=NNNMB". With GBs of headroom a memory
             * kill is impossible; that single line rules jetsam in or out. */
            val availMb = hb?.let { Regex("avail=(\\d+)MB").find(it)?.groupValues?.get(1)?.toLongOrNull() }
            val memoryVerdict = when {
                availMb == null -> "unknown (heartbeat carries no memory figure)"
                availMb >= 800 ->
                    "RULED OUT — the system still had ${availMb}MB of jetsam headroom at the last-alive instant. This is NOT a memory kill."
                availMb >= 200 ->
                    "unclear — ${availMb}MB headroom at last alive; a jetsam kill is possible but not typical."
                else ->
                    "LIKELY — only ${availMb}MB of jetsam headroom was left; iOS kills apps that allocate into a full device."
            }

            val prov = runCatching { readProvisionInfo() }.getOrNull()

            return@runCatching buildString {
                append("NO app-level exception was captured.\n\n")
                append("App version tested: v").append(ver).append("\n\n")
                if (hist != null) append("Stage timeline of the killed run:\n").append(hist).append("\n\n")
                if (hb != null) append("Last heartbeat: ").append(hb).append("\n")
                append("Memory verdict: ").append(memoryVerdict).append("\n\n")
                if (uptimeMs != null) {
                    append("The previous run was killed externally while the app was")
                    append(" in the foreground, ").append(formatUptime(uptimeMs))
                    append(" after launch (last stage: ").append(prevStage).append(").\n\n")
                } else {
                    append("The previous run was killed externally while the app was")
                    append(" in the foreground (last stage: ").append(prevStage).append(").")
                    append("\nIt died before the first heartbeat tick.\n\n")
                }
                if (prov != null) {
                    append("Provisioning profile: ").append(prov).append("\n\n")
                }
                append("WHY IT DIES — CONFIRMED BY THE AIRPLANE-MODE EXPERIMENT:\n")
                append("If this app ran FINE with Airplane Mode on and got killed\n")
                append("only after reconnecting to the internet, the cause is\n")
                append("settled: iOS validates the app's code-signing certificate\n")
                append("ONLINE right after launch. A certificate that Apple's\n")
                append("servers reject (revoked, blocked, or a shared/bought cert\n")
                append("on Apple's ban list) survives offline and is SIGKILLed the\n")
                append("moment the device is online — NO app change can prevent\n")
                append("this kernel-level kill.\n\n")
                append("THE FIX (sign with a certificate Apple accepts):\n")
                append("1. Your own FREE Apple ID — never a shared/bought cert.\n")
                append("   Connect the iPhone to a PC and run xtool\n")
                append("   (https://github.com/xtool-org/xtool):\n")
                append("   ./iosApp/install-with-xtool.sh ARCANE-<version>-kt.ipa\n")
                append("   xtool signs with YOUR Apple ID. AltStore or SideStore\n")
                append("   with your own Apple ID work the same way.\n")
                append("2. Re-install a FRESH profile build if the profile expired.\n\n")
                append("Definitive evidence: Settings > Privacy & Security >\n")
                append("Analytics & Improvements > Analytics Data — open the newest\n")
                append("Arcane-...ips file and share its TERMINATION REASON line\n")
                append("(\"CODESIGNING\" -> signature; \"jetsam/per-process-limit\" ->\n")
                append("memory; \"profile expired\" -> re-install).\n")
            }
        }
        null
    }.getOrNull()

    actual fun clear() {
        runCatching {
            val d = NSUserDefaults.standardUserDefaults
            d.removeObjectForKey(KEY_CRASH_KOTLIN)
            d.removeObjectForKey(KEY_HB)
            d.removeObjectForKey(KEY_HB_PREV)
            d.removeObjectForKey(KEY_HIST)
            d.removeObjectForKey(KEY_HIST_PREV)
            d.setObject("suspended", KEY_PREV_STAGE) // consumed — no repeat banner
            d.synchronize()
        }
    }
}

/* Provisioning-profile facts straight from the installed
 * embedded.mobileprovision — an expired profile is visible directly. The
 * .mobileprovision file is CMS-wrapped but contains the plist as plain ASCII,
 * so a string scan for the profile name and expiration date is reliable.
 * Read via posix fopen/fread — deterministic on every K/N runtime. */
@OptIn(ExperimentalForeignApi::class)
private fun readProvisionInfo(): String? = runCatching {
    val path = NSBundle.mainBundle.bundlePath + "/embedded.mobileprovision"
    val text = readSmallFile(path) ?: return null
    val name = Regex("<key>Name</key>\\s*<string>([^<]+)</string>").find(text)?.groupValues?.get(1)
    val expiration = Regex("<key>ExpirationDate</key>\\s*<date>([^<]+)</date>").find(text)?.groupValues?.get(1)
    val created = Regex("<key>CreationDate</key>\\s*<date>([^<]+)</date>").find(text)?.groupValues?.get(1)
    buildString {
        append(name ?: "(unnamed)")
        append(" | created: ").append(created ?: "?")
        append(" | expires: ").append(expiration ?: "?")
    }
}.getOrNull()

@OptIn(ExperimentalForeignApi::class)
private fun readSmallFile(path: String): String? = runCatching {
    val f = platform.posix.fopen(path, "rb") ?: return@runCatching null
    try {
        platform.posix.fseek(f, 0, platform.posix.SEEK_END)
        val size = platform.posix.ftell(f).toInt()
        if (size <= 0 || size > 2_000_000) return@runCatching null
        platform.posix.fseek(f, 0, platform.posix.SEEK_SET)
        val buf = ByteArray(size)
        val read = buf.usePinned { pinned ->
            platform.posix.fread(pinned.addressOf(0), 1u, size.toULong(), f).toInt()
        }
        if (read <= 0) return@runCatching null
        buf.decodeToString(0, read)
    } finally {
        platform.posix.fclose(f)
    }
}.getOrNull()

/* Heartbeat uptime parser across formats:
 *   "t=41231000ms avail=64MB stage=..." — session uptime in ms
 *   "t=41231ms stage=..."               — session uptime in ms
 * Bare numbers are milliseconds. */
private fun parseHeartbeatUptimeMs(hb: String?): Long? {
    if (hb == null) return null
    val m = Regex("""t=(\d+)(ms|s)?""").find(hb) ?: return null
    val n = m.groupValues[1].toLongOrNull() ?: return null
    return when (m.groupValues[2]) {
        "ms" -> n
        "s" -> n * 1000
        else -> n
    }
}

private fun formatUptime(ms: Long): String =
    if (ms < 10_000) {
        "$ms ms"
    } else {
        val secs = ms / 1000
        val tenth = (ms % 1000) / 100
        "$secs.$tenth s"
    }
