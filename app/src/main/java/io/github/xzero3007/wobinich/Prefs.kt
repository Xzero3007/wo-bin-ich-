package io.github.xzero3007.wobinich

import android.content.Context
import android.content.SharedPreferences

/** The app's few settings, in plain SharedPreferences. */
object Prefs {
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("wo-bin-ich", Context.MODE_PRIVATE)

    /** The home server's address, e.g. http://192.168.1.10:8088 */
    fun server(context: Context): String = prefs(context).getString("server", "") ?: ""

    fun setServer(context: Context, value: String) {
        var url = value.trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        prefs(context).edit().putString("server", url.trimEnd('/')).apply()
    }

    /** The region shown on the map. */
    fun region(context: Context): String = prefs(context).getString("region", "koeln") ?: "koeln"

    fun setRegion(context: Context, id: String) = prefs(context).edit().putString("region", id).apply()

    /** True when the shown region's map is on the phone. */
    fun hasRegion(context: Context) = Packages.mapFile(context, region(context)) != null

    /** Packages updated by themselves at night (Wi-Fi and charging). On by default. */
    fun nightly(context: Context) = prefs(context).getBoolean("nightly", true)
    fun setNightly(context: Context, on: Boolean) = prefs(context).edit().putBoolean("nightly", on).apply()

    fun hash(context: Context, region: String, file: String): String? =
        prefs(context).getString("hash:$region/$file", null)

    fun setHash(context: Context, region: String, file: String, hash: String) =
        prefs(context).edit().putString("hash:$region/$file", hash).apply()

    /** Follow the position while the app is open (Settings → Pakete). */
    fun alwaysLocate(context: Context): Boolean = prefs(context).getBoolean("always_locate", false)

    fun setAlwaysLocate(context: Context, on: Boolean) = prefs(context).edit().putBoolean("always_locate", on).apply()

    /** Map symbols switched off (transit kinds and place groups); sport and culture start off. */
    fun mapOff(context: Context): Set<String> =
        prefs(context).getStringSet("map_off", null)?.toSet()
            ?: MapLayers.GROUPS.filter { !it.onByDefault }.map { it.id }.toSet()

    fun setMapOff(context: Context, off: Set<String>) = prefs(context).edit().putStringSet("map_off", off).apply()

    /** Spoken directions while navigating; on by default. */
    fun voice(context: Context): Boolean = prefs(context).getBoolean("voice", true)

    fun setVoice(context: Context, on: Boolean) = prefs(context).edit().putBoolean("voice", on).apply()

    /** The places the user saved: buttons that go there without locating. */
    fun places(context: Context): List<SavedPlace> {
        val text = prefs(context).getString("saved_places", "[]") ?: "[]"
        return runCatching {
            val arr = org.json.JSONArray(text)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedPlace(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"))
            }
        }.getOrDefault(emptyList())
    }

    private fun writePlaces(context: Context, list: List<SavedPlace>) {
        val arr = org.json.JSONArray()
        list.forEach { arr.put(org.json.JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon)) }
        prefs(context).edit().putString("saved_places", arr.toString()).apply()
    }

    fun addPlace(context: Context, place: SavedPlace) {
        val list = places(context).filterNot { Search.metres(it.lat, it.lon, place.lat, place.lon) < 5 }
        writePlaces(context, list + place)
    }

    /** Gives a saved place a new name; it keeps its spot in the list. */
    fun renamePlace(context: Context, place: SavedPlace, name: String) {
        val clean = name.trim().ifBlank { return }
        writePlaces(context, places(context).map { if (it == place) it.copy(name = clean) else it })
    }

    fun removePlace(context: Context, place: SavedPlace) =
        writePlaces(context, places(context).filterNot { it.name == place.name && it.lat == place.lat && it.lon == place.lon })

    /** What the search mask looked for last (Kind's name). */
    fun searchKind(context: Context): Kind =
        runCatching { Kind.valueOf(prefs(context).getString("search_kind", null) ?: "ALL") }.getOrDefault(Kind.ALL)

    fun setSearchKind(context: Context, k: Kind) = prefs(context).edit().putString("search_kind", k.name).apply()

    /** Favourite "where"s: a whole town, or one of its districts. Kept only on this phone. */
    fun whereFavs(context: Context): List<WhereFav> =
        (prefs(context).getString("where_favs", null) ?: "").lines().mapNotNull { WhereFav.parse(it) }

    fun setWhereFavs(context: Context, favs: List<WhereFav>) =
        prefs(context).edit().putString("where_favs", favs.joinToString("\n") { it.line() }).apply()

    /** The town the address search is limited to. Köln at first. */
    fun city(context: Context): City {
        val p = prefs(context)
        return City(
            p.getString("city_name", "Köln") ?: "Köln",
            p.getFloat("city_lat", 50.9375f).toDouble(),
            p.getFloat("city_lon", 6.9603f).toDouble(),
        )
    }

    fun setCity(context: Context, c: City) =
        prefs(context).edit()
            .putString("city_name", c.name)
            .putFloat("city_lat", c.lat.toFloat())
            .putFloat("city_lon", c.lon.toFloat())
            .apply()

    /** The last map view: latitude, longitude, zoom. Köln's centre at first. */
    fun camera(context: Context): Triple<Double, Double, Double> {
        val p = prefs(context)
        return Triple(
            p.getFloat("lat", 50.9375f).toDouble(),
            p.getFloat("lon", 6.9603f).toDouble(),
            p.getFloat("zoom", 12f).toDouble(),
        )
    }

    fun setCamera(context: Context, lat: Double, lon: Double, zoom: Double) =
        prefs(context).edit()
            .putFloat("lat", lat.toFloat())
            .putFloat("lon", lon.toFloat())
            .putFloat("zoom", zoom.toFloat())
            .apply()
}
