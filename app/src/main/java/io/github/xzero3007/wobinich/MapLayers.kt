package io.github.xzero3007.wobinich

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.floor

/** A transit stop or a few stops of one name close together (a transfer point). */
data class Stop(
    val name: String,
    /** In order of importance: train, sbahn, ubahn, tram, bus. */
    val kinds: List<String>,
    val lines: List<String>,
    val lat: Double,
    val lon: Double,
) {
    /** 0 train, 1 S/U-Bahn, 2 tram, 3 bus: decides from which zoom it shows. */
    val rank get() = kinds.minOf { MapLayers.STOP_KINDS.indexOf(it) }.let { if (it <= 0) 0 else if (it <= 2) 1 else it - 1 }
    /** The badge picture's name; one picture per look. */
    val badge get() = "stop:" + kinds.joinToString("+") { if (it == "tram") "tram${tramLine() ?: ""}" else it }

    fun tramLine(): String? = lines.firstOrNull { it.length <= 3 }

    val kindText get() = kinds.joinToString(", ") { MapLayers.KIND_NAMES[it] ?: it }
}

/** A switchable group of places on the map, with the search categories it shows. */
data class PoiGroup(val id: String, val name: String, val hint: String, val color: Int, val categories: List<String>, val onByDefault: Boolean = true)

/**
 * The map's symbols: transit stops and places from the search package,
 * shown for what the screen covers. Nothing is fetched online.
 */
object MapLayers {
    val STOP_KINDS = listOf("train", "sbahn", "ubahn", "tram", "bus")
    val KIND_NAMES = mapOf("train" to "Bahnhof", "sbahn" to "S-Bahn", "ubahn" to "U-Bahn / Stadtbahn", "tram" to "Straßenbahn", "bus" to "Bus")
    /** The switches in the layers sheet, in its order. */
    val TRANSIT = listOf("sbahn" to "S-Bahn", "ubahn" to "U-Bahn", "tram" to "Tram", "bus" to "Bus")

    val GROUPS = listOf(
        PoiGroup("essen", "Essen & Trinken", "Café, Imbiss", 0xFFE8710A.toInt(), listOf("bar", "cafe", "restaurant", "fast_food", "bakery")),
        PoiGroup("einkaufen", "Einkaufen", "Supermarkt", 0xFF6A3FC1.toInt(), listOf("supermarket", "kiosk", "drugstore")),
        PoiGroup("gesundheit", "Gesundheit", "Apotheke, Arzt", 0xFF00897B.toInt(), listOf("pharmacy", "doctor", "hospital")),
        PoiGroup("geld", "Geld & Post", "Bank, Post", 0xFF5D4037.toInt(), listOf("atm", "bank", "post")),
        PoiGroup("sport", "Sport & Freizeit", "Park, Bad", 0xFF2E7D32.toInt(), listOf("gym", "sport", "swimming", "park"), onByDefault = false),
        PoiGroup("kultur", "Kultur", "Museum, Kino", 0xFFAD1457.toInt(), listOf("culture", "sight"), onByDefault = false),
    )

    fun groupOf(category: String?) = GROUPS.firstOrNull { category in it.categories }

    /** Stops in the box, transfer points joined (same name within about 250 m). Empty for older packages. */
    fun stops(context: Context, south: Double, west: Double, north: Double, east: Double, kinds: Set<String>, limit: Int = 1500): List<Stop> {
        val db = Search.dbAt(context, (south + north) / 2, (west + east) / 2) ?: return emptyList()
        if (kinds.isEmpty()) return emptyList()
        val wanted = kinds + "train" // main stations always show
        val sql = "SELECT name, kind, lines, lat, lon FROM stop WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? " +
            "AND kind IN (${wanted.joinToString(",") { "?" }}) LIMIT $limit"
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString()) + wanted
        val raw = runCatching {
            db.rawQuery(sql, args).use { c ->
                val out = ArrayList<Stop>(c.count)
                while (c.moveToNext()) {
                    out += Stop(c.getString(0), listOf(c.getString(1)), c.getString(2)?.split(";")?.filter { it.isNotBlank() } ?: emptyList(), c.getDouble(3), c.getDouble(4))
                }
                out
            }
        }.getOrDefault(emptyList()) // a package from before the stop table
        return join(raw)
    }

    /** Joins stops of one name close together into one transfer point. */
    fun join(raw: List<Stop>): List<Stop> {
        val out = ArrayList<Stop>()
        for ((_, same) in raw.groupBy { it.name }) {
            val groups = mutableListOf<MutableList<Stop>>()
            for (s in same) {
                val g = groups.firstOrNull { g -> Search.metres(g[0].lat, g[0].lon, s.lat, s.lon) < 250 }
                if (g != null) g += s else groups += mutableListOf(s)
            }
            for (g in groups) {
                val kinds = g.flatMap { it.kinds }.distinct().sortedBy { STOP_KINDS.indexOf(it) }.take(3)
                val lines = g.flatMap { it.lines }.distinct().sortedWith(compareBy({ it.length }, { it }))
                out += Stop(g[0].name, kinds, lines, g.sumOf { it.lat } / g.size, g.sumOf { it.lon } / g.size)
            }
        }
        return out
    }

    /** Places of the switched-on groups in the box (a few km at most). */
    fun places(context: Context, south: Double, west: Double, north: Double, east: Double, groups: Set<String>, limit: Int = 250): List<Place> {
        val db = Search.dbAt(context, (south + north) / 2, (west + east) / 2) ?: return emptyList()
        val chosen = GROUPS.filter { it.id in groups }
        if (chosen.isEmpty()) return emptyList()
        val cells = ArrayList<Long>()
        val cell = 100
        for (y in floor(south * cell).toLong()..floor(north * cell).toLong()) {
            for (x in floor(west * cell).toLong()..floor(east * cell).toLong()) cells += y * 100000 + x
        }
        if (cells.size > 900) return emptyList()
        val midLat = (south + north) / 2
        val midLon = (west + east) / 2
        // Each group asked on its own: one shared limit was filled by restaurants
        // alone, so Sport and Kultur never showed in a city.
        return chosen.flatMap { g ->
            val sql = "SELECT id, kind, name, category, street, housenumber, postcode, city, lat, lon FROM place " +
                "WHERE cell IN (${cells.joinToString(",")}) AND kind = 'poi' AND category IN (${g.categories.joinToString(",") { "?" }}) LIMIT $limit"
            runCatching { db.rawQuery(sql, g.categories.toTypedArray()).use { Search.read(it, midLat, midLon) } }.getOrDefault(emptyList())
        }.filter { it.lat in south..north && it.lon in west..east }
    }

    // --- Pictures: drawn once per look, then kept by the map style. ---

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    /** A stop badge like at the stop: S round green, U square blue, tram red with its line, bus a yellow H, a station "DB". */
    fun badge(stop: Stop, density: Float): Bitmap {
        val size = 22 * density
        val gap = 2 * density
        val ring = 2 * density
        val parts = stop.kinds
        val w = (parts.size * size + (parts.size - 1) * gap + 2 * ring).toInt()
        val h = (size + 2 * ring).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // White surround so badges stand out from the map.
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 6 * density, 6 * density, paint(Color.WHITE))
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        parts.forEachIndexed { i, kind ->
            val left = ring + i * (size + gap)
            val r = RectF(left, ring, left + size, ring + size)
            val (bg, fg, label, round) = when (kind) {
                "sbahn" -> Quad(0xFF2E7D32.toInt(), Color.WHITE, "S", true)
                "ubahn" -> Quad(0xFF1565C0.toInt(), Color.WHITE, "U", false)
                "tram" -> Quad(0xFFC62828.toInt(), Color.WHITE, stop.tramLine() ?: "T", false)
                "bus" -> Quad(0xFFFBC02D.toInt(), 0xFF1F2328.toInt(), "H", true)
                else -> Quad(0xFF37474F.toInt(), Color.WHITE, "DB", false)
            }
            if (round) c.drawOval(r, paint(bg)) else c.drawRoundRect(r, 4 * density, 4 * density, paint(bg))
            if (kind == "bus") {
                c.drawOval(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7D32.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f * density })
            }
            text.color = fg
            text.textSize = (if (label.length >= 3) 9f else if (label.length == 2) 11f else 13f) * density
            val y = r.centerY() - (text.descent() + text.ascent()) / 2
            c.drawText(label, r.centerX(), y, text)
        }
        return bmp
    }

    private data class Quad(val bg: Int, val fg: Int, val label: String, val round: Boolean)

    /** A place's round pin in its group's colour with a white sign. */
    fun pin(group: PoiGroup, density: Float): Bitmap {
        val s = (26 * density).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val mid = s / 2f
        c.drawCircle(mid, mid, mid, paint(Color.WHITE))
        c.drawCircle(mid, mid, mid - 2 * density, paint(group.color))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val u = density
        when (group.id) {
            "essen" -> { // fork and knife
                c.drawLine(mid - 4 * u, mid - 6 * u, mid - 4 * u, mid + 6 * u, line)
                c.drawLine(mid - 6 * u, mid - 6 * u, mid - 6 * u, mid - 2 * u, line)
                c.drawLine(mid - 2 * u, mid - 6 * u, mid - 2 * u, mid - 2 * u, line)
                val knife = Path().apply { moveTo(mid + 4 * u, mid + 6 * u); lineTo(mid + 4 * u, mid - 6 * u); quadTo(mid + 7 * u, mid - 3 * u, mid + 4 * u, mid) }
                c.drawPath(knife, line)
            }
            "einkaufen" -> { // basket
                val p = Path().apply { moveTo(mid - 6 * u, mid - 3 * u); lineTo(mid + 6 * u, mid - 3 * u); lineTo(mid + 4 * u, mid + 5 * u); lineTo(mid - 4 * u, mid + 5 * u); close() }
                c.drawPath(p, line)
                c.drawLine(mid - 3 * u, mid - 3 * u, mid - 1 * u, mid - 7 * u, line)
                c.drawLine(mid + 3 * u, mid - 3 * u, mid + 1 * u, mid - 7 * u, line)
            }
            "gesundheit" -> { // cross
                line.strokeWidth = 3f * u
                c.drawLine(mid, mid - 6 * u, mid, mid + 6 * u, line)
                c.drawLine(mid - 6 * u, mid, mid + 6 * u, mid, line)
            }
            else -> {
                val sign = when (group.id) { "geld" -> "€"; "sport" -> "●"; else -> "★" }
                val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 13f * u; typeface = Typeface.DEFAULT_BOLD }
                c.drawText(sign, mid, mid - (t.descent() + t.ascent()) / 2, t)
            }
        }
        return bmp
    }
}
