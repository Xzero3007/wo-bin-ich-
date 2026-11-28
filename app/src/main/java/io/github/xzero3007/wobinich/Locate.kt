package io.github.xzero3007.wobinich

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** What one location request came to. */
sealed class Fix {
    data class Found(val location: Location) : Fix()
    /** Location is switched off in the phone's settings. */
    object Off : Fix()
    /** Location is on, but no source answered in time (indoors, no signal). */
    object NoSignal : Fix()
}

/**
 * Asks for the position once and stops: no location updates keep running
 * afterwards. Uses the platform's location service (no Google services).
 *
 * A position from the last two minutes is used at once. Otherwise every
 * enabled source (fused, network, GPS) is asked at the same time and the
 * first answer wins; after [TIMEOUT_MS] without one, all are cancelled.
 */
object Locate {
    private const val RECENT_MS = 2 * 60 * 1000L
    private const val TIMEOUT_MS = 30 * 1000L

    @SuppressLint("MissingPermission") // the caller asks for the permission first
    fun once(context: Context, done: (Fix) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java) ?: return done(Fix.Off)
        if (!lm.isLocationEnabled) return done(Fix.Off)
        val providers = lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        if (providers.isEmpty()) return done(Fix.Off)

        val recent = providers
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < RECENT_MS * 1_000_000 }
            .minByOrNull { it.accuracy }
        if (recent != null) return done(Fix.Found(recent))

        val main = Handler(Looper.getMainLooper())
        val cancels = mutableListOf<CancellationSignal>()
        var finished = false
        var waiting = providers.size
        fun finish(fix: Fix) {
            if (finished) return
            finished = true
            cancels.forEach { it.cancel() }
            main.removeCallbacksAndMessages(null)
            done(fix)
        }
        for (provider in providers) {
            val cancel = CancellationSignal()
            cancels += cancel
            runCatching {
                lm.getCurrentLocation(provider, cancel, context.mainExecutor) { location ->
                    if (location != null) {
                        finish(Fix.Found(location))
                    } else {
                        waiting -= 1
                        if (waiting == 0) finish(Fix.NoSignal)
                    }
                }
            }.onFailure {
                waiting -= 1
                if (waiting == 0) finish(Fix.NoSignal)
            }
        }
        main.postDelayed({ finish(Fix.NoSignal) }, TIMEOUT_MS)
    }
}
