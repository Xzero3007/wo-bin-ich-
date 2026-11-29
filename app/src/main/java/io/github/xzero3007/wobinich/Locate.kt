package io.github.xzero3007.wobinich

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** What one location request came to. */
sealed class Fix {
    data class Found(val location: Location) : Fix()
    /** No new position in time; this is the phone's last known one, [minutes] old. */
    data class Old(val location: Location, val minutes: Long) : Fix()
    /** Location is switched off in the phone's settings. */
    object Off : Fix()
    /** Location is on, but no source answered in time. [info] says which sources and permission there were. */
    data class NoSignal(val info: String) : Fix()
}

/**
 * Asks for the position once and stops: nothing keeps running afterwards.
 * Uses the platform's location service (no Google services needed).
 *
 * A good position from the last two minutes is used at once. Otherwise every
 * enabled source listens; an accurate fix (25 m) ends it early, a fair one
 * (100 m) after [FAIR_MS]; at [TIMEOUT_MS] the best seen wins, else the
 * last known position of any age, else NoSignal. A cold GPS start indoors
 * can take longer than the 30 s the platform's one-shot request allowed.
 */
object Locate {
    private const val RECENT_MS = 2 * 60 * 1000L
    /** A known position up to this old is shown at once while the new one is searched. */
    private const val SHOWN_MS = 30 * 60 * 1000L
    private const val FAIR_MS = 5 * 1000L
    private const val TIMEOUT_MS = 30 * 1000L

    private fun age(location: Location) =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    /**
     * [quick] gets the best position of the last half hour at once (so the map
     * moves now); [done] gets the final answer, a newer position when one comes.
     */
    @SuppressLint("MissingPermission") // the caller asks for the permission first
    fun once(context: Context, quick: (Location) -> Unit = {}, done: (Fix) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java) ?: return done(Fix.Off)
        if (!lm.isLocationEnabled) return done(Fix.Off)
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val all = lm.allProviders
        val providers = lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }

        val known = (providers + LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        known.filter { age(it) < RECENT_MS && it.accuracy <= 100f }
            .minByOrNull { it.accuracy }
            ?.let { return done(Fix.Found(it)) }
        known.filter { age(it) < SHOWN_MS }.minByOrNull { it.accuracy }?.let(quick)

        val main = Handler(Looper.getMainLooper())
        val started = SystemClock.elapsedRealtime()
        var best: Location? = null
        var finished = false
        val listeners = mutableListOf<LocationListener>()
        val failed = mutableListOf<String>()

        fun finish(fix: Fix) {
            if (finished) return
            finished = true
            listeners.forEach { runCatching { lm.removeUpdates(it) } }
            main.removeCallbacksAndMessages(null)
            done(fix)
        }

        fun fallback() {
            best?.let { return finish(Fix.Found(it)) }
            known.minByOrNull { age(it) }?.let { return finish(Fix.Old(it, age(it) / 60_000)) }
            val info = buildString {
                append("Quellen an: ").append(providers.ifEmpty { listOf("keine") }.joinToString())
                append(" · vorhanden: ").append(all.joinToString())
                append(" · Erlaubnis: ").append(if (fine) "genau" else "nur ungefähr")
                if (failed.isNotEmpty()) append(" · abgelehnt: ").append(failed.joinToString())
            }
            finish(Fix.NoSignal(info))
        }

        for (provider in providers) {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (best == null || location.accuracy < best!!.accuracy) best = location
                    val waited = SystemClock.elapsedRealtime() - started
                    if (location.accuracy <= 25f || (waited >= FAIR_MS && location.accuracy <= 100f)) finish(Fix.Found(location))
                }
                override fun onProviderDisabled(provider: String) {}
                override fun onProviderEnabled(provider: String) {}
            }
            runCatching {
                lm.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
                listeners += listener
            }.onFailure { failed += provider }
        }
        if (listeners.isEmpty()) return fallback()
        main.postDelayed({ best?.takeIf { it.accuracy <= 100f }?.let { finish(Fix.Found(it)) } }, FAIR_MS)
        main.postDelayed({ fallback() }, TIMEOUT_MS)
    }
}

/**
 * "Always locate" (setting): while the app is open, the position follows
 * every 10 s, and stops when the app goes to the background. Nothing runs
 * when the setting is off.
 */
object Follow {
    private var listener: LocationListener? = null

    @SuppressLint("MissingPermission") // started only with the permission granted
    fun start(context: Context, onLocation: (Location) -> Unit) {
        if (listener != null) return
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = onLocation(location)
            override fun onProviderDisabled(provider: String) {}
            override fun onProviderEnabled(provider: String) {}
        }
        for (provider in lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }) {
            runCatching { lm.requestLocationUpdates(provider, 10_000L, 5f, l, Looper.getMainLooper()) }
        }
        listener = l
    }

    fun stop(context: Context) {
        val l = listener ?: return
        listener = null
        context.getSystemService(LocationManager::class.java)?.removeUpdates(l)
    }
}
