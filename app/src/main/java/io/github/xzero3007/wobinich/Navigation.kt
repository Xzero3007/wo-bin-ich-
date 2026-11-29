package io.github.xzero3007.wobinich

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Spoken directions through the phone's own text-to-speech; switched on or off in the route card or settings. */
object Voice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val waiting = mutableListOf<String>()

    fun say(context: Context, text: String) {
        if (!Prefs.voice(context) || text.isBlank()) return
        val t = tts
        if (t == null) {
            waiting += text
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.GERMANY
                    waiting.forEach { tts?.speak(it, TextToSpeech.QUEUE_ADD, null, it) }
                }
                waiting.clear()
            }
            return
        }
        if (ready) t.speak(text, TextToSpeech.QUEUE_FLUSH, null, text) else waiting += text
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
    }
}

/** What the navigation shows: the next turn and how far it is. */
data class NavState(val next: Maneuver?, val toNext: Double, val left: Double, val arrived: Boolean = false, val off: Boolean = false)

/**
 * Turn-by-turn on a route: follows the position every second while it runs
 * (only while navigating, and only while the app is open), says each turn
 * ahead and shortly before it, and asks for a new route after leaving it.
 */
class Navigator(
    private val context: Context,
    private var route: Route,
    private val onState: (NavState, Location) -> Unit,
    private val onReroute: (Pt) -> Unit,
) {
    private val lm = context.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null
    private var segment = 0
    private val said = mutableSetOf<String>()
    private var offCount = 0
    private var lastReroute = 0L

    /** Metres before a turn to say it shortly before, and to warn some way ahead. */
    private val near get() = when (route.mode) { Mode.CAR -> 120.0; Mode.BIKE -> 50.0; else -> 25.0 }
    private val ahead get() = when (route.mode) { Mode.CAR -> 700.0; Mode.BIKE -> 200.0; else -> 0.0 }
    private val offLimit get() = when (route.mode) { Mode.CAR -> 60.0; else -> 40.0 }

    @SuppressLint("MissingPermission") // started only with the permission granted
    fun start() {
        if (listener != null || lm == null) return
        route.maneuvers.firstOrNull()?.let { say("start", it.verbalPre) }
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = update(location)
            override fun onProviderDisabled(provider: String) {}
            override fun onProviderEnabled(provider: String) {}
        }
        for (p in lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }) {
            runCatching { lm.requestLocationUpdates(p, 1000L, 0f, l, Looper.getMainLooper()) }
        }
        listener = l
    }

    fun stop() {
        listener?.let { lm?.removeUpdates(it) }
        listener = null
        Voice.stop()
    }

    /** A new route after leaving the old one: its turns are said afresh. */
    fun replace(r: Route) {
        route = r
        segment = 0
        offCount = 0
        said.clear()
        r.maneuvers.firstOrNull()?.let { say("start", it.verbalPre) }
    }

    private fun say(key: String, text: String) {
        if (said.add(key)) Voice.say(context, text)
    }

    private fun update(location: Location) {
        val here = Pt(location.latitude, location.longitude)
        val line = route.line
        val snap = Geo.snap(line, here, maxOf(0, segment - 2)) ?: return
        val ok = location.accuracy < 50f
        if (ok && snap.off > offLimit) offCount++ else if (snap.off <= offLimit) offCount = 0
        val off = offCount >= 3
        if (!off) segment = snap.segment
        val left = Geo.along(line, snap, line.size - 1)
        val nextIndex = route.maneuvers.indexOfFirst { it.begin > snap.segment }
        val next = route.maneuvers.getOrNull(nextIndex)
        val toNext = if (next != null) Geo.along(line, snap, next.begin) else left
        val arrived = left < 20 || (next == null && toNext < 20)
        if (next != null && !off) {
            if (ahead > 0 && toNext in near..ahead && next.verbalAlert.isNotBlank()) {
                say("a$nextIndex", "In ${Geo.distanceText(Math.round(toNext / 100) * 100.0).replace(" m", " Metern")} ${next.verbalAlert.replaceFirstChar { it.lowercase() }}")
            }
            if (toNext < near) say("p$nextIndex", next.verbalPre)
        }
        if (arrived) {
            say("end", route.maneuvers.lastOrNull()?.verbalPre ?: "Sie haben Ihr Ziel erreicht.")
        }
        onState(NavState(next, toNext, left, arrived, off), location)
        if (off && System.currentTimeMillis() - lastReroute > 20_000) {
            lastReroute = System.currentTimeMillis()
            Voice.say(context, "Neue Route wird berechnet.")
            onReroute(here)
        }
    }
}
