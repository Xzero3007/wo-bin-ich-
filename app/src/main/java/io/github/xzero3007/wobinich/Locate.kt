package io.github.xzero3007.wobinich

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal

/**
 * Asks for the position once and stops: no location updates keep running
 * afterwards. Uses the platform's location service (no Google services):
 * the fused provider where the phone has one, else GPS, else network.
 */
object Locate {
    @SuppressLint("MissingPermission") // the caller asks for the permission first
    fun once(context: Context, done: (Location?) -> Unit): CancellationSignal? {
        val lm = context.getSystemService(LocationManager::class.java) ?: run { done(null); return null }
        val enabled = lm.getProviders(true)
        val provider = listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { it in enabled }
            ?: run { done(null); return null }
        val cancel = CancellationSignal()
        lm.getCurrentLocation(provider, cancel, context.mainExecutor) { location -> done(location) }
        return cancel
    }
}
