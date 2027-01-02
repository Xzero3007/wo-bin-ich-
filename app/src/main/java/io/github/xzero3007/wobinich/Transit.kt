package io.github.xzero3007.wobinich

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One part of a connection: a walk, or a ride on one line. */
data class TransitLeg(
    val mode: String,
    val line: String,
    val headsign: String,
    val from: String,
    val to: String,
    val start: String,
    val end: String,
    /** Planned times, when real-time data moved them. */
    val plannedStart: String,
    val track: String,
    val distance: Double,
    val shape: List<Pt>,
) {
    val walk get() = mode == "WALK"
}

/** One departure at a stop. [minutes] from now, [delay] in minutes against the timetable. */
data class Departure(
    val line: String,
    val mode: String,
    val headsign: String,
    val time: String,
    val minutes: Long,
    val delay: Int,
    val track: String,
    val cancelled: Boolean,
)

/** One connection from start to destination. */
data class Itinerary(val start: String, val end: String, val seconds: Double, val transfers: Int, val legs: List<TransitLeg>)

/**
 * Bus and train connections from Transitous (transitous.org), a free,
 * community-run service with Germany's timetables. Asked online only when
 * a connection is searched, also from one city to another; nothing else is
 * sent. Its terms ask for the app's name and a contact in the User-Agent and
 * a link to transitous.org/sources (in the app's settings).
 */
object Transit {
    private const val BASE = "https://api.transitous.org/api"
    private val clock = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * [at] is the wanted departure, or arrival when [arriveBy]; null means now.
     */
    fun plan(context: Context, from: Pt, to: Pt, at: java.time.Instant? = null, arriveBy: Boolean = false): List<Itinerary> {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"
        val query = "fromPlace=${from.lat},${from.lon}&toPlace=${to.lat},${to.lon}" +
            "&numItineraries=5&language=de&detailedTransfers=false" +
            (at?.let { "&time=" + URLEncoder.encode(it.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString(), "UTF-8") } ?: "") +
            (if (arriveBy) "&arriveBy=true" else "")
        if (!Netz.selbst(context)) return parse(durchHub(context, "plan", query))
        Netz.pruefen(context)
        // v6 is the current plan; an older server may only know v5.
        var lastError: String? = null
        for (v in listOf("v6", "v5")) {
            val conn = URL("$BASE/$v/plan?$query").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("User-Agent", "WoBinIch/$version (+https://github.com/Xzero3007/wo-bin-ich-)")
                conn.setRequestProperty("Accept", "application/json")
                val code = conn.responseCode
                if (code == 404) { lastError = "404"; continue }
                if (code != 200) throw RouteError("Transitous antwortet nicht (HTTP $code). Später nochmal versuchen.")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                return parse(body)
            } catch (e: RouteError) {
                throw e
            } catch (e: java.io.IOException) {
                throw RouteError("Keine Verbindung zu Transitous. Bus und Bahn brauchen Internet.")
            } finally {
                conn.disconnect()
            }
        }
        throw RouteError("Transitous kennt die Anfrage nicht ($lastError).")
    }

    /** A Transitous answer through the hub; its sentence when it cannot. */
    private fun durchHub(context: Context, art: String, query: String): String = try {
        HubKarte.bahn(context, art, query)
    } catch (e: HubKarte.HubFehler) {
        throw RouteError(e.message ?: "Der Hub konnte Bus und Bahn nicht fragen.", e.grund)
    }

    /** The next departures at a stop, found by its place (Transitous looks within 150 m). Online, only when a stop is tapped. */
    fun departures(context: Context, at: Pt): List<Departure> {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"
        val query = "center=${at.lat},${at.lon}&radius=150&n=12&language=de"
        if (!Netz.selbst(context)) return parseDepartures(durchHub(context, "stoptimes", query))
        Netz.pruefen(context)
        for (v in listOf("v6", "v5")) {
            val conn = URL("$BASE/$v/stoptimes?$query").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("User-Agent", "WoBinIch/$version (+https://github.com/Xzero3007/wo-bin-ich-)")
                conn.setRequestProperty("Accept", "application/json")
                val code = conn.responseCode
                if (code == 404) continue
                if (code != 200) throw RouteError("Transitous antwortet nicht (HTTP $code).")
                return parseDepartures(conn.inputStream.bufferedReader().use { it.readText() })
            } catch (e: RouteError) {
                throw e
            } catch (e: java.io.IOException) {
                throw RouteError("Keine Verbindung zu Transitous. Abfahrten brauchen Internet.")
            } finally {
                conn.disconnect()
            }
        }
        throw RouteError("Transitous kennt die Anfrage nicht.")
    }

    fun parseDepartures(body: String, now: java.time.Instant = java.time.Instant.now()): List<Departure> {
        val list = JSONObject(body).optJSONArray("stopTimes") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val st = list.getJSONObject(i)
            val place = st.optJSONObject("place") ?: return@mapNotNull null
            val iso = place.optString("departure").ifBlank { return@mapNotNull null }
            val real = runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull() ?: return@mapNotNull null
            val planned = runCatching { OffsetDateTime.parse(place.optString("scheduledDeparture")).toInstant() }.getOrNull()
            Departure(
                line = st.optString("displayName").ifBlank { st.optString("routeShortName") }.ifBlank { st.optString("tripShortName") },
                mode = st.optString("mode"),
                headsign = st.optString("headsign"),
                time = time(iso),
                minutes = java.time.Duration.between(now, real).toMinutes(),
                delay = planned?.let { java.time.Duration.between(it, real).toMinutes().toInt() } ?: 0,
                track = place.optString("track"),
                cancelled = st.optBoolean("cancelled") || place.optBoolean("cancelled"),
            )
        }
    }

    private fun time(iso: String): String = if (iso.isBlank()) "" else runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(clock)
    }.getOrDefault("")

    fun parse(body: String): List<Itinerary> {
        val list = JSONObject(body).optJSONArray("itineraries") ?: return emptyList()
        return (0 until list.length()).map { i ->
            val it = list.getJSONObject(i)
            val legs = it.getJSONArray("legs")
            Itinerary(
                start = time(it.optString("startTime")),
                end = time(it.optString("endTime")),
                seconds = it.optDouble("duration", 0.0),
                transfers = it.optInt("transfers"),
                legs = (0 until legs.length()).map { j ->
                    val l = legs.getJSONObject(j)
                    val geometry = l.optJSONObject("legGeometry")
                    val from = l.optJSONObject("from")
                    val start = time(l.optString("startTime"))
                    val planned = time(l.optString("scheduledStartTime"))
                    TransitLeg(
                        mode = l.optString("mode"),
                        line = l.optString("displayName").ifBlank { l.optString("routeShortName") }.ifBlank { l.optString("tripShortName") },
                        headsign = l.optString("headsign"),
                        from = from?.optString("name").orEmpty(),
                        to = l.optJSONObject("to")?.optString("name").orEmpty(),
                        start = start,
                        end = time(l.optString("endTime")),
                        plannedStart = if (planned != start) planned else "",
                        track = from?.optString("track").orEmpty(),
                        distance = l.optDouble("distance", 0.0),
                        shape = geometry?.let { g -> Geo.decode(g.optString("points"), g.optInt("precision", 6)) } ?: emptyList(),
                    )
                },
            )
        }
    }

    /** German names for Transitous' modes. */
    fun modeName(mode: String) = when (mode) {
        "WALK" -> "Fußweg"
        "BUS", "COACH" -> "Bus"
        "TRAM" -> "Straßenbahn"
        "SUBWAY", "METRO" -> "U-Bahn"
        "SUBURBAN" -> "S-Bahn"
        "FERRY" -> "Fähre"
        "HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL" -> "Fernzug"
        "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "RAIL" -> "Zug"
        else -> mode.lowercase().replaceFirstChar { it.uppercase() }
    }
}
