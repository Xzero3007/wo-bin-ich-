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
    /** Other names it goes by ("BER"), from packages of schema 2. */
    val also: List<String> = emptyList(),
    /** The group it is listed under ("ähnlich: arabisch"); empty for the first. */
    val gruppe: String = "",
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
                "poi" -> Search.label(category).takeIf { it != name }
                "street" -> "Straße"
                "locality" -> Search.localityLabel(category)
                "stop" -> category
                else -> null
            }
            return listOfNotNull(what, address.ifBlank { null }).joinToString(" · ")
        }
}

/** A place the user saved: its name and where it is. */
data class SavedPlace(val name: String, val lat: Double, val lon: Double)

/** A town or city the search can be limited to. */
data class City(val name: String, val lat: Double, val lon: Double)

/** A favourite in the "Wo?" list: a whole town (district null) or one district of it. */
data class WhereFav(val town: City, val district: District? = null) {
    val label get() = if (district == null) "Ganz ${town.name}" else "${town.name} › ${district.name}"
    fun line() = listOf(town.name, town.lat, town.lon, district?.name ?: "", district?.lat ?: 0.0, district?.lon ?: 0.0, district?.radius ?: 0.0)
        .joinToString("|") { it.toString().replace("|", " ").replace("\n", " ") }

    companion object {
        fun parse(line: String): WhereFav? {
            val f = line.split("|")
            if (f.size < 7) return null
            val town = City(f[0], f[1].toDoubleOrNull() ?: return null, f[2].toDoubleOrNull() ?: return null)
            val d = if (f[3].isBlank()) null else District(f[3], f[4].toDoubleOrNull() ?: return null, f[5].toDoubleOrNull() ?: return null, f[6].toDoubleOrNull() ?: return null)
            return WhereFav(town, d)
        }
    }
}

/** What the search mask looks for. */
enum class Kind(val label: String) { ALL("Alles"), STREET("Straße"), PLACE("Ort"), TOWN("Stadt"), STOP("Haltestelle") }

/** A district of a town: its middle and about how far it reaches. */
data class District(val name: String, val lat: Double, val lon: Double, val radius: Double)

/**
 * Where the search mask looks: around (lat, lon) within [radius] metres
 * (null: everywhere, nearest first), inside [box] (south, west, north,
 * east) when set. [town] is the town it belongs to.
 */
data class Area(
    val type: String,
    val label: String,
    val lat: Double,
    val lon: Double,
    val radius: Double?,
    val town: City?,
    val box: List<Double>? = null,
) {
    fun holds(pLat: Double, pLon: Double): Boolean = when {
        box != null -> pLat in box[0]..box[2] && pLon in box[1]..box[3]
        type == "district" && radius != null -> Search.metres(lat, lon, pLat, pLon) <= radius * 1.2
        else -> true
    }

    companion object {
        const val TOWN = "town"
        const val DISTRICT = "district"
        const val VIEW = "view"
        const val EVERYWHERE = "all"

        fun town(c: City) = Area(TOWN, c.name, c.lat, c.lon, 15_000.0, c)
        fun district(town: City, d: District) = Area(DISTRICT, "${town.name} › ${d.name}", d.lat, d.lon, d.radius, town)

        /** The map's view; box = south, west, north, east. */
        fun view(box: List<Double>, town: City?): Area {
            val lat = (box[0] + box[2]) / 2
            val lon = (box[1] + box[3]) / 2
            return Area(VIEW, "Hier auf der Karte", lat, lon, Search.metres(lat, lon, box[2], box[3]), town, box)
        }

        fun everywhere(lat: Double, lon: Double, town: City?) = Area(EVERYWHERE, "Überall", lat, lon, null, town)
    }
}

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
        Category("Park", listOf("park")),
        Category("Tanken", listOf("fuel", "charging")),
        Category("Parken", listOf("parking")),
        Category("Toiletten", listOf("toilets")),
        Category("Kultur", listOf("culture", "sight")),
        Category("Hotels", listOf("hotel", "guest_house", "hostel")),
    )

    fun label(category: String?) = Labels.of(category)

    fun localityLabel(place: String?) = when (place) {
        "city" -> "Stadt"
        "town" -> "Stadt"
        "village" -> "Dorf"
        "suburb" -> "Stadtteil"
        "quarter", "neighbourhood" -> "Viertel"
        "hamlet" -> "Weiler"
        else -> "Ort"
    }

    /** Open search files by region, each with the file version it was opened at. */
    private val open = HashMap<String, Pair<String, SQLiteDatabase?>>()

    fun file(context: Context, region: String): File? =
        File(Packages.dir(context, region), "search.sqlite").takeIf { it.isFile && it.length() > 0 }

    /** The search file of the region the map shows now. */
    internal fun db(context: Context): SQLiteDatabase? = dbFor(context, Prefs.region(context))

    /** True when a place or street name in the package holds this folded word (packages from schema 2). */
    fun imNamen(context: Context, lat: Double, lon: Double, f: String): Boolean {
        val db = dbAt(context, lat, lon) ?: return false
        if (schema(db) < 2) return false
        return runCatching { db.rawQuery("SELECT 1 FROM word WHERE w = ? LIMIT 1", arrayOf(f)).use { it.moveToFirst() } }.getOrDefault(false)
    }

    /** The search file of the region holding this point (or the shown one). */
    internal fun dbAt(context: Context, lat: Double, lon: Double): SQLiteDatabase? =
        dbFor(context, Regions.at(context, lat, lon) ?: Prefs.region(context))

    @Synchronized
    internal fun dbFor(context: Context, region: String): SQLiteDatabase? {
        val file = file(context, region) ?: return null
        val path = file.absolutePath
        val stamp = "$path:${file.lastModified()}"
        open[region]?.takeIf { it.first == stamp }?.let { return it.second }
        open[region]?.second?.close()
        val db = runCatching {
            SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        }.getOrNull()
        open[region] = stamp to db
        return db
    }

    /** Every region on the phone with a search file. */
    private fun allRegions(context: Context): List<String> {
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "regions")
        return root.listFiles()?.filter { File(it, "search.sqlite").isFile }?.map { it.name } ?: emptyList()
    }

    fun available(context: Context) = file(context, Prefs.region(context)) != null || allRegions(context).isNotEmpty()

    /**
     * Transit stops whose name holds every word, within about 40 km, transfer
     * points joined: train stations first, then S/U-Bahn, tram, bus, each by
     * distance. [category] carries what stops there and its lines.
     */
    fun stops(context: Context, query: String, lat: Double, lon: Double, limit: Int = 12, radius: Double? = 40_000.0): List<Place> {
        val words = terms(query).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val db = dbAt(context, lat, lon) ?: return emptyList()
        val d = (radius ?: 150_000.0) / 111_000.0
        val raw = runCatching {
            db.rawQuery(
                "SELECT name, kind, lines, lat, lon FROM stop WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND " +
                    words.joinToString(" AND ") { "lower(name) LIKE ?" } + " LIMIT 400",
                (listOf((lat - d).toString(), (lat + d).toString(), (lon - d * 1.6).toString(), (lon + d * 1.6).toString()) +
                    words.map { "%$it%" }).toTypedArray(),
            ).use { c ->
                val out = ArrayList<Stop>()
                while (c.moveToNext()) {
                    out += Stop(c.getString(0), listOf(c.getString(1)), c.getString(2)?.split(";")?.filter { it.isNotBlank() } ?: emptyList(), c.getDouble(3), c.getDouble(4))
                }
                out
            }
        }.getOrDefault(emptyList()) // a package from before the stop table
        return MapLayers.join(raw)
            .map { it to metres(lat, lon, it.lat, it.lon) }
            .sortedWith(compareBy({ !it.first.name.lowercase().startsWith(words[0]) }, { it.first.rank }, { it.second }))
            .take(limit)
            .mapIndexed { i, (st, dist) ->
                val lines = st.lines.take(6).joinToString(", ")
                Place(-2_000_000L - i, "stop", st.name, st.kindText + if (lines.isNotEmpty()) " · $lines" else "", null, null, null, null, st.lat, st.lon, dist)
            }
    }

    /** The nearest city or town to a point (within 25 km), from the region holding it. */
    fun nearestTown(context: Context, lat: Double, lon: Double): City? {
        val db = dbAt(context, lat, lon) ?: return null
        val near = localitiesAround(db, lat, lon, 8_000.0, listOf("city", "town"))
            .ifEmpty { localitiesAround(db, lat, lon, 25_000.0, listOf("city", "town")) }
        return near.map { it.second }.minByOrNull { metres(lat, lon, it.lat, it.lon) }
    }

    /** True when the shown region's search file has transit stops (built after they were added). */
    fun hasStops(context: Context): Boolean {
        val db = db(context) ?: return false
        return runCatching {
            db.rawQuery("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'stop'", null).use { it.moveToFirst() && it.getInt(0) > 0 }
        }.getOrDefault(false)
    }

    /** Words as FTS prefix terms; "strasse" also finds "Straße". */
    private fun terms(query: String): List<String> =
        query.lowercase()
            .replace("strasse", "straße").replace("str.", "str")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    /** Text search, nearest to (lat, lon) first. With [radius] (metres) only places inside that box around (lat, lon). */
    /** The newest search's cancel switch: a new search stops the one before it. */
    private val latest = HashMap<String, android.os.CancellationSignal>()
    private val signal = ThreadLocal<android.os.CancellationSignal?>()

    private fun query(db: SQLiteDatabase, sql: String, args: Array<String>?): Cursor = db.rawQuery(sql, args, signal.get())

    /**
     * Text search around (lat, lon), [radius] metres, in the search town
     * [townName]. Towns come first; a search that is only a town's name
     * shows the towns and what is named so, without going through every
     * address of that town (slow, and no help).
     */
    fun find(context: Context, query: String, lat: Double, lon: Double, radius: Double? = null, limit: Int = 40, townName: String? = null, from: String = "map"): List<Place> =
        cancellable(from) { findNow(context, query, lat, lon, radius, limit, townName) }

    /**
     * Runs a search that a newer one from the same field ([from]: the map's
     * search, the route picker) stops; a stopped search gives nothing.
     */
    private fun cancellable(from: String, block: () -> List<Place>): List<Place> {
        val mine = android.os.CancellationSignal()
        synchronized(latest) { latest[from]?.cancel(); latest[from] = mine }
        signal.set(mine)
        return try {
            block().distinctBy { it.id }
        } catch (e: android.os.OperationCanceledException) {
            emptyList()
        } finally {
            signal.set(null)
        }
    }

    /**
     * The search mask: looks only for [kind] in [area]. A street's house
     * number comes in [number]. "Alles" in the map's own town is [find].
     */
    fun findMasked(context: Context, kind: Kind, query: String, number: String, area: Area, limit: Int = 60, from: String = "map"): List<Place> = cancellable(from) {
        val words = terms(query)
        val found = if (words.isEmpty()) emptyList() else when (kind) {
            Kind.ALL -> findNow(context, query, area.lat, area.lon, area.radius, limit, area.town?.name)
            Kind.STREET -> {
                val text = (query + " " + terms(number).joinToString(" ")).trim()
                dbAt(context, area.lat, area.lon)
                    ?.let { findIn(it, text, area.lat, area.lon, area.radius, limit, kinds = setOf("street", "address"), streetWords = true) }
                    ?: emptyList()
            }
            Kind.PLACE -> {
                val ids = categoryFor(query)
                val byKind = if (ids.isEmpty()) emptyList() else {
                    val radii = area.radius?.let { listOf(it) } ?: listOf(2_000.0, 10_000.0, 30_000.0)
                    var hits = emptyList<Place>()
                    for (r in radii) {
                        hits = nearby(context, ids, area.lat, area.lon, radius = r, limit = 300)
                        if (hits.size >= 10) break
                    }
                    hits
                }
                val named = dbAt(context, area.lat, area.lon)
                    ?.let { altHits(it, query, area.lat, area.lon, area.radius, 10) + findIn(it, query, area.lat, area.lon, area.radius, limit, namesOnly = true, kinds = setOf("poi")) }
                    ?.distinctBy { it.id }
                    ?: emptyList()
                byKind + named.filter { n -> byKind.none { it.id == n.id } }.sortedBy { it.distance }
            }
            Kind.TOWN -> {
                val here = Regions.at(context, area.lat, area.lon) ?: Prefs.region(context)
                townsNamed(context, words, here, area.lat, area.lon, TOWN_KINDS, take = 30)
            }
            Kind.STOP -> stops(context, query, area.lat, area.lon, limit = 30, radius = area.radius)
        }
        if (kind == Kind.ALL || kind == Kind.TOWN) found else found.filter { area.holds(it.lat, it.lon) }
    }

    /** Localities the town mask finds, in this order. */
    private val TOWN_KINDS = listOf("city", "town", "suburb", "village", "quarter", "neighbourhood")

    /** The index categories a typed word means ("fitn" → gym, sport, swimming), or none. */
    internal fun categoryFor(query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.length < 3) return emptyList()
        // "Fitn" and "Fitness" mean the button; "Barbarossaplatz" is no bar.
        fun means(label: String) = label.lowercase().let { it.startsWith(q) || q.startsWith("$it ") }
        val fromButtons = CATEGORIES.filter { means(it.label) }.flatMap { it.ids }
        val fromLabels = Labels.MAP.filter { (_, l) -> means(l) }.keys
        return (fromButtons + fromLabels).distinct()
    }

    /**
     * The districts (Stadtteile) of a town, by name: the index's suburbs
     * near it that lie nearer to it than to another town (a city counts
     * double). Each gets a radius: half the way to the next district,
     * 800 m to 3 km. Quarters when a town has no suburbs.
     */
    fun districts(context: Context, town: City): List<District> {
        val db = dbAt(context, town.lat, town.lon) ?: return emptyList()
        return districtsOf(town, localitiesAround(db, town.lat, town.lon, 20_000.0, listOf("city", "town", "suburb", "quarter")))
    }

    /** [districts] without the database: rows are (category, place). */
    internal fun districtsOf(town: City, rows: List<Pair<String, City>>): List<District> {
        val towns = rows.filter { it.first == "city" || it.first == "town" }
        fun ours(p: City): Boolean {
            val nearest = towns.minByOrNull { (cat, t) -> metres(p.lat, p.lon, t.lat, t.lon) / if (cat == "city") 2 else 1 } ?: return true
            return nearest.second.name == town.name && metres(nearest.second.lat, nearest.second.lon, town.lat, town.lon) < 5000
        }
        val suburbs = rows.filter { it.first == "suburb" }.map { it.second }.filter(::ours)
        val picked = suburbs.ifEmpty { rows.filter { it.first == "quarter" }.map { it.second }.filter(::ours) }
            .distinctBy { it.name }
        return picked.map { p ->
            val next = picked.filter { it !== p }.minOfOrNull { metres(p.lat, p.lon, it.lat, it.lon) }
            District(p.name, p.lat, p.lon, ((next ?: 4000.0) / 2).coerceIn(800.0, 3000.0))
        }.sortedBy { it.name }
    }

    private fun findNow(context: Context, query: String, lat: Double, lon: Double, radius: Double?, limit: Int, townName: String?): List<Place> {
        val here = Regions.at(context, lat, lon) ?: Prefs.region(context)
        val db = dbFor(context, here)
        val words = terms(query)
        if (words.isEmpty()) return emptyList()
        val noNumber = words.none { it.first().isDigit() }
        val towns = if (noNumber) townsNamed(context, words, here, lat, lon) else emptyList()
        val whole = words.joinToString(" ")
        val exact = towns.filter { terms(it.name ?: "").joinToString(" ") == whole }
        // Words that are the search town's name (or its start, while typing) match
        // every address there through its city: left out of the address search.
        val town = townName?.let { terms(it) } ?: emptyList()
        val rest = words.filterNot { w -> w.length >= 3 && town.any { it.startsWith(w) } }
        if (exact.isNotEmpty() || rest.isEmpty()) {
            val named = db?.let { findIn(it, whole, lat, lon, radius, limit, namesOnly = true) } ?: emptyList()
            return (exact + towns.filter { it !in exact }) + named
        }
        val text = rest.joinToString(" ")
        var local = db?.let { findIn(it, text, lat, lon, radius, limit) } ?: emptyList()
        // Another name it goes by ("BER", "Hbf"): first.
        val alt = db?.let { altHits(it, text, lat, lon, radius?.let { r -> r * 4 }, 10) } ?: emptyList()
        local = alt + local.filter { l -> alt.none { it.id == l.id } }
        // Little in the town: look further, first around it (60 km), then everywhere, nearest first.
        if (db != null && radius != null && local.size < 3) {
            val wider = findIn(db, text, lat, lon, radius * 4, limit).ifEmpty { findIn(db, text, lat, lon, null, limit) }
            local = local + wider.filter { w -> local.none { it.id == w.id } }
        }
        // "Kurfürstendamm 10, Berlin" or "Hannover Lister Meile": a town named in the
        // search looks there, whatever town the search is set to. Its hits come first.
        townInQuery(context, query, lat, lon)?.let { (t, r) ->
            if (metres(t.lat, t.lon, lat, lon) > 3000) {
                val there = dbAt(context, t.lat, t.lon)?.let { findIn(it, r, t.lat, t.lon, 15_000.0, limit) } ?: emptyList()
                val offset = if (Regions.at(context, t.lat, t.lon) == here) 0L else -5_000_000L
                local = there.map { it.copy(id = it.id + offset) } + local.filter { l -> there.none { it.id == l.id } }
            }
        }
        val known = local.filter { it.kind == "locality" }
        return towns.filter { t -> known.none { it.name == t.name && metres(it.lat, it.lon, t.lat, t.lon) < 5000 } } + local
    }

    /** Cities and towns whose name starts with the words, from every package; cities first, then the nearer. */
    private fun townsNamed(
        context: Context,
        words: List<String>,
        here: String,
        lat: Double,
        lon: Double,
        categories: List<String> = listOf("city", "town"),
        take: Int = 6,
    ): List<Place> =
        allRegions(context).flatMap { r ->
            val db = dbFor(context, r) ?: return@flatMap emptyList()
            runCatching {
                // Through the text index, name column only: fast also for all of Germany.
                query(
                    db,
                    "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                        "FROM place_search s JOIN place p ON p.id = s.docid WHERE place_search MATCH ? " +
                        "AND p.kind = 'locality' AND p.category IN (${categories.joinToString(",") { "'$it'" }}) LIMIT ${take * 10}",
                    arrayOf(words.joinToString(" ") { "name:$it*" }),
                ).use { read(it, lat, lon) }
            }.onFailure { if (it is android.os.OperationCanceledException) throw it }.getOrDefault(emptyList())
                .map { if (r == here) it else it.copy(id = -1000 - it.id) } // ids of another file must not clash
        }
            .sortedWith(compareBy({ categories.indexOf(it.category) }, { it.distance }))
            .distinctBy { "${it.name}:${(it.lat * 20).toInt()}:${(it.lon * 20).toInt()}" }
            .take(take)

    /**
     * A town at the end or the start of the search ("…, Berlin", "Berlin …"),
     * up to three words long, and the rest of the search. Null when none fits
     * or nothing else was typed.
     */
    internal fun townInQuery(context: Context, query: String, lat: Double, lon: Double): Pair<City, String>? {
        val words = query.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (words.size < 2) return null
        val tries = ArrayList<Pair<List<String>, List<String>>>()
        for (k in minOf(3, words.size - 1) downTo 1) tries += words.takeLast(k) to words.dropLast(k)
        for (k in minOf(3, words.size - 1) downTo 1) tries += words.take(k) to words.drop(k)
        for ((name, rest) in tries) {
            if (name.any { it.first().isDigit() }) continue
            val wanted = name.joinToString(" ").lowercase()
            val found = allRegions(context).flatMap { r ->
                val db = dbFor(context, r) ?: return@flatMap emptyList()
                runCatching {
                    query(
                        db,
                        "SELECT p.name, p.category, p.lat, p.lon FROM place_search s JOIN place p ON p.id = s.docid " +
                            "WHERE place_search MATCH ? AND p.kind = 'locality' AND p.category IN ('city', 'town', 'village') LIMIT 200",
                        arrayOf(terms(wanted).joinToString(" ") { "name:$it" }),
                    ).use { c ->
                        val out = ArrayList<Triple<City, Int, Double>>()
                        while (c.moveToNext()) {
                            if (c.getString(0).lowercase() != wanted) continue
                            val city = City(c.getString(0), c.getDouble(2), c.getDouble(3))
                            val rank = when (c.getString(1)) { "city" -> 0; "town" -> 1; else -> 2 }
                            out += Triple(city, rank, metres(lat, lon, city.lat, city.lon))
                        }
                        out
                    }
                }.onFailure { if (it is android.os.OperationCanceledException) throw it }.getOrDefault(emptyList())
            }
            // The biggest of that name, the nearer one when two are alike.
            val best = found.minWithOrNull(compareBy({ it.second }, { it.third }))?.first ?: continue
            return best to rest.joinToString(" ")
        }
        return null
    }

    private fun findIn(
        db: SQLiteDatabase,
        query: String,
        lat: Double,
        lon: Double,
        radius: Double?,
        limit: Int,
        namesOnly: Boolean = false,
        /** Only these kinds (street, address, poi, locality); null for all. */
        kinds: Set<String>? = null,
        /** Every word that is no house number must be in the street's name (the street mask). */
        streetWords: Boolean = false,
    ): List<Place> {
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
        val match = words.joinToString(" ") { if (houseNumber.matches(it)) "housenumber:$it*" else if (namesOnly) "name:$it*" else "$it*" }
        // Typed text finds streets, places and addresses. Shops and the like only
        // when their own name fits, not when they stand in a matching street.
        val poiName = words.joinToString(" AND ") { "lower(p.name) LIKE ?" }
        // The kinds are fixed words of this file, safe to inline.
        val kindClause = kinds?.let { k -> " AND p.kind IN (${k.joinToString(",") { "'$it'" }})" } ?: ""
        val streetOnly = if (streetWords) words.filterNot { houseNumber.matches(it) } else emptyList()
        val streetClause = streetOnly.joinToString("") { " AND lower(coalesce(p.street, p.name, '')) LIKE ?" }
        val extra = kindClause + streetClause
        val extraArgs = streetOnly.map { "%$it%" }
        val found = try {
            query(
                db,
                "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                    "FROM place_search s JOIN place p ON p.id = s.docid WHERE place_search MATCH ?$box " +
                    "AND (p.kind <> 'poi' OR ($poiName))$extra ORDER BY $order LIMIT $limit",
                (listOf(match) + words.map { "%$it%" } + extraArgs).toTypedArray(),
            ).use { read(it, lat, lon) }
        } catch (e: Exception) {
            if (e is android.os.OperationCanceledException) throw e
            // Should FTS fail on this phone, search plainly (slower).
            val like = words.map { "%$it%" }
            val where = like.joinToString(" AND ") { "(lower(p.name) LIKE ? OR lower(p.street) LIKE ? OR p.housenumber LIKE ? OR p.postcode LIKE ?)" } +
                " AND (p.kind <> 'poi' OR ($poiName))"
            query(
                db,
                "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                    "FROM place p WHERE $where$box$extra ORDER BY $order LIMIT $limit",
                (like.flatMap { listOf(it, it, it, it) } + words.map { "%$it%" } + extraArgs).toTypedArray(),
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

    /**
     * Cities, towns and villages whose name starts with the typed words,
     * biggest first, from every package. Through the text index: a plain
     * LIKE went through every row of the Germany package and held up every
     * other search meanwhile. Nothing typed, nothing listed.
     */
    fun cities(context: Context, filter: String, limit: Int = 60): List<City> {
        val words = terms(filter)
        if (words.isEmpty()) return emptyList()
        val all = ArrayList<Pair<City, Int>>()
        for (r in allRegions(context)) {
            val db = dbFor(context, r) ?: continue
            runCatching {
                db.rawQuery(
                    "SELECT p.name, p.lat, p.lon, p.category FROM place_search s JOIN place p ON p.id = s.docid " +
                        "WHERE place_search MATCH ? AND p.kind = 'locality' AND p.category IN ('city', 'town', 'village') LIMIT 400",
                    arrayOf(words.joinToString(" ") { "name:$it*" }),
                ).use { c ->
                    while (c.moveToNext()) {
                        val rank = when (c.getString(3)) { "city" -> 0; "town" -> 1; else -> 2 }
                        all += City(c.getString(0), c.getDouble(1), c.getDouble(2)) to rank
                    }
                }
            }
        }
        val out = ArrayList<City>()
        for ((c, _) in all.sortedWith(compareBy<Pair<City, Int>> { it.second }.thenBy { it.first.name.length }.thenBy { it.first.name })) {
            if (out.none { it.name == c.name && metres(it.lat, it.lon, c.lat, c.lon) < 5000 }) out += c
        }
        return out.take(limit)
    }

    /** The city, town or village of exactly this name ("Köln", "koln"), the biggest; null when none. */
    fun townNamed(context: Context, name: String): City? {
        val want = Words.fold(name.trim())
        if (want.length < 2) return null
        return cities(context, name, limit = 20).firstOrNull { Words.fold(it.name) == want }
    }

    /** The grid cells (as in the packager) within about [radius] metres of a point. */
    internal fun cellsAround(lat: Double, lon: Double, radius: Double): List<Long> {
        val dLat = radius / 111_000.0
        val dLon = radius / (111_000.0 * cos(lat * PI / 180))
        val cells = ArrayList<Long>()
        var y = floor((lat - dLat) * CELL).toLong()
        while (y <= floor((lat + dLat) * CELL).toLong()) {
            var x = floor((lon - dLon) * CELL).toLong()
            while (x <= floor((lon + dLon) * CELL).toLong()) {
                cells += y * 100000 + x
                x++
            }
            y++
        }
        return cells
    }

    /** Localities of these kinds near a point, through the grid's index: (category, place). */
    private fun localitiesAround(db: SQLiteDatabase, lat: Double, lon: Double, radius: Double, categories: List<String>): List<Pair<String, City>> =
        runCatching {
            db.rawQuery(
                "SELECT name, category, lat, lon FROM place WHERE cell IN (${cellsAround(lat, lon, radius).joinToString(",")}) " +
                    "AND category IN (${categories.joinToString(",") { "?" }}) AND kind = 'locality'",
                categories.toTypedArray(),
            ).use { c ->
                val out = ArrayList<Pair<String, City>>()
                while (c.moveToNext()) out += c.getString(1) to City(c.getString(0), c.getDouble(2), c.getDouble(3))
                out
            }
        }.getOrDefault(emptyList())

    /** Places of these categories within about [radius] metres, nearest first. */
    fun nearby(context: Context, ids: List<String>, lat: Double, lon: Double, radius: Double = 1500.0, limit: Int = 60): List<Place> {
        val db = dbAt(context, lat, lon) ?: return emptyList()
        val cells = cellsAround(lat, lon, radius)
        val sql = "SELECT id, kind, name, category, street, housenumber, postcode, city, lat, lon FROM place " +
            "WHERE cell IN (${cells.joinToString(",")}) AND category IN (${ids.joinToString(",") { "?" }}) AND kind = 'poi'"
        return db.rawQuery(sql, ids.toTypedArray()).use { read(it, lat, lon) }
            .filter { it.distance <= radius }
            .sortedBy { it.distance }
            .take(limit)
    }

    /** One place by its row id (a symbol tapped on the map). */
    fun byId(context: Context, id: Long, lat: Double, lon: Double): Place? {
        val db = dbAt(context, lat, lon) ?: return null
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

    /** Categories every package has; the others came with schema 2. */
    private val SCHEMA1 = setOf(
        "bar", "cafe", "restaurant", "fast_food", "gym", "sport", "swimming", "supermarket", "bakery", "kiosk",
        "drugstore", "pharmacy", "doctor", "hospital", "atm", "bank", "fuel", "charging", "parking", "bike_rental",
        "toilets", "post", "culture", "hotel", "sight", "park", "station",
    )

    private val schemas = java.util.WeakHashMap<SQLiteDatabase, Int>()

    /** The package's schema: 2 has cuisines, other names, places without a name and the word list. */
    @Synchronized
    internal fun schema(db: SQLiteDatabase): Int = schemas.getOrPut(db) {
        runCatching {
            db.rawQuery("SELECT value FROM meta WHERE key = 'schema'", null).use { if (it.moveToFirst()) it.getString(0).toIntOrNull() else null }
        }.getOrNull() ?: 1
    }

    private val cuisineCache = java.util.WeakHashMap<SQLiteDatabase, List<String>>()

    /** The package's 150 most frequent cuisines (for the local AI's list); empty for older packages. */
    @Synchronized
    fun topCuisines(context: Context, lat: Double, lon: Double): List<String> {
        val db = dbAt(context, lat, lon) ?: return emptyList()
        if (schema(db) < 2) return emptyList()
        return cuisineCache.getOrPut(db) {
            runCatching {
                db.rawQuery("SELECT value FROM tag WHERE key = 'cuisine' GROUP BY value ORDER BY count(*) DESC LIMIT 150", null).use { c ->
                    val out = ArrayList<String>()
                    while (c.moveToNext()) out += c.getString(0)
                    out
                }
            }.getOrDefault(emptyList())
        }
    }

    /** True when the package around this point is new enough for the overviews' new kinds. */
    fun hasExtras(context: Context, lat: Double, lon: Double): Boolean = dbAt(context, lat, lon)?.let { schema(it) >= 2 } ?: false

    /** Places whose other name ("BER", "Hbf") holds every word, nearest first. Empty for older packages. */
    private fun altHits(db: SQLiteDatabase, query: String, lat: Double, lon: Double, radius: Double?, limit: Int): List<Place> {
        if (schema(db) < 2) return emptyList()
        val words = terms(query).filter { !it.first().isDigit() }
        if (words.isEmpty() || words.joinToString("").length < 2) return emptyList()
        val k = cos(lat * PI / 180)
        val box = radius?.let { r ->
            val dLat = r / 111_000.0
            val dLon = r / (111_000.0 * k)
            " AND p.lat BETWEEN ${lat - dLat} AND ${lat + dLat} AND p.lon BETWEEN ${lon - dLon} AND ${lon + dLon}"
        } ?: ""
        return runCatching {
            query(
                db,
                "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon " +
                    "FROM alt_search a JOIN place p ON p.id = a.docid WHERE alt_search MATCH ?$box " +
                    "ORDER BY ((p.lat - $lat) * (p.lat - $lat) + (p.lon - $lon) * (p.lon - $lon) * ${k * k}) LIMIT $limit",
                arrayOf(words.joinToString(" ") { "$it*" }),
            ).use { read(it, lat, lon) }
        }.onFailure { if (it is android.os.OperationCanceledException) throw it }.getOrDefault(emptyList())
            .let { withAlso(db, it) }
    }

    /** Fills in the other names of the places (for "auch „BER“" in the lists). */
    private fun withAlso(db: SQLiteDatabase, places: List<Place>): List<Place> {
        if (places.isEmpty() || schema(db) < 2) return places
        val ids = places.filter { it.id > 0 }.map { it.id }
        if (ids.isEmpty()) return places
        val also = HashMap<Long, MutableList<String>>()
        runCatching {
            db.rawQuery("SELECT place, value FROM tag WHERE key = 'alt' AND place IN (${ids.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) also.getOrPut(c.getLong(0)) { ArrayList() } += c.getString(1)
            }
        }
        return places.map { p -> also[p.id]?.let { p.copy(also = it.take(3)) } ?: p }
    }

    /** Ids of the places among [ids] that have this tag. */
    private fun tagged(db: SQLiteDatabase, ids: List<Long>, key: String, value: String): Set<Long> {
        if (ids.isEmpty() || schema(db) < 2) return emptySet()
        return runCatching {
            db.rawQuery("SELECT place FROM tag WHERE key = ? AND value = ? AND place IN (${ids.joinToString(",")})", arrayOf(key, value)).use { c ->
                val out = HashSet<Long>()
                while (c.moveToNext()) out += c.getLong(0)
                out
            }
        }.getOrDefault(emptySet())
    }

    /**
     * Places for an overview or a search like "italienisch essen": the kinds,
     * cuisines and features of [s] around (lat, lon), nearest first. Looks
     * further step by step ([radii]) until it has [enough]. A cuisine also
     * counts when the name says it ("Pizzeria Roma" without a cuisine tag).
     * Older packages know only the first categories and no cuisines.
     */
    fun kinds(
        context: Context,
        s: OrtSuche,
        lat: Double,
        lon: Double,
        radii: List<Double> = listOf(2_000.0, 10_000.0, 30_000.0),
        enough: Int = 10,
        limit: Int = 150,
        from: String = "overview",
    ): List<Place> = kindsUmkreis(context, s, lat, lon, radii, enough, limit, from).first

    /**
     * [kinds] and how far it looked (metres). A dish comes first ("Spaghetti"
     * in the name), then its cuisine as "vermutlich auch"; a regional cuisine
     * ("Sizilien") first, then the wider one as "ähnlich: …". Nothing found
     * for a named cuisine stays empty: no other places in its stead.
     */
    fun kindsUmkreis(
        context: Context,
        s: OrtSuche,
        lat: Double,
        lon: Double,
        radii: List<Double> = listOf(2_000.0, 10_000.0, 30_000.0),
        enough: Int = 10,
        limit: Int = 150,
        from: String = "overview",
    ): Pair<List<Place>, Double> {
        var used = radii.last()
        val list = cancellable(from) {
            val db = dbAt(context, lat, lon) ?: return@cancellable emptyList()
            val v2 = schema(db) >= 2
            val cats = s.kategorien.filter { v2 || it in SCHEMA1 }
            if (cats.isEmpty() || (!v2 && s.merkmale.isNotEmpty())) return@cancellable emptyList()
            fun search(q: OrtSuche, label: String): List<Place> {
                var hits = emptyList<Place>()
                for (r in radii) {
                    hits = kindsIn(db, v2, q, cats, lat, lon, r, limit)
                    used = r
                    if (hits.size >= enough) break
                }
                return hits.map { it.copy(gruppe = label) }
            }
            val kueche = Kuechen.byId(s.kueche)
            val groups = ArrayList<List<Place>>()
            if (s.gerichtWorte.isNotEmpty()) {
                groups += search(s.copy(kuechen = emptyList(), namensworte = s.gerichtWorte), "")
                if (s.kuechen.isNotEmpty()) groups += search(s.copy(gerichtWorte = emptyList()), "vermutlich auch: " + (kueche?.let { Kuechen.alsText(it) } ?: "ähnliche Küche"))
            } else {
                groups += search(s, "")
            }
            s.aehnlich?.let { p ->
                groups += search(s.copy(kueche = p.id, kuechen = p.osm, namensworte = Words.namensworteFor(p), gerichtWorte = emptyList()), "ähnlich: " + Kuechen.alsText(p))
            }
            var hits = ArrayList<Place>()
            for (g in groups) for (p in g) if (hits.none { it.id == p.id }) hits += p
            if ("airport" in cats) {
                val scheduled = tagged(db, hits.map { it.id }, "feature", "iata")
                hits = ArrayList(hits.sortedBy { it.id !in scheduled })
            }
            withAlso(db, hits)
        }
        return list to used
    }

    /** Cuisines of the places to eat around a point, most frequent first (for "Welche Küche?"). */
    fun cuisinesAround(context: Context, lat: Double, lon: Double, radius: Double = 10_000.0): List<String> {
        val db = dbAt(context, lat, lon) ?: return emptyList()
        if (schema(db) < 2) return emptyList()
        return runCatching {
            db.rawQuery(
                "SELECT t.value, count(*) c FROM place p JOIN tag t ON t.place = p.id WHERE p.cell IN (${cellsAround(lat, lon, radius).joinToString(",")}) " +
                    "AND p.kind = 'poi' AND p.category IN ('restaurant', 'fast_food') AND t.key = 'cuisine' GROUP BY t.value ORDER BY c DESC LIMIT 30",
                null,
            ).use { c ->
                val out = ArrayList<String>()
                while (c.moveToNext()) out += c.getString(0)
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun kindsIn(db: SQLiteDatabase, v2: Boolean, s: OrtSuche, cats: List<String>, lat: Double, lon: Double, radius: Double, limit: Int): List<Place> {
        val k = cos(lat * PI / 180)
        val dLat = radius / 111_000.0
        val dLon = radius / (111_000.0 * k)
        val named = cats.filter { it !in Overviews.SPOTS }
        val args = ArrayList<String>()
        // Near: the grid's cells. Far (airports): one kind's rows by latitude.
        val where = if (radius <= 30_000.0) {
            "p.cell IN (${cellsAround(lat, lon, radius).joinToString(",")})"
        } else {
            "p.lat BETWEEN ${lat - dLat} AND ${lat + dLat} AND p.lon BETWEEN ${lon - dLon} AND ${lon + dLon}"
        }
        val out = ArrayList<Place>()
        if (named.isNotEmpty()) {
            var sql = "SELECT p.id, p.kind, p.name, p.category, p.street, p.housenumber, p.postcode, p.city, p.lat, p.lon FROM place p " +
                "WHERE p.kind = 'poi' AND p.category IN (${named.joinToString(",") { "?" }}) AND $where"
            args += named
            val either = ArrayList<String>()
            if (v2 && s.kuechen.isNotEmpty()) {
                either += "p.id IN (SELECT place FROM tag WHERE key = 'cuisine' AND value IN (${s.kuechen.joinToString(",") { "?" }}))"
                args += s.kuechen
            }
            for (w in s.namensworte) { either += "lower(p.name) LIKE ?"; args += "%${w.lowercase()}%" }
            if (s.kuechen.isNotEmpty() || s.namensworte.isNotEmpty()) {
                if (either.isEmpty()) return emptyList()
                sql += " AND (${either.joinToString(" OR ")})"
            }
            if (v2) for (m in s.merkmale) { sql += " AND p.id IN (SELECT place FROM tag WHERE key = 'feature' AND value = ?)"; args += m }
            for (w in s.suchworte) { sql += " AND lower(p.name) LIKE ?"; args += "%${w.lowercase()}%" }
            out += runCatching { query(db, "$sql LIMIT ${limit * 4}", args.toTypedArray()).use { read(it, lat, lon) } }
                .onFailure { if (it is android.os.OperationCanceledException) throw it }.getOrDefault(emptyList())
        }
        val spots = cats.filter { it in Overviews.SPOTS }
        if (v2 && spots.isNotEmpty() && s.kuechen.isEmpty() && s.suchworte.isEmpty()) {
            val spotWhere = where.replace("p.", "")
            runCatching {
                query(db, "SELECT id, category, lat, lon FROM spot WHERE category IN (${spots.joinToString(",") { "?" }}) AND $spotWhere LIMIT ${limit * 4}", spots.toTypedArray()).use { c ->
                    while (c.moveToNext()) {
                        val cat = c.getString(1)
                        val pLat = c.getDouble(2)
                        val pLon = c.getDouble(3)
                        out += Place(-10_000_000L - c.getLong(0), "poi", Labels.of(cat), cat, null, null, null, null, pLat, pLon, metres(lat, lon, pLat, pLon))
                    }
                }
            }.onFailure { if (it is android.os.OperationCanceledException) throw it }
        }
        return out.filter { it.distance <= radius }.sortedBy { it.distance }.take(limit)
    }

    /**
     * The search with its typos mended ("Pizzaria" → "pizzeria"), from the
     * package's word list and the app's own words. Null when every word is
     * known or nothing close is found. Older packages: the app's words only.
     */
    fun correct(context: Context, query: String, lat: Double, lon: Double): String? {
        val db = dbAt(context, lat, lon)
        val hasWords = db != null && schema(db) >= 2
        val known = Words.known
        var changed = false
        val out = query.trim().split(Regex("\\s+")).map { w ->
            val f = Words.fold(w).trim('.', ',', '!', '?')
            if (f.length < 4 || f.any { it.isDigit() } || f in known || known.any { it.startsWith(f) }) return@map w
            if (hasWords && runCatching {
                    db!!.rawQuery("SELECT 1 FROM word WHERE w >= ? AND w < ? LIMIT 1", arrayOf(f, f + "\uFFFF")).use { it.moveToFirst() }
                }.getOrDefault(true)
            ) return@map w
            val candidates = ArrayList<Pair<String, Int>>()
            known.forEach { candidates += it to 1_000_000 }
            if (hasWords) runCatching {
                val p = f.take(2)
                db!!.rawQuery(
                    "SELECT w, n FROM word WHERE w >= ? AND w < ? AND length(w) BETWEEN ? AND ? LIMIT 30000",
                    arrayOf(p, p + "\uFFFF", (f.length - 2).toString(), (f.length + 2).toString()),
                ).use { c -> while (c.moveToNext()) candidates += c.getString(0) to c.getInt(1) }
            }
            val best = Words.closest(f, candidates) ?: return@map w
            changed = true
            best
        }
        return if (changed) out.joinToString(" ") else null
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
