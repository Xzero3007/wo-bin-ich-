package io.github.xzero3007.wobinich

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** How a route is travelled. [costing] is Valhalla's name; transit is asked online. */
enum class Mode(val label: String, val costing: String?) {
    FOOT("Zu Fuß", "pedestrian"),
    BIKE("Rad", "bicycle"),
    CAR("Auto", "auto"),
    TRANSIT("Bus & Bahn", null),
}

/** One turn of a route, in Valhalla's German words. */
data class Maneuver(
    val instruction: String,
    /** Said shortly before the turn ("Biegen Sie rechts ab auf die …"). */
    val verbalPre: String,
    /** Said some way ahead ("Biegen Sie rechts ab."); may be empty. */
    val verbalAlert: String,
    /** Metres of this maneuver's stretch. */
    val length: Double,
    /** Index into the route's line where the turn is. */
    val begin: Int,
    /** Valhalla's maneuver type; 4, 5, 6 are the arrival. */
    val type: Int,
)

/** A route the phone worked out by itself. */
data class Route(
    val mode: Mode,
    val line: List<Pt>,
    val maneuvers: List<Maneuver>,
    /** Metres. */
    val length: Double,
    /** Seconds. */
    val time: Double,
)

/**
 * Offline routing on the phone: Valhalla reads the region's routing.tar
 * from the home server's package. No network is used.
 */
object Router {
    private var valhalla: Valhalla? = null
    private var openStamp: String? = null

    fun file(context: Context, region: String = Prefs.region(context)): File? =
        File(Packages.dir(context, region), "routing.tar").takeIf { it.isFile && it.length() > 0 }


    /** One engine kept open (it maps the tiles once); opened again only when the file changed. */
    @Synchronized
    private fun engine(context: Context, region: String): Valhalla {
        val f = file(context, region) ?: throw RouteError("Das Routing-Paket fehlt auf dem Handy. Lade es unter Pakete.")
        val stamp = "${f.absolutePath}:${f.lastModified()}"
        valhalla?.takeIf { stamp == openStamp }?.let { return it }
        valhalla?.close()
        valhalla = null
        val config = ValhallaConfigFactory.usingTileExtract(f.absolutePath)
        return Valhalla(context.applicationContext, config).also {
            valhalla = it
            openStamp = stamp
        }
    }

    /** Works out a route; runs on a background thread (it reads tiles). */
    @Synchronized
    fun route(context: Context, from: Pt, to: Pt, mode: Mode): Route {
        val costing = mode.costing ?: throw RouteError("Bus und Bahn werden online gesucht.")
        val request = JSONObject()
            .put("locations", JSONArray().put(point(from)).put(point(to)))
            .put("costing", costing)
            .put("directions_options", JSONObject().put("language", "de-DE").put("units", "kilometers"))
        val raw = try {
            // The smallest region on the phone holding start and destination.
            engine(context, regionFor(context, from, to)).routeRaw(request.toString())
        } catch (e: RouteError) {
            throw e
        } catch (e: Exception) {
            throw RouteError(explain(e))
        }
        return parse(raw, mode)
    }

    /**
     * The smallest region on the phone whose routing file is there and holds
     * start and destination; a map loaded without its routing file yet (a
     * download still running) does not count.
     */
    private fun regionFor(context: Context, from: Pt, to: Pt): String {
        val withRouting = Regions.installed(context).filter { file(context, it.id) != null }
        return withRouting.filter { it.contains(from.lat, from.lon) && it.contains(to.lat, to.lon) }.minByOrNull { it.area }?.id
            ?: withRouting.filter { it.contains(from.lat, from.lon) }.minByOrNull { it.area }?.id
            ?: Prefs.region(context)
    }

    private fun point(p: Pt) = JSONObject().put("lat", p.lat).put("lon", p.lon)

    /** Valhalla's errors in plain words; the commonest is a point far from any road. */
    private fun explain(e: Exception): String {
        val text = (e.message ?: "") + " " + (e.cause?.message ?: "")
        return when {
            "171" in text || "No suitable edges" in text -> "Start oder Ziel liegt zu weit von einem Weg entfernt oder außerhalb des Pakets."
            "442" in text || "No path could be found" in text -> "Dafür gibt es keinen Weg mit diesem Verkehrsmittel."
            "154" in text || "exceeds the max distance" in text -> "Die Strecke ist für dieses Verkehrsmittel zu lang (zu Fuß bis 250 km, Rad bis 500 km). Nimm Auto oder Bus & Bahn."
            else -> "Kein Weg gefunden (${text.trim().take(120)})."
        }
    }

    fun parse(raw: String, mode: Mode): Route {
        val trip = JSONObject(raw).getJSONObject("trip")
        val line = ArrayList<Pt>()
        val maneuvers = ArrayList<Maneuver>()
        val legs = trip.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val leg = legs.getJSONObject(l)
            val offset = line.size
            line += Geo.decode(leg.getString("shape"), 6)
            val ms = leg.optJSONArray("maneuvers") ?: JSONArray()
            for (i in 0 until ms.length()) {
                val m = ms.getJSONObject(i)
                maneuvers += Maneuver(
                    instruction = m.optString("instruction"),
                    verbalPre = m.optString("verbal_pre_transition_instruction").ifBlank { m.optString("instruction") },
                    verbalAlert = m.optString("verbal_transition_alert_instruction"),
                    length = m.optDouble("length", 0.0) * 1000,
                    begin = offset + m.optInt("begin_shape_index"),
                    type = m.optInt("type"),
                )
            }
        }
        val summary = trip.getJSONObject("summary")
        return Route(mode, line, maneuvers, summary.optDouble("length") * 1000, summary.optDouble("time"))
    }
}

/** A route that cannot be had; [grund] is the hub's reason when it came from there ("ausgeschaltet" offers its switch). */
class RouteError(message: String, val grund: String = "") : Exception(message)
