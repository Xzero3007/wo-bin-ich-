package io.github.xzero3007.wobinich

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A point on the map, kept free of Android types so it can be tested on the JVM. */
data class Pt(val lat: Double, val lon: Double)

/** Lines, distances and the Google polyline format, as routing needs them. */
object Geo {
    /** Decodes a Google encoded polyline; Valhalla uses precision 6, Transitous says which in its answer. */
    fun decode(encoded: String, precision: Int): List<Pt> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<Pt>()
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < encoded.length) {
            for (axis in 0..1) {
                var result = 0L
                var shift = 0
                var b: Int
                do {
                    b = encoded[i++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20 && i < encoded.length)
                val delta = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (axis == 0) lat += delta else lon += delta
            }
            out += Pt(lat / factor, lon / factor)
        }
        return out
    }

    private const val EARTH = 6_371_000.0

    /** Metres between two points; flat-earth sums are close enough within a city route. */
    fun metres(a: Pt, b: Pt): Double {
        val x = (b.lon - a.lon) * PI / 180 * cos((a.lat + b.lat) / 2 * PI / 180)
        val y = (b.lat - a.lat) * PI / 180
        return sqrt(x * x + y * y) * EARTH
    }

    /** Where a point lies along a line: the segment, how far along it (0..1) and how far off the line. */
    data class Snap(val segment: Int, val t: Double, val off: Double)

    /** Nearest place on [line] to [p], looking at segments from [from] on (a route is only walked forward). */
    fun snap(line: List<Pt>, p: Pt, from: Int = 0): Snap? {
        if (line.size < 2) return null
        var best: Snap? = null
        val k = cos(p.lat * PI / 180)
        for (s in max(0, min(from, line.size - 2)) until line.size - 1) {
            val a = line[s]
            val b = line[s + 1]
            val ax = (a.lon - p.lon) * k
            val ay = a.lat - p.lat
            val bx = (b.lon - p.lon) * k
            val by = b.lat - p.lat
            val dx = bx - ax
            val dy = by - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0.0) 0.0 else ((-ax * dx - ay * dy) / len).coerceIn(0.0, 1.0)
            val x = ax + t * dx
            val y = ay + t * dy
            val off = sqrt(x * x + y * y) * PI / 180 * EARTH
            if (best == null || off < best.off) best = Snap(s, t, off)
        }
        return best
    }

    /** Metres along [line] from a snapped place to the point with index [to]. */
    fun along(line: List<Pt>, from: Snap, to: Int): Double {
        if (to <= from.segment) return 0.0
        var d = metres(line[from.segment], line[from.segment + 1]) * (1 - from.t)
        for (s in from.segment + 1 until min(to, line.size - 1)) d += metres(line[s], line[s + 1])
        return d
    }

    /** "350 m", "1,2 km", "12 km". */
    fun distanceText(m: Double): String = when {
        m < 1000 -> "${(Math.round(m / 10) * 10)} m"
        m < 10_000 -> String.format(java.util.Locale.GERMANY, "%.1f km", m / 1000)
        else -> "${Math.round(m / 1000)} km"
    }

    /** "8 Min.", "1 Std. 25 Min.". */
    fun durationText(seconds: Double): String {
        val min = Math.round(seconds / 60).toInt().coerceAtLeast(1)
        return if (min < 60) "$min Min." else "${min / 60} Std. ${min % 60} Min."
    }
}
