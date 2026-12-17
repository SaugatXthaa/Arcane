package com.arcane.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.arcane.playback.ExoPlayerEngine
import java.io.File

/**
 * Android actuals for the ytplayer-spec platform hooks:
 *  · capturePlayerScreenshot — grabs the live frame from the engine's
 *    TextureView (getBitmap works even while paused) and saves it into the
 *    gallery via the shared saveToGallery pipeline.
 *  · otgMotion* — accelerometer motion tracker for the on-the-go auto
 *    activation (60s of accumulated movement, 1.6 m/s² threshold — the same
 *    constants the :ytplayer MotionDetector uses).
 */
private const val OTG_MOTION_SECONDS = 60
private const val OTG_MOTION_THRESHOLD = 1.6f

actual fun capturePlayerScreenshot(engine: PlayerEngine): Boolean = runCatching {
    val exo = engine as? ExoPlayerEngine ?: return false
    val tv = exo.lastTextureView ?: return false
    val bmp = tv.bitmap ?: return false
    val ctx = tv.context
    val dir = File(ctx.cacheDir, "screenshots").apply { mkdirs() }
    val out = File(dir, "arcane_${System.currentTimeMillis()}.png")
    out.outputStream().use { fos ->
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
    }
    val ok = saveToGallery("ARCANE screenshot", out.absolutePath, isVideo = false)
    out.delete()
    ok
}.getOrDefault(false)

private object OtgMotionAndroid {
    var manager: SensorManager? = null
    var listener: SensorEventListener? = null
    var handler = Handler(Looper.getMainLooper())
    var onTrigger: (() -> Unit)? = null
    var motionSeconds = 0f
    var lastSampleAt = 0L
}

actual fun otgMotionStart(onTrigger: () -> Unit) {
    if (OtgMotionAndroid.listener != null) {
        OtgMotionAndroid.onTrigger = onTrigger
        return
    }
    val ctx = com.arcane.ArcaneApp.instance
    val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
    val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
    OtgMotionAndroid.onTrigger = onTrigger
    OtgMotionAndroid.motionSeconds = 0f
    OtgMotionAndroid.lastSampleAt = 0L
    val l = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = System.currentTimeMillis()
            val last = OtgMotionAndroid.lastSampleAt
            OtgMotionAndroid.lastSampleAt = now
            if (last == 0L) return
            val dt = (now - last) / 1000f
            if (dt <= 0f || dt > 1f) return
            val magnitude = kotlin.math.sqrt(
                event.values[0] * event.values[0] +
                    event.values[1] * event.values[1] +
                    event.values[2] * event.values[2],
            )
            val deviation = kotlin.math.abs(magnitude - SensorManager.GRAVITY_EARTH)
            if (deviation > OTG_MOTION_THRESHOLD) {
                OtgMotionAndroid.motionSeconds += dt
                if (OtgMotionAndroid.motionSeconds >= OTG_MOTION_SECONDS) {
                    OtgMotionAndroid.motionSeconds = 0f
                    val cb = OtgMotionAndroid.onTrigger
                    if (cb != null) OtgMotionAndroid.handler.post { cb() }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    OtgMotionAndroid.listener = l
    OtgMotionAndroid.manager = sm
    sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
}

actual fun otgMotionStop() {
    val l = OtgMotionAndroid.listener ?: return
    runCatching { OtgMotionAndroid.manager?.unregisterListener(l) }
    OtgMotionAndroid.listener = null
    OtgMotionAndroid.manager = null
    OtgMotionAndroid.motionSeconds = 0f
    OtgMotionAndroid.lastSampleAt = 0L
}
