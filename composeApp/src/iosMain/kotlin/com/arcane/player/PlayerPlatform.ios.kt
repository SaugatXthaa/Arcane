package com.arcane.player

import com.arcane.playback.AVPlayerEngine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.CoreMotion.CMAcceleration
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue

/**
 * iOS actuals for the ytplayer-spec platform hooks:
 *  · capturePlayerScreenshot — the engine pulls the frame at the player's
 *    current time out of the playing asset (AVAssetImageGenerator), writes a
 *    JPEG to the temp directory and saves it into Photos via the shared
 *    saveToGallery pipeline (Photos add-permission shipped in v3.41).
 *  · otgMotion* — CoreMotion accelerometer tracker for the on-the-go auto
 *    activation (60s of accumulated movement, 1.6 m/s² threshold — the same
 *    constants the :ytplayer MotionDetector uses).
 */
@OptIn(ExperimentalForeignApi::class)
actual fun capturePlayerScreenshot(engine: PlayerEngine): Boolean = runCatching {
    val av = engine as? AVPlayerEngine ?: return false
    val path = av.captureFrameToFile() ?: return false
    saveToGallery("ARCANE screenshot", path, isVideo = false)
}.getOrDefault(false)

private object OtgMotionIos {
    val manager = CMMotionManager()
    var onTrigger: (() -> Unit)? = null
    var motionSeconds = 0.0
    var lastSampleAt = 0L
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
}

@OptIn(ExperimentalForeignApi::class)
actual fun otgMotionStart(onTrigger: () -> Unit) {
    if (OtgMotionIos.manager.isAccelerometerActive()) {
        OtgMotionIos.onTrigger = onTrigger
        return
    }
    if (!OtgMotionIos.manager.isAccelerometerAvailable()) return
    OtgMotionIos.onTrigger = onTrigger
    OtgMotionIos.motionSeconds = 0.0
    OtgMotionIos.lastSampleAt = 0L
    OtgMotionIos.manager.accelerometerUpdateInterval = 0.1
    val queue = NSOperationQueue()
    OtgMotionIos.manager.startAccelerometerUpdatesToQueue(queue) { data, _ ->
        val accel = data ?: return@startAccelerometerUpdatesToQueue
        OtgMotionIos.scope.launch {
            val now = com.arcane.core.store.nowMs()
            val last = OtgMotionIos.lastSampleAt
            OtgMotionIos.lastSampleAt = now
            if (last == 0L) return@launch
            val dt = (now - last) / 1000.0
            if (dt <= 0.0 || dt > 1.0) return@launch
            val deviation = accel.acceleration.useContents {
                kotlin.math.abs(kotlin.math.sqrt(x * x + y * y + z * z) - 1.0)
            }
            if (deviation > 1.6) {
                OtgMotionIos.motionSeconds += dt
                if (OtgMotionIos.motionSeconds >= 60.0) {
                    OtgMotionIos.motionSeconds = 0.0
                    OtgMotionIos.onTrigger?.invoke()
                }
            }
        }
    }
}

actual fun otgMotionStop() {
    if (OtgMotionIos.manager.isAccelerometerActive()) {
        OtgMotionIos.manager.stopAccelerometerUpdates()
    }
    OtgMotionIos.onTrigger = null
    OtgMotionIos.motionSeconds = 0.0
    OtgMotionIos.lastSampleAt = 0L
}
