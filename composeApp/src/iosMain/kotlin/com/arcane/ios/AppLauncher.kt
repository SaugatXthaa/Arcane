@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.arcane.ios

import com.arcane.core.CrashBox
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCValues
import kotlinx.cinterop.value
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSStringFromClass
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDelegateProtocol
import platform.UIKit.UIApplicationDelegateProtocolMeta
import platform.UIKit.UIApplicationMain
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIResponder
import platform.UIKit.UIResponderMeta
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.TASK_VM_INFO_COUNT
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import kotlin.native.concurrent.Worker
import kotlin.time.TimeSource
import platform.posix.usleep

/* Pure Kotlin/Native iOS entry — drives the FRAMEWORK-FREE single-binary IPA
 * (ARCANE-<version>-kt.ipa).
 *
 * WHY THIS ENTRY EXISTS — ported from Scriptura, the same-language app that
 * fixed the identical "crashes on open" class on SideStore/ESign devices:
 *
 * The previous shape compiled a framework-embedding shell; that embedded
 * ComposeApp.framework is exactly what on-device re-signing tools corrupt: a
 * broken page hash passes launch validation and the process is SIGKILLed when
 * a later code page first executes. This entry removes the shell AND the
 * framework from the picture: Gradle links the whole app (Kotlin + Compose +
 * Skia) into ONE Mach-O executable via linkReleaseExecutableIosArm64, and the
 * IPA carries that single binary plus resources — there is no embedded
 * framework for a signing tool to break. No Swift compiler, no Xcode.
 *
 * CRITICAL REGISTRATION PATTERN (the launch-crash fix itself):
 * the AppDelegate MUST extend UIResponder with a companion implementing
 * UIResponderMeta + UIApplicationDelegateProtocolMeta and an
 * @ObjCObjectBase.OverrideInit constructor, and UIApplicationMain must
 * receive the class DIRECTLY via NSStringFromClass(ArcaneAppDelegate).
 * The previous code's `ArcaneAppDelegate::class as ObjCClass` KClass cast is
 * not a supported bridge — at runtime it either throws before anything
 * renders or hands UIApplicationMain a name the ObjC runtime cannot resolve,
 * which is the instant black-screen death seen on the user's device. The
 * direct class-reference pattern below is the JetBrains skiko/KotlinConf
 * UIKit sample pattern, proven on-device by Scriptura through the same
 * SideStore install flow.
 *
 * The UIKit bootstrap uses the classic UIApplicationMain lifecycle with the
 * delegate class name, plus the crash black box (stage markers, 4 Hz
 * heartbeat with jetsam headroom, previous-run verdict rotation). */

/* Strong process-lifetime reference. UIApplication.delegate is
 * unsafe_unretained and the window must outlive didFinishLaunching, so the
 * window is retained by the delegate's UIApplicationDelegateProtocol window
 * property AND by the Kotlin delegate singleton UIApplicationMain creates.
 * The heartbeat worker is started EXPLICITLY from main() only AFTER the
 * forensic rotation below — so its first tick can never overwrite the
 * previous run's last heartbeat before it is rotated into ar_hb_prev. */
private var heartbeatWorker: Worker? = null

/* Jetsam headroom — the same figure os_proc_available_memory() reports.
 * task_vm_info.limit_bytes_remaining is the canonical source (the proven
 * JetBrains/keyguard pattern — every symbol lives in platform.darwin).
 * Returns null when the call fails (simulators often have no limit). */
@OptIn(ExperimentalForeignApi::class)
private fun jetsamHeadroomMb(): Long? = memScoped {
    runCatching {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = TASK_VM_INFO_COUNT
        val result = task_info(
            mach_task_self_,
            TASK_VM_INFO.toUInt(),
            info.ptr.reinterpret(),
            count.ptr,
        )
        val remaining = info.limit_bytes_remaining.toLong()
        remaining.takeIf { result == KERN_SUCCESS && it > 0L }
            ?.let { it / (1024 * 1024) }
    }.getOrNull()
}

private fun startHeartbeat() {
    heartbeatWorker = Worker.start().apply {
        executeAfter(0L) {
            /* Session uptime from kotlin.time.TimeSource.Monotonic — NOT
             * NSProcessInfo.systemUptime, which measures since the PHONE
             * booted and made every forensic verdict unreadable. */
            val startMark = TimeSource.Monotonic.markNow()
            while (true) {
                try {
                    val tMs = startMark.elapsedNow().inWholeMilliseconds
                    // mirror the live stage (written by this entry or App())
                    // into the heartbeat record
                    val stage = NSUserDefaults.standardUserDefaults.stringForKey("ar_stage") ?: "boot"
                    val avail = jetsamHeadroomMb()
                    val record = if (avail != null) {
                        "t=${tMs}ms avail=${avail}MB stage=$stage"
                    } else {
                        "t=${tMs}ms stage=$stage"
                    }
                    NSUserDefaults.standardUserDefaults.setObject(record, "ar_hb")
                    NSUserDefaults.standardUserDefaults.synchronize()
                } catch (_: Throwable) {
                    // never let the heartbeat kill the app
                }
                // 4 Hz: a 1 s kill window is sampled 4x, so the verdict shows
                // the last-alive instant.
                usleep(250_000u)
            }
        }
    }
}

fun main() {
    // Crash black box FIRST — before anything can throw.
    CrashBox.install()

    val d = NSUserDefaults.standardUserDefaults
    // Rotate the previous run's forensic evidence BEFORE this run's heartbeat
    // starts: stage -> ar_prev_stage, last heartbeat -> ar_hb_prev, stage
    // timeline -> ar_hist_prev. collect() reads the rotated slots, so the
    // verdict always describes the run that actually died — never this run's
    // first ticks.
    d.objectForKey("ar_stage")?.let { prev -> d.setObject(prev, forKey = "ar_prev_stage") }
    d.stringForKey("ar_hb")?.let { prev -> d.setObject(prev, forKey = "ar_hb_prev") }
    d.stringForKey("ar_hist")?.let { prev -> d.setObject(prev, forKey = "ar_hist_prev") }
    d.removeObjectForKey("ar_hist")
    // Time base for the stage timeline — every stage entry is a delta from
    // this instant.
    d.setObject((NSDate().timeIntervalSince1970 * 1000.0).toLong().toDouble(), forKey = "ar_t0")
    // Stamp the build version so every forensic verdict names the exact IPA.
    (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String)
        ?.let { ver -> d.setObject(ver, forKey = "ar_ver") }
    CrashBox.markStage("boot")

    // 4 Hz process-uptime heartbeat with live stage mirror.
    startHeartbeat()

    // Classic UIApplication lifecycle: UIApplicationMain instantiates
    // ArcaneAppDelegate and drives didFinishLaunching / didBecomeActive /
    // didEnterBackground. It never returns. The delegate class is passed
    // DIRECTLY — the proven registration pattern (see file header).
    memScoped {
        val argc = 1
        val argv = arrayOf("Arcane").map { it.cstr.ptr }.toCValues()
        autoreleasepool {
            UIApplicationMain(
                argc,
                argv,
                null,
                NSStringFromClass(ArcaneAppDelegate)
            )
        }
    }
}

class ArcaneAppDelegate : UIResponder, UIApplicationDelegateProtocol {
    companion object : UIResponderMeta(), UIApplicationDelegateProtocolMeta

    @kotlinx.cinterop.ObjCObjectBase.OverrideInit
    constructor() : super()

    /* UIApplicationDelegateProtocol window property — keeps the window alive
     * through the delegate for the whole process lifetime. */
    private var _window: UIWindow? = null
    override fun window() = _window
    override fun setWindow(window: UIWindow?) {
        _window = window
    }

    override fun application(
        application: UIApplication,
        didFinishLaunchingWithOptions: Map<Any?, *>?
    ): Boolean {
        CrashBox.markStage("boot-ui")
        val window = UIWindow(frame = UIScreen.mainScreen.bounds)
        // HostViewController wraps the shared Compose UI and answers the UIKit
        // questions fullscreen depends on: status-bar visibility + orientation
        // (portrait locked while browsing, landscape while the player is
        // fullscreen). The delegate's supportedInterfaceOrientationsFor below
        // returns the same mask — the authoritative app-level answer that made
        // the old requestGeometryUpdate silently fail (empty intersection).
        window.rootViewController = HostViewController(MainViewController())
        window.makeKeyAndVisible()
        this.window = window // strong reference — keeps the window alive
        return true
    }

    /** The app-level orientation answer — without it the fullscreen geometry
     *  request was rejected (the player's fullscreen button did nothing on
     *  device). Must return the same mask HostViewController reports.
     *  (Signature exactly as the K/N binding exposes it: ULong return.) */
    override fun application(
        application: UIApplication,
        supportedInterfaceOrientationsForWindow: UIWindow?,
    ): ULong = com.arcane.ios.currentOrientationMask()

    /* Background-execution bridge for downloads (user ask: downloads must not
     * require the app to stay open). When the app leaves the foreground with
     * downloads in flight, we claim a UIApplication background task — iOS then
     * lets the engine keep running (typically 30 s to ~3 min, and longer when
     * audio plays). When the task expires or the queue drains we hand control
     * back; anything unfinished auto-resumes on the next launch (DownloadManager). */
    private var backgroundTaskId: ULong = 0uL

    private fun downloadsActive(): Boolean =
        runCatching {
            com.arcane.downloads.DownloadManager.items.value.any {
                it.state == "downloading" || it.state == "queued"
            }
        }.getOrDefault(false)

    override fun applicationDidEnterBackground(application: UIApplication) {
        CrashBox.markStage("suspended")
        if (!downloadsActive()) return
        runCatching {
            backgroundTaskId = application.beginBackgroundTaskWithExpirationHandler {
                // expired — end it cleanly (system will suspend the process)
                val id = backgroundTaskId
                if (id != 0uL) {
                    application.endBackgroundTask(id)
                    backgroundTaskId = 0uL
                }
            }
        }
    }

    override fun applicationDidBecomeActive(application: UIApplication) {
        CrashBox.markStage("active")
        runCatching {
            val id = backgroundTaskId
            if (id != 0uL) {
                application.endBackgroundTask(id)
                backgroundTaskId = 0uL
            }
        }
    }
}
