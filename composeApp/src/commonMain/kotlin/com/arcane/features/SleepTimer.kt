package com.arcane.features

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.arcane.core.store.nowMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Sleep timer — pause playback after N minutes, or at the end of the current
 * episode ("sleep at episode end"). The player chrome owns the expire action
 * (engine.pause + notice); this object owns the countdown state so the pill
 * survives fullscreen layout switches.
 */
object SleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Epoch ms when the timer fires (0 = inactive). */
    val endAtMs = mutableLongStateOf(0L)

    /** "minutes" | "episodeEnd" — the mode the timer was armed with. */
    val mode = mutableStateOf("minutes")

    /** 1 Hz remaining-seconds ticker value for the UI pill (-1 = not counting). */
    val remainingSec = mutableLongStateOf(-1L)

    private var job: Job? = null
    private var onExpire: (() -> Unit)? = null

    val active: Boolean get() = endAtMs.longValue > 0L

    /** Arm the timer for [minutes] minutes (minutes <= 0 cancels). */
    fun start(minutes: Int, atEpisodeEnd: Boolean, onExpire: () -> Unit) {
        cancel()
        if (minutes <= 0 && !atEpisodeEnd) return
        this.onExpire = onExpire
        mode.value = if (atEpisodeEnd) "episodeEnd" else "minutes"
        if (atEpisodeEnd) {
            // no countdown — the player calls [fireOnEpisodeEnd] when it ends
            remainingSec.longValue = -1L
            return
        }
        endAtMs.longValue = nowMs() + minutes * 60_000L
        job = scope.launch {
            while (isActive) {
                val left = (endAtMs.longValue - nowMs()) / 1000
                remainingSec.longValue = if (left > 0) left else 0
                if (left <= 0) {
                    fire()
                    return@launch
                }
                delay(1_000)
            }
        }
    }

    /** Fire the pending "sleep at episode end" timer (called by the player). */
    fun fireOnEpisodeEnd() {
        if (active || mode.value != "episodeEnd") return
        if (endAtMs.longValue == 0L && mode.value == "episodeEnd" && onExpire != null) {
            fire()
        }
    }

    /** True when "sleep at episode end" is armed (no wall-clock countdown). */
    val waitingForEpisodeEnd: Boolean
        get() = mode.value == "episodeEnd" && endAtMs.longValue == 0L && job == null && onExpire != null

    private fun fire() {
        endAtMs.longValue = 0L
        remainingSec.longValue = -1L
        val cb = onExpire
        onExpire = null
        cb?.invoke()
    }

    fun cancel() {
        job?.cancel()
        job = null
        endAtMs.longValue = 0L
        remainingSec.longValue = -1L
        onExpire = null
    }

    fun remainingLabel(): String {
        val left = remainingSec.longValue
        if (left <= 0) return "0:00"
        val h = left / 3600
        val m = (left % 3600) / 60
        val s = left % 60
        return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
    }

    private fun two(n: Long): String = if (n < 10) "0$n" else "$n"
}
