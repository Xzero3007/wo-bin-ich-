package io.github.xzero3007.wobinich

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** One entry of the offline search index (see packager/index/build_index.py). */
data class Place(
    val id: Long,
    val kind: String,
    val name: String?,
    val category: String?,
    val street: String?,
    val housenumber: String?,
    val postcode: String?,
    val city: String?,
    val lat: Double,
    val lon: Double,
    /** Metres from the point the search was made around. */
    val distance: Double,
) {
    val title: String
        get() = when (kind) {
            "address" -> listOfNotNull(street, housenumber).joinToString(" ")
            else -> name ?: street ?: "?"
        }

    val subtitle: String
        get() {
            val address = listOfNotNull(
                listOfNotNull(street, housenumber).joinToString(" ").ifBlank { null }.takeIf { kind == "poi" },
                listOfNotNull(postcode, city).joinToString(" ").ifBlank { null },
            ).joinToString(", ")
            val what = when (kind) {
                "poi" -> Search.label(category)
                "street" -> "Straße"
                "locality" -> Search.localityLabel(category)
                else -> null
            }
            return listOfNotNull(what, address.ifBlank { null }).joinToString(" · ")
        }
}

/** A place the user saved: its name and where it is. */
data class SavedPlace(val name: String, val lat: Double, val lon: Double)

/** A town or city the search can be limited to. */
data class City(val name: String, val lat: Double, val lon: Double)

/** A category button: what it is called and which index categories it covers. */
data class Category(val label: String, val ids: List<String>)

/**
 * Searches the region's search.sqlite on the phone: no network. Text search
 * goes through the FTS4 table, nearby places through the grid cells.
 */
object Search {
    private const val CELL = 100 // 0.01 degrees, as in the packager

    val CATEGORIES = listOf(
        Category("Bars", listOf("bar")),
        Category("Cafés", listOf("cafe")),
        Category("Restaurants", listOf("restaurant", "fast_food")),
        Category("Supermarkt", listOf("supermarket")),
        Category("Bäcker", listOf("bakery")),
        Category("Kiosk", listOf("kiosk")),
        Category("Fitness", listOf("gym", "sport", "swimming")),
        Category("Apotheke", listOf("pharmacy")),
        Category("Drogerie", listOf("drugstore")),
        Category("Arzt", listOf("doctor", "hospital")),
        Category("Geldautomat", listOf("atm", "bank")),
        Category("Bahnhof", listOf("station")),
        Category("Tanken", listOf("fuel", "charging")),
        Category("Parken", listOf("parking")),
        Category("Toiletten", listOf("toilets")),
        Category("Kultur", listOf("culture", "sight")),
        Category("Parks", listOf("park")),
        Category("Hotels", listOf("hotel")),
    )

    private val LABELS = mapOf(
        "bar" to "Bar", "cafe" to "Café", "restaurant" to "Restaurant", "fast_food" to "Imbiss",
        "gym" to "Fitnessstudio", "sport" to "Sport", "swimming" to "Schwimmbad",
        "supermarket" to "Supermarkt", "bakery" to "Bäcker", "kiosk" to "Kiosk",
        "drugstore" to "Drogerie", "pharmacy" to "Apotheke", "doctor" to "Arzt",
        "hospital" to "Krankenhaus", "atm" to "Geldautomat", "bank" to "Bank",
        "fuel" to "Tankstelle", "charging" to "Ladestation", "parking" to "Parkplatz",
        "bike_rental" to "Fahrradverleih", "toilets" to "Toilette", "post" to "Post",
        "culture" to "Kultur", "hotel" to "Hotel", "sight" to "Sehenswürdigkeit",
        "park" to "Park", "station" to "Bahnhof",
    )

    fun label(category: String?) = LABELS[category] ?: category ?: "Ort"

    fun localityLabel(place: String?) = when (place) {
        "city" -> "Stadt"
        "town" -> "Stadt"
        "village" -> "Dorf"
        "suburb" -> "Stadtteil"
        "quarter", "neighbourhood" -> "Viertel"
        "hamlet" -> "Weiler"
        else -> "Ort"
    }

    private var openPath: String? = null
    private var db: SQLiteDatabase? = null

    fun file(context: Context, region: String): File? =
        File(Packages.dir(context, region), "search.sqlite").takeIf { it.isFile && it.length() > 0 }

    @Synchronized
    internal fun db(context: Context): SQLiteDatabase? {
        val file = file(context, Prefs.region(context)) ?: return null
        val path = file.absolutePath
        val stamp = "$path:${file.lastModified()}"
        if (stamp != openPath) {
            db?.close()
            db = runCatching {
                SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            }.getOrNull()
            openPath = stamp
        }
        return db
    }

    fun available(context: Context) = file(context, Prefs.region(context)) != null

    /** Words as FTS prefix terms; "strasse" also finds "Straße". */
    private fun terms(query: String): List<String> =
        query.lowercase()
            .replace("strasse", "straße").replace("str.", "str")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    /** Text search, nearest to (lat, lon) first. With [radius] (metres) only places inside that box around (lat, lon). */
    @Synchronized
    fun find(context: Context, query: String, lat: Double, lon: Double, radius: Double? = null, limit: Int = 40): List<Place> {
        val db = db(context) ?: return emptyList()
        val words = terms(query)
        if (words.isEmpty() || words.joinToString("").length < 2) return emptyList()
        val hasNumber = words.any { it.first().isDigit() }
        val k = cos(lat * PI / 180)
        // A house number ("5", "13a") is looked for in the house number only:
        // "5*" alone also matched every postcode starting with 5.
        val houseNumber = Regex("\\d{1,4}[a-z]?")
        val numbers = words.filter { houseNumber.matches(it) }
        // The exact number first (the words are letters and digits only, safe to inline).
        val exactFirst = if (numbers.isEmpty()) "" else
            "(lower(replace(coalesce(p.housenumber, ''), ' ', '')) NOT IN (${numbers.joinToString(",") { "'$it'" }})), "
        val order = exactFirst + (if (hasNumber) "" else "(p.kind = 'address'), ") +
            "((p.lat - $lat) * (p.lat - $lat) + (p.lon - $lon) * (p.lon - $lon) * ${k * k})"
        val box = radius?.let { r ->
            val dLat = r / 111_000.0
            val dLon = r / (111_000.0 * k)
            " AND p.lat BETWEEN ${lat - dLat} AND ${lat + dLat} AND p.lon BETWEEN ${lon - dLon} AND ${lon + dLon}"
        } ?: ""
        val match = words.joinToString(" ") { if (houseNumber.matches(it)) "housenumber:$it*" else "$it*" }
        // Typed text finds streets, places and addresses. Shops and the like only
        // when their own name fits, not when they stand in a matching street.
        val poiName = words.joinToString(" AND ") { "lower(p.name) LIKE ?" }
        val found = try {
            db.rawQuery(
                "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                    "FROM place_search s JOIN place p ON p.id = s.docid WHERE place_search MATCH ?$box " +
                    "AND (p.kind <> 'poi' OR ($poiName)) ORDER BY $order LIMIT $limit",
                (listOf(match) + words.map { "%$it%" }).toTypedArray(),
            ).use { read(it, lat, lon) }
        } catch (e: Exception) {
            // Should FTS fail on this phone, search plainly (slower).
            val like = words.map { "%$it%" }
            val where = like.joinToString(" AND ") { "(lower(p.name) LIKE ? OR lower(p.street) LIKE ? OR p.housenumber LIKE ? OR p.postcode LIKE ?)" } +
                " AND (p.kind <> 'poi' OR ($poiName))"
            db.rawQuery(
                "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                    "FROM place p WHERE $where$box ORDER BY $order LIMIT $limit",
                (like.flatMap { listOf(it, it, it, it) } + words.map { "%$it%" }).toTypedArray(),
            ).use { read(it, lat, lon) }
        }
        // A street is stored once per grid cell: list each street once, unless
        // the same name lies more than 2 km away (another town's Hauptstraße).
        val kept = ArrayList<Place>()
        for (p in found) {
            if (p.kind == "street" && kept.any { it.kind == "street" && it.name == p.name && metres(it.lat, it.lon, p.lat, p.lon) < 2000 }) continue
            kept += p
        }
        // "Akazienweg 5" means number 5, not 5a, 55 and 57 as well.
        if (numbers.isNotEmpty()) {
            val exact = kept.filter { p -> p.housenumber?.lowercase()?.replace(" ", "") in numbers }
            if (exact.isNotEmpty()) return exact
        }
        return kept
    }

    /** Places (cities, towns, villages) whose name contains [filter], biggest first. */
    @Synchronized
    fun cities(context: Context, filter: String, limit: Int = 60): List<City> {
        val db = db(context) ?: return emptyList()
        return db.rawQuery(
            "SELECT name, lat, lon FROM place WHERE kind = 'locality' AND category IN ('city', 'town', 'village') " +
                "AND lower(name) LIKE ? ORDER BY (category = 'city') DESC, name LIMIT ?",
            arrayOf("%${filter.trim().lowercase()}%", limit.toString()),
        ).use { c ->
            val out = ArrayList<City>()
            while (c.moveToNext()) out += City(c.getString(0), c.getDouble(1), c.getDouble(2))
            out
        }
    }

    /** Places of these categories within about [radius] metres, nearest first. */
    @Synchronized
    fun nearby(context: Context, ids: List<String>, lat: Double, lon: Double, radius: Double = 1500.0, limit: Int = 60): List<Place> {
        val db = db(context) ?: return emptyList()
        val dLat = radius / 111_000.0
        val dLon = radius / (111_000.0 * cos(lat * PI / 180))
        val cells = mutableListOf<Long>()
        var y = floor((lat - dLat) * CELL).toLong()
        while (y <= floor((lat + dLat) * CELL).toLong()) {
            var x = floor((lon - dLon) * CELL).toLong()
            while (x <= floor((lon + dLon) * CELL).toLong()) {
                cells += y * 100000 + x
                x++
            }
            y++
        }
        val sql = "SELECT id, kind, name, category, street, housenumber, postcode, city, lat, lon FROM place " +
            "WHERE cell IN (${cells.joinToString(",")}) AND category IN (${ids.joinToString(",") { "?" }}) AND kind = 'poi'"
        return db.rawQuery(sql, ids.toTypedArray()).use { read(it, lat, lon) }
            .filter { it.distance <= radius }
            .sortedBy { it.distance }
            .take(limit)
    }

    /** One place by its row id (a symbol tapped on the map). */
    fun byId(context: Context, id: Long): Place? {
        val db = db(context) ?: return null
        return runCatching {
            db.rawQuery(
                "SELECT id, kind, name, category, street, housenumber, postcode, city, lat, lon FROM place WHERE id = ?",
                arrayOf(id.toString()),
            ).use { read(it, 0.0, 0.0) }.firstOrNull()?.copy(distance = 0.0)
        }.getOrNull()
    }

    internal fun read(c: Cursor, lat: Double, lon: Double): List<Place> {
        val out = ArrayList<Place>(c.count)
        while (c.moveToNext()) {
            val pLat = c.getDouble(8)
            val pLon = c.getDouble(9)
            out += Place(
                id = c.getLong(0),
                kind = c.getString(1),
                name = c.getString(2),
                category = c.getString(3),
                street = c.getString(4),
                housenumber = c.getString(5),
                postcode = c.getString(6),
                city = c.getString(7),
                lat = pLat,
                lon = pLon,
                distance = metres(lat, lon, pLat, pLon),
            )
        }
        return out
    }

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = lat1 * PI / 180
        val p2 = lat2 * PI / 180
        val dp = (lat2 - lat1) * PI / 180
        val dl = (lon2 - lon1) * PI / 180
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun distanceText(m: Double) = when {
        m < 1000 -> "${(m / 10).toInt() * 10} m"
        m < 10_000 -> "%.1f km".format(m / 1000).replace('.', ',')
        else -> "${(m / 1000).toInt()} km"
    }
}
