package io.github.xzero3007.wobinich

import android.Manifest
import android.graphics.Bitmap
import android.location.Location
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.runtime.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.filled.Menu
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

class MainActivity : ComponentActivity() {
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    /** The map file the shown style uses, to reload only when it changed. */
    private var shownMap: String? = null
    /** Search results on the map, kept so a reloaded style shows them again. */
    private var places: List<Place> = emptyList()
    private var picked: Place? = null
    /** The route on the map: each piece with whether it is walked (dashed). */
    private var routeLines: List<Pair<List<Pt>, Boolean>> = emptyList()
    /** While navigating the camera follows the position; "always locate" leaves the camera alone. */
    private var navigating = false
    /** A stop or place tapped on the map, for the Compose side to show. */
    private val tapped = mutableStateOf<Any?>(null)
    /** Raised for every new look of the map's symbols, so an older load is dropped. */
    private var layerLoad = 0
    /** The region the map shows, raised when the map moved into another one by itself. */
    private val shownRegion = mutableStateOf("")
    /** Where the map came to rest: middle and zoom, so the search town can follow it. */
    private val mapRest = mutableStateOf<Triple<Double, Double, Double>?>(null)
    /** The last position shown, for a bug report when the user ticks it. */
    private var lastPosition: Location? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        DownloadWorker.schedule(this)
        mapView = MapView(this)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { m ->
            map = m
            val (lat, lon, zoom) = Prefs.camera(this)
            m.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
            m.uiSettings.isRotateGesturesEnabled = true
            m.uiSettings.isCompassEnabled = true
            loadStyle(force = true)
            m.addOnCameraIdleListener {
                followRegion()
                refreshLayers()
                m.cameraPosition.target?.let { t -> mapRest.value = Triple(t.latitude, t.longitude, m.cameraPosition.zoom) }
            }
            m.addOnMapClickListener { point ->
                val px = m.projection.toScreenLocation(point)
                val r = 14 * resources.displayMetrics.density
                val box = android.graphics.RectF(px.x - r, px.y - r, px.x + r, px.y + r)
                val f = m.queryRenderedFeatures(box, *TAP_LAYERS).firstOrNull() ?: return@addOnMapClickListener false
                tapped.value = featureToThing(f)
                tapped.value != null
            }
        }

        setContent {
            MaterialTheme {
                App(
                    mapView = mapView,
                    hasMap = { Packages.mapFile(this, Prefs.region(this)) != null },
                    onPackagesChanged = { loadStyle(force = false) },
                    onLocation = { showLocation(it) },
                    onQuick = { moveTo(it) },
                    center = { center() },
                    viewBox = { viewBox() },
                    onPlaces = { list, sel, fit -> showPlaces(list, sel, fit = fit) },
                    onRoute = { lines, fit -> showRoute(lines, fit) },
                    onNavigate = { on -> navigating = on },
                    onFollow = { follow(it) },
                    tapped = tapped,
                    onLayersChanged = { refreshLayers() },
                    shownRegion = shownRegion,
                    mapRest = mapRest,
                    onShowRegion = { showRegion(it) },
                    onReportFromMap = { action, over, done -> reportFromMap(action, over, done) },
                )
            }
        }
    }

    /**
     * When the map's middle is in another region on the phone (Berlin while
     * Köln shows), that region's map is loaded: the smallest one holding it.
     */
    private fun followRegion() {
        val t = map?.cameraPosition?.target ?: return
        val here = Regions.at(this, t.latitude, t.longitude) ?: return
        if (here == Prefs.region(this)) return
        Prefs.setRegion(this, here)
        loadStyle(force = false)
        shownRegion.value = here
    }

    /**
     * A new bug report from the map: a picture of the app only (the map drawn
     * under the app's own views, no status bar or other apps) and where the
     * map is. [action] is the last search or route, as text.
     */
    private fun reportFromMap(action: String, over: android.view.View?, done: (Report) -> Unit) {
        val m = map
        val facts = HashMap<String, String>()
        m?.cameraPosition?.let { c ->
            val t = c.target
            val region = Prefs.region(this)
            val name = Packages.state.value.regions.firstOrNull { it.id == region }
            val built = name?.built?.take(10)?.let { " (Stand $it)" } ?: ""
            facts["map"] = "Paket ${name?.name ?: region}$built · Zoom ${"%.1f".format(java.util.Locale.ROOT, c.zoom)}" +
                (t?.let { " · ${"%.5f".format(java.util.Locale.ROOT, it.latitude)}, ${"%.5f".format(java.util.Locale.ROOT, it.longitude)}" } ?: "")
        }
        if (action.isNotBlank()) facts["route"] = action
        lastPosition?.let { facts["position"] = "${"%.5f".format(java.util.Locale.ROOT, it.latitude)}, ${"%.5f".format(java.util.Locale.ROOT, it.longitude)} (±${it.accuracy.toInt()} m)" }
        val app = applicationContext
        fun finish(picture: Bitmap?) {
            val r = Reports.create(app, facts, picture)
            done(r)
        }
        if (m == null) { finish(appPicture(null, over)); return }
        m.snapshot { mapPicture -> finish(appPicture(mapPicture, over)) }
    }

    /** The app's window drawn into a picture, with the map's own picture filled in where the map is. */
    private fun appPicture(mapPicture: Bitmap?, over: android.view.View? = null): Bitmap? = runCatching {
        val root = window.decorView
        val out = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        root.draw(c)
        if (mapPicture != null) {
            val at = IntArray(2)
            mapView.getLocationInWindow(at)
            // The map is a separate surface: it fills only what the views left open.
            val paint = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OVER) }
            c.drawBitmap(mapPicture, null, android.graphics.Rect(at[0], at[1], at[0] + mapView.width, at[1] + mapView.height), paint)
        }
        // Anything still open (behind everything) is white rather than black.
        c.drawColor(android.graphics.Color.WHITE, android.graphics.PorterDuff.Mode.DST_OVER)
        // A sheet of the app (its own window, e.g. the route's search) drawn on top where it is.
        over?.rootView?.takeIf { it !== root }?.let { sheet ->
            val mine = IntArray(2).also { root.getLocationOnScreen(it) }
            val its = IntArray(2).also { sheet.getLocationOnScreen(it) }
            c.save()
            c.translate((its[0] - mine[0]).toFloat(), (its[1] - mine[1]).toFloat())
            sheet.draw(c)
            c.restore()
        }
        out
    }.getOrNull()

    /** "Anzeigen" in the packages: the map goes to that region. */
    private fun showRegion(id: String) {
        Prefs.setRegion(this, id)
        loadStyle(force = false)
        shownRegion.value = id
        val box = Regions.get(this, id) ?: return
        val m = map ?: return
        val here = m.cameraPosition.target
        if (here != null && box.contains(here.latitude, here.longitude)) return
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(box.north, box.east, box.south, box.west), 40))
    }

    /** Builds the style around the region's local map file. */
    private fun loadStyle(force: Boolean) {
        val m = map ?: return
        val file = Packages.mapFile(this, Prefs.region(this))
        val path = file?.absolutePath
        if (!force && path == shownMap) return
        shownMap = path
        val template = assets.open("style.json").bufferedReader().use { it.readText() }
        val json = if (path != null) {
            template.replace("{MAP_URL}", "pmtiles://file://$path")
        } else {
            // No package yet: an empty map with the background colour only.
            template.replace(Regex("\"sources\"[\\s\\S]*"), "\"sources\": {}, \"layers\": [{\"id\": \"background\", \"type\": \"background\", \"paint\": {\"background-color\": \"#f3f1ec\"}}]}")
        }
        m.setStyle(Style.Builder().fromJson(json)) {
            style = it
            addPlaceLayers(it)
            addRouteLayers(it)
            addSymbolLayers(it)
            showPlaces(places, picked, move = false)
            showRoute(routeLines, fit = false)
            refreshLayers()
        }
    }

    /** What the map shows now: south, west, north, east (the search mask's "Hier auf der Karte"). */
    private fun viewBox(): List<Double>? {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return null
        return listOf(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
    }

    /** The middle of the map: nearby searches look around it. */
    private fun center(): Pair<Double, Double> {
        val t = map?.cameraPosition?.target
        if (t != null) return t.latitude to t.longitude
        val (lat, lon, _) = Prefs.camera(this)
        return lat to lon
    }

    private fun addPlaceLayers(s: Style) {
        s.addSource(GeoJsonSource(PLACES))
        s.addLayer(
            CircleLayer("$PLACES-dot", PLACES).withProperties(
                PropertyFactory.circleColor(
                    Expression.switchCase(Expression.get("sel"), Expression.color(0xFFD32F2F.toInt()), Expression.color(0xFF1565C0.toInt()))
                ),
                PropertyFactory.circleRadius(Expression.switchCase(Expression.get("sel"), Expression.literal(9f), Expression.literal(6f))),
                PropertyFactory.circleStrokeColor(Expression.color(0xFFFFFFFF.toInt())),
                PropertyFactory.circleStrokeWidth(2f),
            )
        )
        s.addLayer(
            SymbolLayer("$PLACES-name", PLACES).withProperties(
                PropertyFactory.textField(Expression.get("title")),
                PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                PropertyFactory.textSize(13f),
                PropertyFactory.textAnchor("top"),
                PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
                PropertyFactory.textOptional(true),
                PropertyFactory.textColor(Expression.color(0xFF202020.toInt())),
                PropertyFactory.textHaloColor(Expression.color(0xFFFFFFFF.toInt())),
                PropertyFactory.textHaloWidth(1.5f),
            )
        )
    }

    /** Shows the results as dots; the picked one is red and the map moves to it. [fit] shows all (nearby lists). */
    private fun showPlaces(list: List<Place>, sel: Place?, move: Boolean = true, fit: Boolean = false) {
        places = list
        picked = sel
        // With one picked, only that one shows: a street's many numbers hid it.
        val shown = if (sel != null) listOf(sel) else list
        val features = shown.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addBooleanProperty("sel", p.id == sel?.id)
                addStringProperty("title", p.title)
            }
        }
        style?.getSourceAs<GeoJsonSource>(PLACES)?.setGeoJson(FeatureCollection.fromFeatures(features))
        val m = map ?: return
        if (!move) return
        if (sel != null) {
            val zoom = maxOf(m.cameraPosition.zoom, if (sel.kind == "locality") 14.0 else 16.5)
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(sel.lat, sel.lon), zoom))
        } else if (fit && list.size > 1) {
            val bounds = org.maplibre.android.geometry.LatLngBounds.Builder()
                .includes(list.take(20).map { LatLng(it.lat, it.lon) }).build()
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 160))
        }
    }

    /** Route line under the dots: rides solid, walks dashed. */
    private fun addRouteLayers(s: Style) {
        s.addSource(GeoJsonSource(ROUTE))
        val below = "$PLACES-dot"
        s.addLayerBelow(
            LineLayer("$ROUTE-ride", ROUTE).withProperties(
                PropertyFactory.lineColor(Expression.color(0xFF1565C0.toInt())),
                PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ).withFilter(Expression.eq(Expression.get("walk"), Expression.literal(false))),
            below,
        )
        s.addLayerBelow(
            LineLayer("$ROUTE-walk", ROUTE).withProperties(
                PropertyFactory.lineColor(Expression.color(0xFF5E6B7A.toInt())),
                PropertyFactory.lineWidth(4f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f)),
            ).withFilter(Expression.eq(Expression.get("walk"), Expression.literal(true))),
            below,
        )
    }

    private fun showRoute(lines: List<Pair<List<Pt>, Boolean>>, fit: Boolean) {
        routeLines = lines
        val features = lines.filter { it.first.size >= 2 }.map { (pts, walk) ->
            Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })).apply {
                addBooleanProperty("walk", walk)
            }
        }
        style?.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(features))
        val all = lines.flatMap { it.first }
        if (fit && all.size > 1) {
            val bounds = org.maplibre.android.geometry.LatLngBounds.Builder()
                .includes(all.map { LatLng(it.lat, it.lon) }).build()
            // Room for the cards above and below.
            map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120, 420, 120, 620))
        }
    }

    /** Navigation: the map follows the position, turned the way of travel. */
    @SuppressLint("MissingPermission")
    private fun follow(location: Location) {
        val m = map ?: return
        val s = style ?: return
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) {
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, s).useDefaultLocationEngine(false).build()
            )
        }
        lc.isLocationComponentEnabled = true
        lc.forceLocationUpdate(location)
        val camera = CameraPosition.Builder()
            .target(LatLng(location.latitude, location.longitude))
            .zoom(maxOf(m.cameraPosition.zoom, 16.5))
            .apply { if (location.hasBearing() && location.speed > 1f) bearing(location.bearing.toDouble()) }
            .build()
        m.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 900)
    }

    /**
     * Stops and places as symbols, under the route line. What shows depends
     * on the zoom: main stations from 10, rail stops from 12, buses from 14;
     * names from 12.5 (rail 13.5, buses 15.5); places as dots from 12.5, with
     * their sign from 14 and name from 15.5.
     */
    private fun addSymbolLayers(s: Style) {
        s.addSource(GeoJsonSource(STOPS))
        s.addSource(GeoJsonSource(POIS))
        val below = "$ROUTE-ride"
        s.addLayerBelow(
            CircleLayer("$POIS-dot", POIS).withProperties(
                PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.circleRadius(4f),
                PropertyFactory.circleStrokeColor(Expression.color(0xFFFFFFFF.toInt())),
                PropertyFactory.circleStrokeWidth(1.5f),
            ).apply { minZoom = 12.5f; maxZoom = 14f },
            below,
        )
        s.addLayerBelow(
            SymbolLayer("$POIS-pin", POIS).withProperties(
                PropertyFactory.iconImage(Expression.get("pin")),
                PropertyFactory.textField(Expression.step(Expression.zoom(), Expression.literal(""), Expression.stop(15.5, Expression.get("title")))),
                PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                PropertyFactory.textSize(11f),
                PropertyFactory.textAnchor("top"),
                PropertyFactory.textOffset(arrayOf(0f, 1.2f)),
                PropertyFactory.textOptional(true),
                PropertyFactory.textHaloColor(Expression.color(0xFFFFFFFF.toInt())),
                PropertyFactory.textHaloWidth(1.5f),
            ).apply { minZoom = 14f },
            below,
        )
        fun stops(id: String, filter: Expression, min: Float, namesFrom: Double) = SymbolLayer(id, STOPS).withProperties(
            PropertyFactory.iconImage(Expression.get("badge")),
            PropertyFactory.textField(Expression.step(Expression.zoom(), Expression.literal(""), Expression.stop(namesFrom, Expression.get("name")))),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(11f),
            PropertyFactory.textAnchor("top"),
            PropertyFactory.textOffset(arrayOf(0f, 1.1f)),
            PropertyFactory.textOptional(true),
            PropertyFactory.textColor(Expression.color(0xFF1F2328.toInt())),
            PropertyFactory.textHaloColor(Expression.color(0xFFFFFFFF.toInt())),
            PropertyFactory.textHaloWidth(1.5f),
        ).withFilter(filter).apply { minZoom = min }
        val rank = Expression.get("rank")
        s.addLayerBelow(stops("$STOPS-bus", Expression.eq(rank, Expression.literal(3)), 14f, 15.5), below)
        s.addLayerBelow(stops("$STOPS-rail", Expression.any(Expression.eq(rank, Expression.literal(1)), Expression.eq(rank, Expression.literal(2))), 12f, 13.5), below)
        s.addLayerBelow(stops("$STOPS-main", Expression.eq(rank, Expression.literal(0)), 10f, 12.5), below)
    }

    /** Loads the symbols for what the screen shows, off the main thread; only the newest load is used. */
    private fun refreshLayers() {
        val m = map ?: return
        val zoom = m.cameraPosition.zoom
        val load = ++layerLoad
        if (zoom < 10) {
            style?.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            style?.getSourceAs<GeoJsonSource>(POIS)?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val b = m.projection.visibleRegion.latLngBounds
        // A margin around the screen, so a small move needs no new load.
        val dLat = (b.latitudeNorth - b.latitudeSouth) * 0.25
        val dLon = (b.longitudeEast - b.longitudeWest) * 0.25
        val south = b.latitudeSouth - dLat
        val north = b.latitudeNorth + dLat
        val west = b.longitudeWest - dLon
        val east = b.longitudeEast + dLon
        val off = Prefs.mapOff(this)
        val kinds = MapLayers.TRANSIT.map { it.first }.filter { it !in off }.toSet()
        val groups = MapLayers.GROUPS.map { it.id }.filter { it !in off }.toSet()
        val app = applicationContext
        val density = resources.displayMetrics.density
        Thread {
            val stops = runCatching { MapLayers.stops(app, south, west, north, east, kinds) }.getOrDefault(emptyList())
            val pois = if (zoom >= 12.5) runCatching { MapLayers.places(app, south, west, north, east, groups) }.getOrDefault(emptyList()) else emptyList()
            val badges = stops.map { it.badge to it }.distinctBy { it.first }
            runOnUiThread {
                if (load != layerLoad) return@runOnUiThread
                val s = style ?: return@runOnUiThread
                for ((key, stop) in badges) if (s.getImage(key) == null) s.addImage(key, MapLayers.badge(stop, density))
                for (g in MapLayers.GROUPS) if (s.getImage("pin:${g.id}") == null) s.addImage("pin:${g.id}", MapLayers.pin(g, density))
                s.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(FeatureCollection.fromFeatures(stops.map { st ->
                    Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
                        addStringProperty("name", st.name)
                        addStringProperty("badge", st.badge)
                        addNumberProperty("rank", st.rank)
                        addStringProperty("kinds", st.kinds.joinToString(","))
                        addStringProperty("lines", st.lines.joinToString(";"))
                    }
                }))
                s.getSourceAs<GeoJsonSource>(POIS)?.setGeoJson(FeatureCollection.fromFeatures(pois.mapNotNull { p ->
                    val g = MapLayers.groupOf(p.category) ?: return@mapNotNull null
                    Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                        addNumberProperty("id", p.id)
                        addStringProperty("title", p.title)
                        addStringProperty("pin", "pin:${g.id}")
                        addStringProperty("color", String.format("#%06X", g.color and 0xFFFFFF))
                    }
                }))
            }
        }.start()
    }

    /** A tapped symbol as a Stop or a Place. */
    private fun featureToThing(f: Feature): Any? {
        val pt = f.geometry() as? Point ?: return null
        return if (f.hasProperty("badge")) {
            Stop(
                f.getStringProperty("name"),
                f.getStringProperty("kinds").split(",").filter { it.isNotBlank() },
                f.getStringProperty("lines").split(";").filter { it.isNotBlank() },
                pt.latitude(), pt.longitude(),
            )
        } else if (f.hasProperty("pin")) {
            val id = f.getNumberProperty("id").toLong()
            Search.byId(this, id, pt.latitude(), pt.longitude()) ?: Place(id, "poi", f.getStringProperty("title"), null, null, null, null, null, pt.latitude(), pt.longitude(), 0.0)
        } else null
    }

    companion object {
        private const val PLACES = "places"
        private const val ROUTE = "route"
        private const val STOPS = "stops"
        private const val POIS = "pois"
        private val TAP_LAYERS = arrayOf("$STOPS-main", "$STOPS-rail", "$STOPS-bus", "$POIS-pin", "$POIS-dot")
    }

    @SuppressLint("MissingPermission") // asked for before Locate.once
    private fun showLocation(fix: Fix) {
        val location = when (fix) {
            is Fix.Found -> fix.location
            is Fix.Old -> {
                val ago = if (fix.minutes < 60) "${fix.minutes} Min." else "${fix.minutes / 60} Std."
                Toast.makeText(this, "Kein neuer Standort. Zeige den letzten bekannten von vor $ago", Toast.LENGTH_LONG).show()
                fix.location
            }
            Fix.Off -> {
                // Android needs its own location switch on; no app may turn it on itself.
                // Open its settings page so it is one tap away.
                Toast.makeText(this, "Standort ist am Handy aus. Schalte ihn ein und tippe dann nochmal auf Orten.", Toast.LENGTH_LONG).show()
                runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                return
            }
            is Fix.NoSignal -> {
                Toast.makeText(this, "Kein Standort empfangen (45 s).\n${fix.info}", Toast.LENGTH_LONG).show()
                return
            }
        }
        moveTo(location)
    }

    /** Puts the position on the map, quietly. */
    @SuppressLint("MissingPermission")
    private fun moveTo(location: Location) {
        lastPosition = location
        val m = map
        val s = style
        if (m == null || s == null) {
            Toast.makeText(this, "Karte noch nicht bereit.", Toast.LENGTH_SHORT).show()
            return
        }
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) {
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, s)
                    .useDefaultLocationEngine(false) // no running location updates
                    .build()
            )
        }
        lc.isLocationComponentEnabled = true
        lc.forceLocationUpdate(location)
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(location.latitude, location.longitude), 16.0))
    }

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() {
        super.onResume()
        mapView.onResume()
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (Prefs.alwaysLocate(this) && granted) Follow.start(this) { if (!navigating) moveTo(it) }
    }
    override fun onPause() {
        Follow.stop(this)
        map?.cameraPosition?.let { c ->
            c.target?.let { Prefs.setCamera(this, it.latitude, it.longitude, c.zoom) }
        }
        mapView.onPause()
        super.onPause()
    }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { Voice.shutdown(); mapView.onDestroy(); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(
    mapView: MapView,
    hasMap: () -> Boolean,
    onPackagesChanged: () -> Unit,
    onLocation: (Fix) -> Unit,
    onQuick: (Location) -> Unit,
    center: () -> Pair<Double, Double>,
    viewBox: () -> List<Double>?,
    onPlaces: (List<Place>, Place?, Boolean) -> Unit,
    onRoute: (List<Pair<List<Pt>, Boolean>>, Boolean) -> Unit,
    onNavigate: (Boolean) -> Unit,
    onFollow: (Location) -> Unit,
    tapped: androidx.compose.runtime.MutableState<Any?>,
    onLayersChanged: () -> Unit,
    shownRegion: androidx.compose.runtime.MutableState<String>,
    mapRest: androidx.compose.runtime.MutableState<Triple<Double, Double, Double>?>,
    onShowRegion: (String) -> Unit,
    onReportFromMap: (String, android.view.View?, (Report) -> Unit) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showPackages by remember { mutableStateOf(false) }
    // The bug report being written, if any.
    var report by remember { mutableStateOf<Report?>(null) }
    val state by Packages.state.collectAsState()
    var locating by remember { mutableStateOf(false) }

    // TextFieldValue, so a picked street can put the cursor after its name.
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val query = field.text
    var category by remember { mutableStateOf<Category?>(null) }
    var overviewOpen by remember { mutableStateOf(false) }
    // What the search understood ("Restaurant, italienisch"); the search for which
    // "Als Text suchen" was tapped; a search with its typos mended.
    var understood by remember { mutableStateOf<OrtSuche?>(null) }
    var textOnlyFor by remember { mutableStateOf<String?>(null) }
    var corrected by remember { mutableStateOf<String?>(null) }
    var oldPackage by remember { mutableStateOf(false) }
    // The local AI app (search in plain words): there and trusted; what it read
    // for which search; while it reads; why it could not.
    var kiAvailable by remember { mutableStateOf(false) }
    var kiWish by remember { mutableStateOf<Pair<String, OrtSuche>?>(null) }
    var kiBusy by remember { mutableStateOf(false) }
    var kiError by remember { mutableStateOf<String?>(null) }
    val kiScope = androidx.compose.runtime.rememberCoroutineScope()
    // Signs tapped away or a cuisine changed, for this search; a remembered search that
    // fits (and the search for which it was tapped away); how far the search looked.
    var editWish by remember { mutableStateOf<Pair<String, OrtSuche>?>(null) }
    var gemerktHit by remember { mutableStateOf<Treffer?>(null) }
    var ignoreGemerktFor by remember { mutableStateOf<String?>(null) }
    var radiusUsed by remember { mutableStateOf(0.0) }
    var kuechePick by remember { mutableStateOf(false) }
    var kuechenNah by remember { mutableStateOf<List<Kueche>>(emptyList()) }
    var gemerktOpen by remember { mutableStateOf(false) }
    var kuechenOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { Listen.kuechenLaden(context) }; runCatching { Listen.woerterLaden(context) } } }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var searched by remember { mutableStateOf(false) }
    // Addresses and streets are searched only around this town.
    var city by remember { mutableStateOf(Prefs.city(context)) }
    var pickCity by remember { mutableStateOf(false) }
    // The search mask: what is looked for, a street's house number, and where
    // (null: the whole search town, which follows the map).
    var kind by remember { mutableStateOf(Prefs.searchKind(context)) }
    var number by remember { mutableStateOf("") }
    var areaPick by remember { mutableStateOf<Area?>(null) }
    var whereOpen by remember { mutableStateOf(false) }
    // Set when the town changes along with a pick (Berlin from Köln): the shown result stays.
    val keepResults = remember { booleanArrayOf(false) }
    var saved by remember { mutableStateOf(Prefs.places(context)) }
    val focus = LocalFocusManager.current

    // Route: to the picked place, from the position or a saved place.
    var routeTo by remember { mutableStateOf<Place?>(null) }
    var routeFrom by remember { mutableStateOf<Pt?>(null) }
    var fromName by remember { mutableStateOf("Mein Standort") }
    var mode by remember { mutableStateOf(Mode.FOOT) }
    // What the user did last, for a bug report.
    fun lastAction(): String = when {
        routeTo != null -> "Route $fromName → ${routeTo?.title} (${mode.name.lowercase()})"
        query.isNotBlank() -> "Suche ${kind.label} „$query${if (kind == Kind.STREET && number.isNotBlank()) " $number" else ""}“ in ${areaPick?.label ?: city.name}"
        category != null -> "Kategorie ${category?.label}"
        else -> ""
    }
    var route by remember { mutableStateOf<Route?>(null) }
    var trips by remember { mutableStateOf<List<Itinerary>>(emptyList()) }
    var trip by remember { mutableStateOf<Int?>(null) }
    var routeBusy by remember { mutableStateOf(false) }
    var routeError by remember { mutableStateOf<String?>(null) }
    var navigating by remember { mutableStateOf(false) }
    var nav by remember { mutableStateOf<NavState?>(null) }
    var voiceOn by remember { mutableStateOf(Prefs.voice(context)) }
    var navigator by remember { mutableStateOf<Navigator?>(null) }
    // Naming a place: a new one before it is saved, or a saved one renamed.
    var naming by remember { mutableStateOf<SavedPlace?>(null) }
    // Bus and train: a chosen time (null = now) and whether it is the arrival.
    var transitAt by remember { mutableStateOf<java.time.LocalDateTime?>(null) }
    var arriveBy by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    // Typing a start or destination: "from", "to", or null.
    var picking by remember { mutableStateOf<String?>(null) }
    // A stop tapped on the map, and its departures (online, asked when tapped).
    var stop by remember { mutableStateOf<Stop?>(null) }
    var departures by remember { mutableStateOf<List<Departure>?>(null) }
    var depError by remember { mutableStateOf<String?>(null) }
    var depHub by remember { mutableStateOf(false) }
    // The emergency switch, looked at again each time the settings close.
    var notfallAn by remember { mutableStateOf(false) }
    LaunchedEffect(showPackages) { notfallAn = Netz.selbst(context) }
    var routeHub by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var mapOff by remember { mutableStateOf(Prefs.mapOff(context)) }
    var searchFocused by remember { mutableStateOf(false) }
    // "Ab hier" at a stop: the next route starts there instead of at the position.
    // The route planner (Route button): start and destination, each from saved places or a search.
    var planning by remember { mutableStateOf(false) }
    var planStart by remember { mutableStateOf<Place?>(null) }
    var planGoal by remember { mutableStateOf<Place?>(null) }
    var planActive by remember { mutableStateOf<String?>(null) }
    var pendingFrom by remember { mutableStateOf<Pair<String, Pt>?>(null) }
    // The route starts at a stop: stops are searched first, station to station goes by train.
    var fromIsStop by remember { mutableStateOf(false) }
    // The destination for which the way of travel was set to car because it is far.
    var farSwitched by remember { mutableStateOf<Place?>(null) }
    var namingNew by remember { mutableStateOf(false) }

    LaunchedEffect(state.revision) { if (state.revision > 0) onPackagesChanged() }
    // Back with nothing open leaves the app only when pressed twice within 2 s:
    // a back gesture meant for something else must not close the app.
    var backOnce by remember { mutableStateOf(0L) }
    BackHandler {
        val now = System.currentTimeMillis()
        if (now - backOnce < 2000) (context as? android.app.Activity)?.finish()
        else { backOnce = now; Toast.makeText(context, "Nochmal zurück zum Beenden", Toast.LENGTH_SHORT).show() }
    }
    // The search town follows the map: in Dortmund, streets are searched in Dortmund.
    // Only when the map rests at town zoom more than 10 km from the search town.
    LaunchedEffect(mapRest.value, shownRegion.value) {
        val (lat, lon, zoom) = mapRest.value ?: return@LaunchedEffect
        if (zoom < 10 || Search.metres(lat, lon, city.lat, city.lon) < 10_000) return@LaunchedEffect
        delay(500)
        val town = withContext(Dispatchers.IO) { runCatching { Search.nearestTown(context, lat, lon) }.getOrNull() } ?: return@LaunchedEffect
        if (town.name == city.name && Search.metres(town.lat, town.lon, city.lat, city.lon) < 5000) return@LaunchedEffect
        Prefs.setCity(context, town)
        keepResults[0] = query.isNotBlank() || category != null
        city = town
    }
    // Places renamed or removed in settings show on the buttons at once.
    LaunchedEffect(showPackages) { if (!showPackages) saved = Prefs.places(context) }

    /** The place the mask searches: the town, a district, the map's view or everywhere around the map's middle. */
    fun resolve(a: Area?, town: City): Area = when (a?.type) {
        null, Area.TOWN -> Area.town(town)
        Area.DISTRICT -> a
        Area.VIEW -> viewBox()?.let { Area.view(it, town) } ?: Area.town(town)
        else -> center().let { (la, lo) -> Area.everywhere(la, lo, town) }
    }
    // A district belongs to its town: another town means the whole of that one.
    LaunchedEffect(city) { if (areaPick?.type == Area.DISTRICT && areaPick?.town?.name != city.name) areaPick = null }

    // Searches run on the phone's search package, a moment after typing stops.
    LaunchedEffect(searchFocused) {
        if (searchFocused) kiAvailable = withContext(Dispatchers.IO) { KiSuche.verfuegbar(context) }
    }
    LaunchedEffect(query) { kiError = null }
    LaunchedEffect(query, category, state.revision, city, kind, number, areaPick, textOnlyFor, kiWish, editWish, ignoreGemerktFor, gemerktOpen, kuechenOpen, if (areaPick?.type == Area.VIEW) mapRest.value else null) {
        if (keepResults[0]) { keepResults[0] = false; return@LaunchedEffect }
        val cat = category
        if (query.isBlank() && cat == null) {
            results = emptyList(); searched = false
            if (selected == null) onPlaces(emptyList(), null, false)
            return@LaunchedEffect
        }
        if (cat == null) delay(250)
        val (lat, lon) = center()
        var wish: OrtSuche? = null
        var mended: String? = null
        var old = false
        var hit: Treffer? = null
        var used = 0.0
        val found = withContext(Dispatchers.IO) {
            runCatching {
                fun plain(q: String) =
                    if (kind == Kind.ALL && areaPick == null) Search.find(context, q, city.lat, city.lon, radius = 15_000.0, townName = city.name)
                    else Search.findMasked(context, kind, q, number, resolve(areaPick, city))
                // "italienisch essen", "pizza in Köln", "vegan": kinds of places,
                // around the map's middle (or the named town, or the picked district).
                fun byKind(q: String): List<Place>? {
                    if (kind != Kind.ALL && kind != Kind.PLACE) return null
                    val isTown: (String) -> Boolean = { Search.townNamed(context, it) != null }
                    // Changed by hand, read by the AI, remembered (Fest, then Zuletzt), the word list.
                    val w = editWish?.takeIf { it.first == q }?.second
                        ?: kiWish?.takeIf { it.first == q }?.second
                        ?: (if (ignoreGemerktFor == q) null else {
                            val (ohne, ortName) = Gemerkt.ohneOrt(q, isTown)
                            Gemerkt.finde(ohne, Listen.gemerkt(context))?.let { t ->
                                hit = t
                                t.eintrag.suche.copy(ort = ortName)
                            }
                        })
                        ?: Words.parse(q, inNamen = { Search.imNamen(context, lat, lon, it) }, isTown = isTown) ?: return null
                    if (w.leer) return null
                    val (wLat, wLon) = w.ort.takeIf { it.isNotBlank() }?.let { Search.townNamed(context, it) }?.let { it.lat to it.lon }
                        ?: areaPick?.let { resolve(it, city) }?.let { it.lat to it.lon }
                        ?: (if (Search.metres(lat, lon, city.lat, city.lon) > 20_000) city.lat to city.lon else lat to lon)
                    wish = w
                    old = !Search.hasExtras(context, wLat, wLon)
                    val (places, r) = Search.kindsUmkreis(context, w, wLat, wLon, from = "map")
                    used = r
                    return places
                }
                when {
                    cat != null -> Search.nearby(context, cat.ids, lat, lon)
                    else -> {
                        val kinds0 = if (textOnlyFor == query) null else byKind(query)
                        // A name the AI made out ("Flughafen Berlin Brandenburg") is searched as text too.
                        val named = wish?.name?.takeIf { it.isNotBlank() && textOnlyFor != query }?.let { plain(it) } ?: emptyList()
                        val kinds = if (kinds0 == null && named.isEmpty()) null else (kinds0 ?: emptyList()) + named.filter { n -> kinds0?.none { it.id == n.id } ?: true }
                        var list = (kinds ?: emptyList()) + plain(query).filter { p -> kinds?.none { it.id == p.id } ?: true }
                        if (list.isEmpty()) {
                            Search.correct(context, query, lat, lon)?.let { c ->
                                mended = c
                                val k2 = if (textOnlyFor == query) null else byKind(c)
                                list = (k2 ?: emptyList()) + plain(c).filter { p -> k2?.none { it.id == p.id } ?: true }
                            }
                        }
                        list
                    }
                }
            }.getOrDefault(emptyList())
        }
        understood = wish
        corrected = mended
        oldPackage = old
        gemerktHit = hit
        radiusUsed = used
        hit?.let { t -> withContext(Dispatchers.IO) { runCatching { Listen.speichern(context, Gemerkt.benutzt(Listen.gemerkt(context), t.eintrag, System.currentTimeMillis())) } } }
        results = found
        searched = true
        selected = null
        onPlaces(found, null, cat != null)
    }

    fun clearSearch() {
        field = TextFieldValue(""); category = null; selected = null; results = emptyList(); searched = false
        onPlaces(emptyList(), null, false)
        focus.clearFocus()
    }

    fun locate() {
        locating = true
        Locate.once(context, quick = { onQuick(it) }) { locating = false; onLocation(it) }
    }

    fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The route starts at the position: the last known one at once, a newer one when it comes. */
    fun locateStart() {
        locating = true
        routeError = null
        Locate.once(context, quick = { routeFrom = Pt(it.latitude, it.longitude) }) { fix ->
            locating = false
            when (fix) {
                is Fix.Found -> fix.location
                is Fix.Old -> fix.location
                else -> null
            }?.let { loc ->
                val p = Pt(loc.latitude, loc.longitude)
                val was = routeFrom
                if (was == null || Geo.metres(was, p) > 30) routeFrom = p
            }
            if (routeFrom == null) {
                routeError = "Kein Standort. Wähle einen gemerkten Ort als Start."
                onLocation(fix)
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) {
            if (routeTo != null && routeFrom == null) locateStart() else locate()
        } else if (routeTo != null) {
            routeError = "Ohne Standort-Erlaubnis: wähle einen gemerkten Ort als Start."
        }
    }

    fun askLocation(then: () -> Unit) {
        if (hasPermission()) then()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    fun stopNavigation() {
        navigator?.stop()
        navigator = null
        navigating = false
        nav = null
        onNavigate(false)
    }

    fun closeRoute() {
        stopNavigation()
        routeTo = null; routeFrom = null; route = null; trips = emptyList(); trip = null; routeError = null
        fromName = "Mein Standort"
        fromIsStop = false
        onRoute(emptyList(), false)
        onPlaces(results, selected, false)
    }

    fun startRoute(p: Place) {
        routeTo = p
        stop = null
        val from = pendingFrom
        pendingFrom = null
        if (from != null) {
            fromName = from.first
            routeFrom = from.second
            fromIsStop = true
            // From one station to another: the train connection is what is wanted.
            if (p.kind == "stop") mode = Mode.TRANSIT
        } else {
            fromIsStop = false
            routeFrom = null
            fromName = "Mein Standort"
            askLocation { locateStart() }
        }
    }

    /** Shows the route the planner was given: from my position or a picked place, to the destination. */
    fun beginRoute(from: Place, to: Place) {
        routeTo = to
        stop = null
        pendingFrom = null
        if (from.kind == "here") {
            fromIsStop = false
            routeFrom = null
            fromName = "Mein Standort"
            askLocation { locateStart() }
        } else {
            fromName = from.title
            routeFrom = Pt(from.lat, from.lon)
            fromIsStop = from.kind == "stop"
            if (fromIsStop && to.kind == "stop") mode = Mode.TRANSIT
        }
    }

    // A symbol tapped on the map: a stop opens its card, a place its place card.
    LaunchedEffect(tapped.value) {
        when (val t = tapped.value) {
            is Stop -> { stop = t; selected = null; focus.clearFocus() }
            is Place -> { stop = null; selected = t; onPlaces(emptyList(), t, false); focus.clearFocus() }
            else -> return@LaunchedEffect
        }
        tapped.value = null
    }

    LaunchedEffect(stop) {
        val st = stop ?: return@LaunchedEffect
        departures = null
        depError = null
        depHub = false
        withContext(Dispatchers.IO) { runCatching { Transit.departures(context, Pt(st.lat, st.lon)) } }
            .onSuccess { departures = it }
            .onFailure { depError = it.message; depHub = HubKarte.zumHub((it as? RouteError)?.grund ?: "") }
    }

    fun setOff(off: Set<String>) {
        mapOff = off
        Prefs.setMapOff(context, off)
        onLayersChanged()
    }

    // Works the route out whenever start, destination or the way of travel change.
    LaunchedEffect(routeTo, routeFrom, mode, state.revision, transitAt, arriveBy) {
        val to = routeTo ?: return@LaunchedEffect
        val from = routeFrom ?: return@LaunchedEffect
        val dest = Pt(to.lat, to.lon)
        // Far away on foot or by bike (Köln → Berlin): by car, once per destination; the user can switch back.
        val far = Search.metres(from.lat, from.lon, dest.lat, dest.lon)
        if (farSwitched != to && ((mode == Mode.FOOT && far > 50_000) || (mode == Mode.BIKE && far > 150_000))) {
            farSwitched = to
            mode = Mode.CAR
            return@LaunchedEffect
        }
        routeBusy = true
        routeError = null
        routeHub = false
        if (mode == Mode.TRANSIT) {
            route = null
            val found = withContext(Dispatchers.IO) { runCatching { Transit.plan(context, from, dest, transitAt?.atZone(java.time.ZoneId.systemDefault())?.toInstant(), arriveBy && transitAt != null) } }
            found.onSuccess { list ->
                trips = list
                trip = if (list.isNotEmpty()) 0 else null
                if (list.isEmpty()) routeError = "Keine Verbindung gefunden."
                list.firstOrNull()?.let { onRoute(it.legs.map { l -> l.shape to l.walk }, true) } ?: onRoute(emptyList(), false)
            }.onFailure { routeError = it.message; routeHub = HubKarte.zumHub((it as? RouteError)?.grund ?: ""); trips = emptyList(); onRoute(emptyList(), false) }
        } else {
            trips = emptyList(); trip = null
            val found = withContext(Dispatchers.IO) { runCatching { Router.route(context, from, dest, mode) } }
            found.onSuccess { r ->
                route = r
                onRoute(listOf(r.line to false), !navigating)
                navigator?.replace(r)
            }.onFailure { routeError = it.message ?: "Kein Weg gefunden."; route = null; onRoute(emptyList(), false) }
        }
        routeBusy = false
    }

    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(navigating) {
        // The screen stays on while navigating, like any navigation app.
        view.keepScreenOn = navigating
        onDispose { view.keepScreenOn = false }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { navigator?.stop() } }

    fun startNavigation() {
        val r = route ?: return
        askLocation {
            val n = Navigator(
                context, r,
                onState = { st, loc ->
                    nav = st
                    onFollow(loc)
                    if (st.arrived) {
                        stopNavigation()
                        Toast.makeText(context, "Ziel erreicht.", Toast.LENGTH_SHORT).show()
                    }
                },
                onReroute = { here -> routeFrom = here },
            )
            navigator = n
            navigating = true
            onNavigate(true)
            n.start()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // The map stays in place under the packages screen, so it keeps its state.
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        val mapReady = remember(state.revision) { hasMap() }
        if (!mapReady) {
            Card(Modifier.align(Alignment.Center).padding(24.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Noch keine Karte auf dem Handy.", style = MaterialTheme.typography.titleMedium)
                    Text("Lade sie zu Hause im WLAN von deinem Server.")
                    Button(onClick = { showPackages = true }) { Text("Pakete öffnen") }
                }
            }
        }

        // Searching covers the whole screen: the mask and the results were hard to see
        // over the map, and the map's buttons got in the way. Picking a result shows the map again.
        val searchOpen = routeTo == null && selected == null && (searchFocused || whereOpen || query.isNotBlank() || category != null)
        if (searchOpen) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
            BackHandler { if (whereOpen) whereOpen = false else clearSearch() }
        }

        // Top: search field, category chips, results (not while a route shows).
        if (routeTo == null) Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .then(if (searchOpen) Modifier.fillMaxHeight() else Modifier)
                .safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (notfallAn) NotfallHinweis(onAus = { Netz.setSelbst(context, false); notfallAn = false })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(28.dp), shadowElevation = 4.dp, modifier = Modifier.weight(1f)) {
                TextField(
                    value = field,
                    onValueChange = { field = it; category = null },
                    placeholder = { Text("Adresse, Straße oder Ort suchen") },
                    // While searching, the magnifier becomes a back arrow that closes the search.
                    leadingIcon = {
                        if (selected == null && (searchFocused || whereOpen || query.isNotBlank() || category != null)) {
                            IconButton(onClick = { if (whereOpen) whereOpen = false else clearSearch() }) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück")
                            }
                        } else Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty() || category != null || selected != null) {
                            IconButton(onClick = { clearSearch() }) { Icon(Icons.Filled.Close, contentDescription = "Suche leeren") }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused },
                )
            }
            // Tap: layers. Long press: a bug report (also while searching, when the gear is hidden).
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            Surface(shape = RoundedCornerShape(28.dp), shadowElevation = 4.dp) {
                Box(
                    Modifier.height(56.dp).width(56.dp).clip(RoundedCornerShape(28.dp)).combinedClickable(
                        onClick = { focus.clearFocus(); layersOpen = true },
                        onLongClick = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            onReportFromMap(lastAction(), null) { report = it }
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Menu, contentDescription = "Ebenen, lange drücken: Fehler melden")
                }
            }
            }

            if (selected == null && saved.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(saved) { sp ->
                        AssistChip(
                            onClick = {
                                focus.clearFocus()
                                // Goes there at once: no location is asked for.
                                val p = Place(-1, "saved", sp.name, null, null, null, null, null, sp.lat, sp.lon, 0.0)
                                selected = p
                                onPlaces(emptyList(), p, false)
                            },
                            label = { Text(sp.name) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                    }
                }
            }

            val searching = selected == null && (searchFocused || query.isNotBlank() || whereOpen)
            if (searching && category == null) {
                Surface(shape = RoundedCornerShape(20.dp), shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    SearchMask(
                        kind = kind,
                        onKind = { kind = it; Prefs.setSearchKind(context, it); if (it == Kind.TOWN) whereOpen = false },
                        number = number,
                        onNumber = { number = it },
                        whereLabel = areaPick?.label ?: city.name,
                        whereHint = whereHint(areaPick),
                        whereOpen = whereOpen,
                        onWhere = { whereOpen = !whereOpen },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                if (query.isBlank() && !whereOpen) {
                    Card(Modifier.fillMaxWidth().clickable { focus.clearFocus(); overviewOpen = true }) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Übersichten", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Notfall, Unterwegs, Ämter, Alltag, Essen, Einkaufen, Freizeit, Übernachten",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("›", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            } else if (selected == null) {
                AssistChip(
                    onClick = { pickCity = true },
                    label = { Text("Stadt: ${city.name} ▾") },
                    colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            }

            if (whereOpen && selected == null) {
                Card(Modifier.fillMaxWidth()) {
                    WhereList(town = city, current = areaPick) { a, town ->
                        if (town.name != city.name || Search.metres(town.lat, town.lon, city.lat, city.lon) > 5000) {
                            Prefs.setCity(context, town)
                            city = town
                        }
                        areaPick = a
                        whereOpen = false
                    }
                }
            }

            // Not searching: quick switches for the map's symbols.
            if (selected == null && !searchFocused && query.isBlank() && category == null) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val transitOn = MapLayers.TRANSIT.any { it.first !in mapOff }
                        FilterChip(
                            selected = transitOn,
                            onClick = {
                                val ids = MapLayers.TRANSIT.map { it.first }
                                setOff(if (transitOn) mapOff + ids else mapOff - ids.toSet())
                            },
                            label = { Text("Haltestellen") },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                    }
                    items(MapLayers.GROUPS) { g ->
                        val on = g.id !in mapOff
                        FilterChip(
                            selected = on,
                            onClick = { setOff(if (on) mapOff + g.id else mapOff - g.id) },
                            label = { Text(g.name.substringBefore(" &")) },
                            leadingIcon = { Box(Modifier.width(10.dp).height(10.dp).background(Color(g.color), RoundedCornerShape(5.dp))) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                    }
                }
            }

            // Searching: nearby lists by kind.
            if (selected == null && !whereOpen && (kind == Kind.ALL || kind == Kind.PLACE) && (searchFocused || query.isNotBlank() || category != null)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        AssistChip(
                            onClick = { focus.clearFocus(); overviewOpen = true },
                            label = { Text("☰ Übersichten") },
                            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                    }
                    items(Search.CATEGORIES) { c ->
                        FilterChip(
                            selected = category == c,
                            onClick = {
                                focus.clearFocus()
                                if (category == c) { category = null } else { field = TextFieldValue(""); category = c }
                            },
                            label = { Text(c.label) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                    }
                }
            }

            // What the search looks for, as signs to tap away; the cuisine can be changed.
            val u = understood
            if (u != null && selected == null && !whereOpen && category == null && query.isNotBlank()) {
                fun change(n: OrtSuche) {
                    if (n.leer) { editWish = null; textOnlyFor = query } else editWish = query to n
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    item { Text(if (u.vonKi) "Gesucht (KI):" else "Gesucht:", style = MaterialTheme.typography.labelMedium) }
                    gemerktHit?.takeIf { it.aehnlich }?.let { t ->
                        item {
                            AssistChip(
                                onClick = { ignoreGemerktFor = query; editWish = null },
                                label = { Text("wie: ${t.eintrag.text}") },
                                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Nicht so") },
                            )
                        }
                    }
                    items(u.schilder(), key = { it.art + ":" + it.wert }) { sch ->
                        if (sch.art == Schild.KUECHE) {
                            AssistChip(
                                onClick = {
                                    val (la, lo) = center()
                                    kiScope.launch {
                                        kuechenNah = withContext(Dispatchers.IO) {
                                            runCatching { Search.cuisinesAround(context, la, lo).mapNotNull { Words.kuecheFor(it) }.distinctBy { it.id } }.getOrDefault(emptyList())
                                        }
                                        kuechePick = true
                                    }
                                },
                                label = { Text(sch.label + " ▾") },
                                trailingIcon = {
                                    Icon(Icons.Filled.Close, contentDescription = "Weg", modifier = Modifier.clickable { change(u.ohne(sch)) })
                                },
                            )
                        } else {
                            AssistChip(
                                onClick = { change(u.ohne(sch)) },
                                label = { Text(sch.label) },
                                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Weg") },
                            )
                        }
                    }
                    if (radiusUsed > 0) item { Text("Umkreis ${(radiusUsed / 1000).toInt()} km", style = MaterialTheme.typography.labelMedium) }
                    if (u.vonKi || gemerktHit != null) item { TextButton(onClick = { gemerktOpen = true }) { Text("Gemerkt ›") } }
                }
                if (oldPackage) {
                    Text(
                        "Das Suchpaket auf dem Handy ist älter und kennt noch keine Küchen: nur über Namen wie Pizzeria. Unter Pakete neu laden, wenn es auf dem Server neu gebaut ist.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // A whole sentence through the local AI app, only on a tap, and only when the
            // word list does not know every word.
            val wordListKnows = u != null && u.suchworte.isEmpty() && u.ungedeutet.isEmpty() && !u.kuecheOffen
            if (kiAvailable && selected == null && !whereOpen && category == null && query.trim().length >= 3 &&
                (kind == Kind.ALL || kind == Kind.PLACE) && kiWish?.first != query && !wordListKnows && (gemerktHit == null || ignoreGemerktFor == query)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        kiBusy -> Text("KI liest …", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp))
                        else -> TextButton(onClick = {
                            val asked = query
                            val (la, lo) = center()
                            kiBusy = true
                            kiError = null
                            kiScope.launch {
                                val top = withContext(Dispatchers.IO) { runCatching { Search.topCuisines(context, la, lo) }.getOrDefault(emptyList()) }
                                when (val r = KiSuche.fragen(context, asked, top)) {
                                    is KiSuche.Ergebnis.Verstanden -> {
                                        withContext(Dispatchers.IO) {
                                            runCatching {
                                                Listen.modellGesehen(context, r.modell)
                                                if (Listen.zuletztAn(context)) {
                                                    val (ohne, _) = Gemerkt.ohneOrt(asked) { Search.townNamed(context, it) != null }
                                                    Listen.speichern(context, Gemerkt.merken(Listen.gemerkt(context), ohne, r.suche.copy(ort = ""), System.currentTimeMillis()))
                                                }
                                            }
                                        }
                                        textOnlyFor = null; editWish = null; kiWish = asked to r.suche
                                    }
                                    is KiSuche.Ergebnis.Freigabe -> {
                                        KiSuche.freigabeOeffnen(context, r.intent)
                                        kiError = "Erlaube die Suche in der KI-App, dann noch einmal tippen."
                                    }
                                    is KiSuche.Ergebnis.Fehler -> {
                                        kiError = r.text
                                        if (r.kiOeffnen) KiSuche.kiAppOeffnen(context)
                                    }
                                }
                                kiBusy = false
                            }
                        }) { Text("Satz mit KI deuten") }
                    }
                    kiError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                }
            }

            if (selected == null && !whereOpen && (query.isNotBlank() || category != null)) {
                Card(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    when {
                        !Search.available(context) -> Text(
                            "Das Suchpaket fehlt auf dem Handy. Lade es unter Pakete.",
                            modifier = Modifier.padding(16.dp),
                        )
                        searched && results.isEmpty() -> Text(
                            when {
                                category != null -> "Nichts in der Nähe der Kartenmitte gefunden (1,5 km)."
                                understood != null -> {
                                    val km = (radiusUsed.takeIf { it > 0 } ?: 30_000.0) / 1000
                                    val k = Kuechen.byId(understood?.kueche)
                                    if (k != null) "Keine ${Kuechen.alsText(k)} im Umkreis von ${km.toInt()} km gefunden."
                                    else "Nichts zu „${understood?.text()}“ im Umkreis von ${km.toInt()} km gefunden."
                                }
                                kind == Kind.ALL && areaPick == null -> "Nichts in ${city.name} gefunden. Für eine andere Stadt: Straße und Stadt, z. B. „Kurfürstendamm 10, Berlin“."
                                else -> "Nichts gefunden (${kind.label}, ${areaPick?.label ?: city.name}). Unter „Wo?“ geht auch „Überall“ oder eine andere Stadt."
                            },
                            modifier = Modifier.padding(16.dp),
                        )
                        !searched && results.isEmpty() -> Text("Suche …", modifier = Modifier.padding(16.dp))
                        else -> LazyColumn {
                            if (category != null) {
                                item {
                                    Text(
                                        "${results.size} in der Nähe der Kartenmitte",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
                                    )
                                }
                            }
                            corrected?.let { c ->
                                item {
                                    Text(
                                        "Ähnlich geschrieben: „$c“",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
                                    )
                                }
                            }
                            itemsIndexed(results, key = { _, it -> it.id }) { i, p ->
                                if (p.gruppe.isNotBlank() && (i == 0 || results[i - 1].gruppe != p.gruppe)) {
                                    Text(
                                        p.gruppe,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp),
                                    )
                                }
                                fun show() {
                                    focus.clearFocus()
                                    selected = p
                                    onPlaces(results, p, false)
                                    // A town picked (Berlin while Köln shows): its addresses are searched next.
                                    if (p.kind == "locality" && p.category in setOf("city", "town") && p.name != null && p.name != city.name) {
                                        val town = City(p.name, p.lat, p.lon)
                                        Prefs.setCity(context, town)
                                        keepResults[0] = true
                                        city = town
                                    }
                                }
                                // A street completes the field and keyboard stays, for a house number;
                                // its pin shows the street on the map.
                                val complete: (() -> Unit)? = if (p.kind == "street" && category == null) {
                                    {
                                        val text = p.title + " "
                                        field = TextFieldValue(text, TextRange(text.length))
                                    }
                                } else null
                                PlaceRow(p, onClick = ::show, onComplete = complete)
                            }
                        }
                    }
                }
            }
        }

        if (overviewOpen) {
            val from = remember { center() }
            OverviewScreen(
                centre = from,
                town = city,
                onClose = { overviewOpen = false },
                onPick = { p, list ->
                    overviewOpen = false
                    focus.clearFocus()
                    selected = p
                    onPlaces(list, p, false)
                },
            )
        }

        if (routeTo != null) {
            RouteTop(
                to = routeTo!!,
                fromName = fromName,
                mode = mode,
                nav = if (navigating) nav else null,
                onMode = { mode = it },
                timeLabel = timeLabel(transitAt, arriveBy),
                onTime = { pickTime = true },
                onPickFrom = { picking = "from" },
                onPickTo = { picking = "to" },
                onClose = { closeRoute() },
                // Start and destination change places; "Mein Standort" becomes the destination where it is now.
                onSwap = routeFrom?.let { from ->
                    {
                        val to = routeTo!!
                        routeTo = Place(-3, if (fromIsStop) "stop" else "saved", fromName, null, null, null, null, null, from.lat, from.lon, 0.0)
                        routeFrom = Pt(to.lat, to.lon)
                        fromName = to.title
                        fromIsStop = to.kind == "stop"
                    }
                },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        if (pickTime) {
            TimeDialog(
                initial = transitAt,
                arrive = arriveBy,
                onDismiss = { pickTime = false },
                onNow = { transitAt = null; arriveBy = false; pickTime = false },
                onDone = { at, arrive -> transitAt = at; arriveBy = arrive; pickTime = false },
            )
        }

        if (planning) {
            ModalBottomSheet(
                onDismissRequest = { planning = false },
                sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                RoutePlanner(
                    start = planStart,
                    goal = planGoal,
                    active = planActive,
                    onActive = { planActive = it },
                    onSwap = { val a = planStart; planStart = planGoal; planGoal = a },
                    onClose = { planning = false },
                    onReport = { sheet ->
                        onReportFromMap(listOf("Route planen", lastAction()).filter { it.isNotBlank() }.joinToString(", "), sheet) { report = it; planning = false }
                    },
                    onShow = {
                        val a = planStart; val b = planGoal
                        if (a != null && b != null) { planning = false; beginRoute(a, b) }
                    },
                ) { which ->
                    PlacePicker(
                        title = if (which == "from") "Start" else "Ziel",
                        city = city,
                        resolve = ::resolve,
                        saved = saved,
                        offerHere = which == "from",
                        stationsAround = if (mode == Mode.TRANSIT) (planStart?.takeIf { it.kind != "here" }?.let { Pt(it.lat, it.lon) } ?: Pt(city.lat, city.lon)) else null,
                        onHere = { planStart = herePlace(); planActive = if (planGoal == null) "to" else null },
                        onPick = { p ->
                            if (which == "from") {
                                planStart = p
                                planActive = if (planGoal == null) "to" else null
                            } else {
                                planGoal = p
                                planActive = if (planStart == null) "from" else null
                            }
                        },
                        header = false,
                    )
                }
            }
        }

        picking?.let { which ->
            // Opens over the whole screen: with the keyboard up a half sheet hid the field and the list.
            ModalBottomSheet(
                onDismissRequest = { picking = null },
                sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                PlacePicker(
                    onClose = { picking = null },
                    onReport = { sheet ->
                        val what = "Suche im Feld „${if (which == "from") "Start" else "Ziel"}“"
                        onReportFromMap(listOf(what, lastAction()).filter { it.isNotBlank() }.joinToString(", "), sheet) { report = it; picking = null }
                    },
                    title = if (which == "from") "Start" else "Ziel",
                    city = city,
                    resolve = ::resolve,
                    saved = saved,
                    offerHere = which == "from",
                    stationsAround = pendingFrom?.second
                        ?: routeFrom?.takeIf { which == "to" && fromIsStop }
                        ?: (if (mode == Mode.TRANSIT || routeTo?.kind == "stop") (routeFrom ?: routeTo?.let { Pt(it.lat, it.lon) } ?: Pt(city.lat, city.lon)) else null),
                    onHere = {
                        picking = null
                        fromName = "Mein Standort"; routeFrom = null; fromIsStop = false; askLocation { locateStart() }
                    },
                    onPick = { p ->
                        picking = null
                        when {
                            which == "from" -> { fromName = p.title; routeFrom = Pt(p.lat, p.lon); fromIsStop = p.kind == "stop" }
                            routeTo == null -> startRoute(p)
                            else -> { routeTo = p; if (fromIsStop && p.kind == "stop") mode = Mode.TRANSIT }
                        }
                    },
                )
            }
        }

        // Bottom: attribution, buttons, the picked place. Hidden while typing a search:
        // the keyboard pushed the buttons up over the search mask.
        if (!searchOpen && (selected != null || !(searchFocused || whereOpen))) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    "© OpenStreetMap",
                    modifier = Modifier.background(Color(0xAAFFFFFF)).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
                // With a route, nothing but the route lies over the map.
                if (routeTo == null) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    run {
                        // A route without searching first: start and destination in the planner.
                        FloatingActionButton(onClick = { planStart = herePlace(); planGoal = null; planActive = "to"; planning = true }) {
                            Text("Route", fontWeight = FontWeight.Bold)
                        }
                    }
                    // Tap: settings and packages. Long press: a bug report with a picture of the app.
                    LongPressFab(
                        onClick = { showPackages = true },
                        onLongClick = { onReportFromMap(lastAction(), null) { report = it } },
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = "Einstellungen, lange drücken: Fehler melden")
                    }
                    FloatingActionButton(onClick = {
                        if (locating) return@FloatingActionButton
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED) {
                            locate()
                        } else {
                            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                    }) {
                        Icon(Icons.Filled.LocationOn, contentDescription = "Einmal orten")
                    }
                }
            }
            if (routeTo != null) {
                RouteCard(
                    route = route,
                    trips = trips,
                    trip = trip,
                    busy = routeBusy || (routeFrom == null && locating),
                    error = routeError,
                    hubKnopf = routeHub,
                    navigating = navigating,
                    nav = nav,
                    voiceOn = voiceOn,
                    onVoice = { voiceOn = !voiceOn; Prefs.setVoice(context, voiceOn); if (!voiceOn) Voice.stop() },
                    onTrip = { i ->
                        trip = if (trip == i) null else i
                        trips.getOrNull(i)?.let { onRoute(it.legs.map { l -> l.shape to l.walk }, true) }
                    },
                    onGo = { startNavigation() },
                    onStop = { stopNavigation() },
                )
            } else if (stop != null) {
                StopCard(
                    stop = stop!!,
                    departures = departures,
                    error = depError,
                    hubKnopf = depHub,
                    onRoute = { st -> startRoute(Place(-2, "stop", st.name, null, null, null, null, null, st.lat, st.lon, 0.0)) },
                    onFrom = { st -> pendingFrom = st.name to Pt(st.lat, st.lon); stop = null; picking = "to" },
                    onSave = { st -> namingNew = true; naming = SavedPlace(st.name, st.lat, st.lon) },
                    onClose = { stop = null },
                )
            } else selected?.let { p ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // ← back to the results (or the plain map), as the back gesture does.
                            IconButton(onClick = { selected = null; onPlaces(results, null, false) }, modifier = Modifier.padding(end = 4.dp)) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück")
                            }
                            Text(p.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        }
                        if (p.subtitle.isNotBlank()) Text(p.subtitle, style = MaterialTheme.typography.bodyMedium)
                        if (p.kind != "saved" && p.distance > 0) Text(
                            "${Search.distanceText(p.distance)} von der Kartenmitte bei der Suche",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { startRoute(p) }) { Text("Route") }
                            if (p.kind == "poi" || p.kind == "locality") {
                                OutlinedButton(onClick = {
                                    openInBrowser(context, listOfNotNull(p.name, p.street, p.city ?: city.name.takeIf { p.kind == "poi" }))
                                }) { Text("Im Browser") }
                            }
                            if (p.kind != "saved" && saved.none { Search.metres(it.lat, it.lon, p.lat, p.lon) < 5 }) {
                                OutlinedButton(onClick = {
                                    namingNew = true
                                    naming = SavedPlace(p.title, p.lat, p.lon)
                                }) { Text("Merken") }
                            }
                            if (p.kind == "saved") {
                                saved.firstOrNull { it.lat == p.lat && it.lon == p.lon }?.let { sp ->
                                    OutlinedButton(onClick = { namingNew = false; naming = sp }) { Text("Umbenennen") }
                                }
                            }
                            if (results.size > 1) {
                                OutlinedButton(onClick = {
                                    selected = null
                                    onPlaces(results, null, false)
                                }) { Text("Zur Liste") }
                            }
                            OutlinedButton(onClick = { clearSearch() }) { Text("Schließen") }
                        }
                    }
                }
            }
        }

        naming?.let { sp ->
            NameDialog(
                title = if (namingNew) "Ort merken" else "Ort umbenennen",
                initial = sp.name,
                onDismiss = { naming = null },
                onDone = { name ->
                    if (namingNew) {
                        Prefs.addPlace(context, sp.copy(name = name))
                    } else {
                        Prefs.renamePlace(context, sp, name)
                        selected?.takeIf { it.kind == "saved" && it.lat == sp.lat && it.lon == sp.lon }
                            ?.let { selected = it.copy(name = name) }
                    }
                    saved = Prefs.places(context)
                    naming = null
                },
            )
        }

        if (pickCity) {
            ModalBottomSheet(onDismissRequest = { pickCity = false }) {
                CityPicker(current = city) { picked ->
                    Prefs.setCity(context, picked)
                    city = picked
                    pickCity = false
                }
            }
        }

        if (locating) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).safeDrawingPadding())
        }

        if (layersOpen) {
            ModalBottomSheet(onDismissRequest = { layersOpen = false }) {
                LayersSheet(off = mapOff, onChange = { setOff(it) })
            }
        }

        if (stop != null && routeTo == null && !showPackages) {
            BackHandler { stop = null }
        } else if (navigating && !showPackages) {
            BackHandler { stopNavigation() }
        } else if (routeTo != null && !showPackages) {
            BackHandler { closeRoute() }
        } else if (selected != null && !showPackages) {
            BackHandler { selected = null; onPlaces(results, null, false) }
        } else if ((query.isNotEmpty() || category != null) && !showPackages) {
            BackHandler { clearSearch() }
        }

        if (showPackages && report == null && !gemerktOpen && !kuechenOpen) {
            BackHandler { showPackages = false }
            PackagesScreen(
                state = state,
                onClose = { showPackages = false },
                onShow = { onShowRegion(it); Packages.changed(); showPackages = false },
                onReport = { report = it },
                onGemerkt = { gemerktOpen = true },
                onKuechen = { kuechenOpen = true },
            )
        }
        if (gemerktOpen) GemerktScreen(onClose = { gemerktOpen = false })
        if (kuechenOpen) KuechenScreen(onClose = { kuechenOpen = false })
        if (kuechePick) {
            ModalBottomSheet(onDismissRequest = { kuechePick = false }) {
                KuechePicker(kuechenNah) { k ->
                    understood?.let { editWish = query to it.mitKueche(k) }
                    kuechePick = false
                }
            }
        }

        report?.let { r ->
            ReportScreen(r, onClose = { report = null })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CityPicker(current: City, onPick: (City) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var filter by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<City>>(emptyList()) }
    LaunchedEffect(filter) {
        list = withContext(Dispatchers.IO) { runCatching { Search.cities(context, filter) }.getOrDefault(emptyList()) }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Stadt für die Adresssuche", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            label = { Text("Stadt suchen, z. B. Köln") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(list, key = { "${it.name}${it.lat}" }) { c ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(c) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(c.name, Modifier.weight(1f), fontWeight = if (c == current) FontWeight.Bold else FontWeight.Normal)
                    if (c == current) Text("gewählt", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun PlaceRow(p: Place, onClick: () -> Unit, onComplete: (() -> Unit)? = null) {
    // A tap goes to the place (a street too: the house number is not needed).
    // For a street, "Nr." writes its name into the field so a number can follow.
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = 16.dp, end = if (onComplete != null) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(p.subtitle, if (p.also.isEmpty()) "" else "auch " + p.also.joinToString(", ") { "„$it“" }).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(Search.distanceText(p.distance), style = MaterialTheme.typography.labelMedium)
        if (onComplete != null) {
            TextButton(onClick = onComplete) { Text("+ Nr.") }
        }
    }
}

@Composable
private fun PackagesScreen(
    state: PackagesState,
    onClose: () -> Unit,
    onShow: (String) -> Unit,
    onReport: (Report) -> Unit,
    onGemerkt: () -> Unit = {},
    onKuechen: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var server by remember { mutableStateOf(Prefs.server(context)) }

    var selbst by remember { mutableStateOf(Netz.selbst(context)) }
    LaunchedEffect(Unit) { if (Packages.keinZiel(context) == null) Packages.refresh(context) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
                Text("Einstellungen", style = MaterialTheme.typography.headlineSmall)
            }
            ReportsCard(onOpen = onReport)
            Text("Suche", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onGemerkt) { Text("Gemerkte Suchen") }
                OutlinedButton(onClick = onKuechen) { Text("Küchen") }
            }
            Text("Pakete", style = MaterialTheme.typography.titleLarge)
            Text("Karte, Routing und Suche holt der Hub von deinem Server zu Hause, nur im WLAN. Wo bin ich selbst geht nicht ins Internet. Das Laden läuft im Hintergrund weiter, auch wenn du die App schließt, und macht nach einem Abbruch dort weiter, wo es war.")
            if (!selbst) Button(enabled = !state.busy, onClick = { Packages.refresh(context) }) { Text("Pakete abfragen") }
            if (selbst) NotfallHinweis(onAus = { Netz.setSelbst(context, false); selbst = false; Packages.refresh(context) })
            if (selbst) {
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Notfall: Server, z. B. http://192.168.1.10:8088") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(enabled = !state.busy, onClick = {
                    Prefs.setServer(context, server)
                    server = Prefs.server(context)
                    Packages.refresh(context)
                }) { Text("Selbst verbinden") }
            }

            if (selbst && !Packages.onHomeNetwork(context)) {
                Text("Gerade nicht im WLAN: Downloads sind gesperrt.", color = MaterialTheme.colorScheme.error)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.hub && !selbst) ImHubEinschalten()
            if (state.status.isNotEmpty()) Text(state.status)
            state.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }

            // Grouped by size: cities first, then regions, states and all of Germany.
            val known = Packages.LEVELS.map { it.first }
            val groups = Packages.LEVELS.map { (lvl, heading) -> heading to state.regions.filter { it.level == lvl } } +
                listOf("Weitere" to state.regions.filter { it.level !in known })
            for ((heading, regions) in groups) {
            if (regions.isEmpty()) continue
            if (state.regions.map { it.level }.distinct().size > 1) Text(heading, style = MaterialTheme.typography.titleMedium)
            for (region in regions) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(region.name, style = MaterialTheme.typography.titleMedium)
                        Text("${Packages.mb(region.totalBytes)} · gebaut ${region.built.take(10)}")
                        for (f in region.files) {
                            val mark = if (f.name in region.upToDate) "✓ aktuell" else "neu"
                            Text("${Packages.label(f.name)}: ${Packages.mb(f.size)} · $mark", style = MaterialTheme.typography.bodySmall)
                        }
                        for (src in region.sources) {
                            Text(
                                "${src.name}${if (src.by.isNotBlank()) " · ${src.by}" else ""} · ${src.licence}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (region.attribution.isNotBlank()) {
                            Text(region.attribution, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(4.dp))
                        val active = Prefs.region(context) == region.id
                        if (region.complete) {
                            OutlinedButton(enabled = !active, onClick = {
                                onShow(region.id)
                            }) { Text(if (active) "Wird angezeigt" else "Anzeigen") }
                        } else {
                            Button(enabled = !state.busy, onClick = {
                                // The download's notification needs the permission on Android 13+.
                                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                Packages.download(context, region.id)
                            }) {
                                Text(if (region.upToDate.isEmpty()) "Laden" else "Aktualisieren")
                            }
                        }
                        if (!active && Packages.onPhone(context, region.id)) {
                            var sure by remember(region.id) { mutableStateOf(false) }
                            TextButton(enabled = !state.busy, onClick = {
                                if (sure) Packages.remove(context, region.id) else sure = true
                            }) { Text(if (sure) "Wirklich löschen?" else "Vom Handy löschen") }
                        }
                    }
                }
            }
            }
            Text(
                "Kartendaten © OpenStreetMap-Mitwirkende (ODbL), Karte © OpenMapTiles. Wortliste für Tippfehler: FrequencyWords von Hermit Dave (CC BY-SA 4.0).",
                style = MaterialTheme.typography.bodySmall,
            )
            // Version and the credits the data needs; not on the map itself.
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
            Spacer(Modifier.height(8.dp))
            Text("Wo bin ich? Version $version", style = MaterialTheme.typography.bodySmall)
            val places = remember { mutableStateListOf<SavedPlace>().apply { addAll(Prefs.places(context)) } }
            var renaming by remember { mutableStateOf<SavedPlace?>(null) }
            if (places.isNotEmpty()) {
                Text("Meine Orte", style = MaterialTheme.typography.titleMedium)
                for (sp in places.toList()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sp.name, Modifier.weight(1f))
                        TextButton(onClick = { renaming = sp }) { Text("Umbenennen") }
                        TextButton(onClick = {
                            Prefs.removePlace(context, sp)
                            places.remove(sp)
                        }) { Text("Entfernen") }
                    }
                }
            }
            renaming?.let { sp ->
                NameDialog(title = "Ort umbenennen", initial = sp.name, onDismiss = { renaming = null }) { name ->
                    Prefs.renamePlace(context, sp, name)
                    places.clear()
                    places.addAll(Prefs.places(context))
                    renaming = null
                }
            }
            var always by remember { mutableStateOf(Prefs.alwaysLocate(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Standort dauerhaft an, solange die App offen ist", Modifier.weight(1f))
                Switch(checked = always, onCheckedChange = {
                    always = it
                    Prefs.setAlwaysLocate(context, it)
                    if (!it) Follow.stop(context)
                })
            }
            var nightly by remember { mutableStateOf(Prefs.nightly(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pakete nachts aktualisieren")
                    Text("Gegen 3 Uhr, nur im WLAN und am Ladekabel, und nur wenn es im Hub erlaubt ist", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = nightly, onCheckedChange = {
                    nightly = it
                    Prefs.setNightly(context, it)
                    DownloadWorker.schedule(context)
                })
            }
            // The emergency way out: off unless switched on here, for at most a day.
            Text("Notfall", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notfall: selbst ins Internet")
                    Text(
                        "Nur wenn der Hub gar nicht geht. Dann holt Wo bin ich Pakete von deinem Server und Bus und Bahn von Transitous selbst, " +
                            "höchstens 24 Stunden lang, danach ist es von selbst wieder aus.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = selbst, onCheckedChange = {
                    Netz.setSelbst(context, it)
                    selbst = Netz.selbst(context)
                })
            }
            if (selbst) {
                Text(Netz.GRAPHENE_HINWEIS, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { Netz.appInfoOeffnen(context) }) { Text("App-Info öffnen") }
            }
            var voice by remember { mutableStateOf(Prefs.voice(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sprachansagen beim Navigieren", Modifier.weight(1f))
                Switch(checked = voice, onCheckedChange = {
                    voice = it
                    Prefs.setVoice(context, it)
                    if (!it) Voice.stop()
                })
            }
            Text(
                "Routing auf dem Handy: Valhalla und valhalla-mobile (MIT-Lizenz).",
                style = MaterialTheme.typography.bodySmall,
            )
            // Transitous asks for a visible link to its sources.
            Text(
                "Bus und Bahn: Transitous, online nur bei einer Verbindungssuche. Fahrplandaten: transitous.org/sources",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://transitous.org/sources/")))
                    }
                },
            )
            Text(
                "Schrift Noto Sans: SIL Open Font License 1.1. Quellcode: GPL-3.0, github.com/Xzero3007/wo-bin-ich-",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Above the map while a route shows: destination, start and the way of travel; while navigating, the next turn. */
@Composable
private fun RouteTop(
    to: Place,
    fromName: String,
    mode: Mode,
    nav: NavState?,
    onMode: (Mode) -> Unit,
    timeLabel: String,
    onTime: () -> Unit,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onClose: () -> Unit,
    /** Swaps start and destination; null while the start isn't known yet. */
    onSwap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (nav != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    val next = nav.next
                    if (nav.off) Text("Abseits der Route …", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    Text(Geo.distanceText(nav.toNext), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(next?.instruction ?: "Ziel erreicht", style = MaterialTheme.typography.titleMedium)
                }
            }
            return@Column
        }
        // One slim bar: nothing else lies over the map while a route shows.
        Surface(shape = RoundedCornerShape(18.dp), shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Route schließen") }
                    Column(Modifier.weight(1f)) {
                        // Tap either line to choose another start or destination.
                        Text(
                            "$fromName ✎",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onPickFrom).padding(vertical = 4.dp),
                        )
                        Text(
                            "${to.title} ✎",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onPickTo).padding(vertical = 4.dp),
                        )
                    }
                    IconButton(onClick = { onSwap?.invoke() }, enabled = onSwap != null) {
                        Text("⇅", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Row(Modifier.padding(start = 48.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (m in Mode.entries) {
                        val icon = when (m) { Mode.FOOT -> "🚶"; Mode.BIKE -> "🚲"; Mode.CAR -> "🚗"; Mode.TRANSIT -> "🚆" }
                        FilterChip(selected = mode == m, onClick = { onMode(m) }, label = { Text(icon) })
                    }
                    if (mode == Mode.TRANSIT) {
                        Spacer(Modifier.weight(1f))
                        AssistChip(onClick = onTime, label = { Text("$timeLabel ▾", maxLines = 1) })
                    }
                }
            }
        }
    }
}

/** Below the map while a route shows: length and time, the turns or the connections, and the buttons. */
@Composable
private fun RouteCard(
    route: Route?,
    trips: List<Itinerary>,
    trip: Int?,
    busy: Boolean,
    error: String?,
    hubKnopf: Boolean,
    navigating: Boolean,
    nav: NavState?,
    voiceOn: Boolean,
    onVoice: () -> Unit,
    onTrip: (Int) -> Unit,
    onGo: () -> Unit,
    onStop: () -> Unit,
) {
    // Three heights, pulled by the grip or tapped: 0 only the summary (the map is free),
    // 1 the connections or turns, 2 nearly the whole screen.
    var level by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(1) }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val listMax = if (level == 2) (screen * 0.62f).dp else 240.dp
    var pulled by remember { mutableStateOf(0f) }
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { pulled = 0f },
                            onDragEnd = {
                                if (pulled < -40) level = minOf(2, level + 1)
                                if (pulled > 40) level = maxOf(0, level - 1)
                            },
                        ) { _, dy -> pulled += dy }
                    }
                    .clickable { level = if (level == 2) 0 else level + 1 }
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(40.dp).height(5.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp)))
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (hubKnopf) ImHubEinschalten()
            // The summary and the buttons are always there.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shown = trips.getOrNull(trip ?: 0)
                Column(Modifier.weight(1f)) {
                    when {
                        navigating && nav != null -> Text("Noch ${Geo.distanceText(nav.left)}", style = MaterialTheme.typography.titleMedium)
                        route != null -> Text("${Geo.durationText(route.time)} · ${Geo.distanceText(route.length)}", style = MaterialTheme.typography.titleMedium)
                        shown != null -> {
                            Text("${Geo.durationText(shown.seconds)} · an ${shown.end}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "ab ${shown.start} · " + shown.legs.filter { !it.walk }.joinToString(" → ") { it.line.ifBlank { Transit.modeName(it.mode) } },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (navigating) {
                    Button(onClick = onStop) { Text("Beenden") }
                } else if (route != null) {
                    Button(onClick = onGo) { Text("Los") }
                }
            }
            if (level > 0) {
                if (route != null && !navigating) {
                    LazyColumn(Modifier.heightIn(max = listMax)) {
                        items(route.maneuvers) { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(m.instruction, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                if (m.length > 0) Text(Geo.distanceText(m.length), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                } else if (trips.isNotEmpty()) {
                    LazyColumn(Modifier.heightIn(max = listMax)) {
                        items(trips.size) { i ->
                            val t = trips[i]
                            Column(Modifier.fillMaxWidth().clickable { onTrip(i) }.padding(vertical = 8.dp)) {
                                Text(
                                    "${t.start} – ${t.end} · ${Geo.durationText(t.seconds)} · ${if (t.transfers == 0) "direkt" else "${t.transfers}× umsteigen"}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (trip == i) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    t.legs.filter { !it.walk }.joinToString(" → ") { it.line.ifBlank { Transit.modeName(it.mode) } },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (trip == i) {
                                    for (l in t.legs) {
                                        val what = if (l.walk) "${Transit.modeName(l.mode)} ${if (l.distance > 0) Geo.distanceText(l.distance) else ""}".trim()
                                        else "${Transit.modeName(l.mode)} ${l.line}${if (l.headsign.isNotBlank()) " Richtung ${l.headsign}" else ""}"
                                        val late = if (l.plannedStart.isNotBlank()) " (statt ${l.plannedStart})" else ""
                                        val track = if (l.track.isNotBlank()) ", Gleis ${l.track}" else ""
                                        Text("${l.start}$late ${l.from}$track", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                                        Text("   $what → ${l.to} (an ${l.end})", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    Text("Verbindungen: Transitous", style = MaterialTheme.typography.labelSmall)
                }
                if (route != null || navigating) {
                    OutlinedButton(onClick = onVoice) { Text(if (voiceOn) "Ansagen: an" else "Ansagen: aus") }
                }
            }
        }
    }
}

/** Asks for a place's name; the keyboard opens with the old name selected. */
@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Name, z. B. Zuhause") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (text.text.isNotBlank()) onDone(text.text.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(enabled = text.text.isNotBlank(), onClick = { onDone(text.text.trim()) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** "Abfahrt jetzt", "Abfahrt heute 17:30", "Ankunft morgen 08:00", "Abfahrt Mo., 1.12. 09:15". */
private fun timeLabel(at: java.time.LocalDateTime?, arrive: Boolean): String {
    if (at == null) return "Abfahrt jetzt"
    val what = if (arrive) "Ankunft" else "Abfahrt"
    val today = java.time.LocalDate.now()
    val day = when (at.toLocalDate()) {
        today -> "heute"
        today.plusDays(1) -> "morgen"
        else -> at.format(java.time.format.DateTimeFormatter.ofPattern("EE, d.M.", java.util.Locale.GERMANY))
    }
    return "$what $day ${at.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}"
}

/** Departure or arrival time for bus and train: a day (today and the next six) and a time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    initial: java.time.LocalDateTime?,
    arrive: Boolean,
    onDismiss: () -> Unit,
    onNow: () -> Unit,
    onDone: (java.time.LocalDateTime, Boolean) -> Unit,
) {
    val start = initial ?: java.time.LocalDateTime.now()
    val clock = androidx.compose.material3.rememberTimePickerState(start.hour, start.minute, is24Hour = true)
    var day by remember { mutableStateOf(start.toLocalDate()) }
    var arriving by remember { mutableStateOf(arrive) }
    val today = java.time.LocalDate.now()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wann?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !arriving, onClick = { arriving = false }, label = { Text("Abfahrt") })
                    FilterChip(selected = arriving, onClick = { arriving = true }, label = { Text("Ankunft") })
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(7) { i ->
                        val d = today.plusDays(i.toLong())
                        val label = when (i) {
                            0 -> "Heute"
                            1 -> "Morgen"
                            else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EE d.M.", java.util.Locale.GERMANY))
                        }
                        FilterChip(selected = day == d, onClick = { day = d }, label = { Text(label) })
                    }
                }
                androidx.compose.material3.TimeInput(state = clock)
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(day.atTime(clock.hour, clock.minute), arriving) }) { Text("Suchen") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onNow) { Text("Jetzt") }
                TextButton(onClick = onDismiss) { Text("Abbrechen") }
            }
        },
    )
}

/**
 * Start or destination typed in the route view: saved places at once, then
 * addresses, streets and places of the chosen town as you type. A street
 * fills the field so a house number can follow.
 */
/** "Mein Standort" as a route's start: the position is asked for when the route is shown. */
private fun herePlace() = Place(-1, "here", "Mein Standort", null, null, null, null, null, 0.0, 0.0, 0.0)

/**
 * The route planner: start and destination, each tapped to choose it (my
 * position, a saved place or a search below). With both set, "Route zeigen".
 */
@Composable
private fun RoutePlanner(
    start: Place?,
    goal: Place?,
    active: String?,
    onActive: (String?) -> Unit,
    onSwap: () -> Unit,
    onClose: () -> Unit,
    onReport: (android.view.View) -> Unit,
    onShow: () -> Unit,
    picker: @Composable (String) -> Unit,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    BackHandler(enabled = active != null && start != null && goal != null) { onActive(null) }
    Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
            Text("Route planen", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { onReport(view) }) { Text("🐞") }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                @Composable
                fun field(which: String, label: String, p: Place?) {
                    val on = active == which
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().clickable { onActive(which) },
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                p?.title ?: if (which == "from") "Start wählen" else "Ziel wählen",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (p == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                field("from", "START", start)
                field("to", "ZIEL", goal)
            }
            // My position can only be a start: swapping needs two places.
            IconButton(onClick = onSwap, enabled = start != null && goal != null && start.kind != "here") {
                Text("⇅", style = MaterialTheme.typography.titleLarge)
            }
        }
        if (active == null && start != null && goal != null) {
            Button(onClick = onShow, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Route zeigen") }
        }
        if (active != null) {
            Box(Modifier.weight(1f)) { key(active) { picker(active) } }
        }
    }
}

@Composable
private fun PlacePicker(
    title: String,
    city: City,
    /** Turns the mask's "where" into a place to search (the map's view and middle come from the map). */
    resolve: (Area?, City) -> Area,
    saved: List<SavedPlace>,
    offerHere: Boolean,
    onHere: () -> Unit,
    onPick: (Place) -> Unit,
    /** Set for a route from a stop or by bus and train: stops come first, around this point. */
    stationsAround: Pt? = null,
    /** A bug report from here: gets this sheet's own view, so its picture shows the sheet too. */
    onReport: ((android.view.View) -> Unit)? = null,
    /** Closes the sheet (the ← beside the title). */
    onClose: () -> Unit = {},
    /** False inside the route planner, which has its own title row. */
    header: Boolean = true,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    var field by remember { mutableStateOf(TextFieldValue("")) }
    var found by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    // The same search mask as on the map: what, house number, where (this sheet's own town).
    var kind by remember { mutableStateOf(Prefs.searchKind(context)) }
    var number by remember { mutableStateOf("") }
    var town by remember { mutableStateOf(city) }
    var area by remember { mutableStateOf<Area?>(null) }
    var whereOpen by remember { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(enabled = whereOpen) { whereOpen = false }
    LaunchedEffect(field.text, kind, number, town, area) {
        val q = field.text
        if (q.isBlank()) { found = emptyList(); searched = false; return@LaunchedEffect }
        delay(250)
        found = withContext(Dispatchers.IO) {
            val places = runCatching {
                if (kind == Kind.ALL && area == null) Search.find(context, q, town.lat, town.lon, radius = 15_000.0, townName = town.name, from = "picker")
                else Search.findMasked(context, kind, q, number, resolve(area, town), from = "picker")
            }.getOrDefault(emptyList())
            val at = stationsAround?.takeIf { kind == Kind.ALL } ?: return@withContext places
            val stops = runCatching { Search.stops(context, q, at.lat, at.lon) }.getOrDefault(emptyList())
            stops + places
        }
        searched = true
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (header) 16.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (header) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // ← closes "Wo?" first, then the sheet; the back gesture does the same.
            IconButton(onClick = { if (whereOpen) whereOpen = false else onClose() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück")
            }
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (onReport != null) {
                IconButton(onClick = { onReport(view) }) { Text("🐞") }
            }
        }
        SearchMask(
            kind = kind,
            onKind = { kind = it; Prefs.setSearchKind(context, it); if (it == Kind.TOWN) whereOpen = false },
            number = number,
            onNumber = { number = it },
            whereLabel = area?.label ?: town.name,
            whereHint = whereHint(area),
            whereOpen = whereOpen,
            onWhere = { whereOpen = !whereOpen },
            showNumber = false,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                label = { Text(fieldLabel(kind, stationsAround != null && kind == Kind.ALL)) },
                singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            if (kind == Kind.STREET) NumberField(number, { number = it })
        }
        if (whereOpen) {
            Box(Modifier.weight(1f)) { WhereList(town = town, current = area) { a, t -> town = t; area = a; whereOpen = false } }
        } else LazyColumn(Modifier.weight(1f)) {
            if (field.text.isBlank()) {
                if (offerHere) item {
                    Text(
                        "Mein Standort",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onHere).padding(vertical = 12.dp),
                    )
                }
                items(saved) { sp ->
                    Text(
                        sp.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable {
                            onPick(Place(-1, "saved", sp.name, null, null, null, null, null, sp.lat, sp.lon, 0.0))
                        }.padding(vertical = 12.dp),
                    )
                }
            } else {
                if (!searched && found.isEmpty()) item {
                    Text("Suche …", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp))
                }
                if (searched && found.isEmpty()) item {
                    Text(
                        "Nichts gefunden (${kind.label}, ${area?.label ?: town.name}). Unter „Wo?“ geht auch „Überall“ oder eine andere Stadt.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                items(found, key = { it.id }) { p ->
                    val complete: (() -> Unit)? = if (p.kind == "street") {
                        { val t = p.title + " "; field = TextFieldValue(t, TextRange(t.length)) }
                    } else null
                    PlaceRow(p, onClick = { onPick(p) }, onComplete = complete)
                }
            }
        }
    }
}

/** What the field asks for, by the mask's kind. */
private fun fieldLabel(kind: Kind, stopsFirst: Boolean) = when (kind) {
    Kind.ALL -> if (stopsFirst) "Haltestelle, Adresse oder Ort" else "Adresse, Straße oder Ort"
    Kind.STREET -> "Straße"
    Kind.PLACE -> "Name oder Art (Café, Apotheke, Fitness …)"
    Kind.TOWN -> "Stadt oder Ortsteil"
    Kind.STOP -> "Haltestelle oder Bahnhof"
}

/** The small grey words beside "Wo?". */
private fun whereHint(a: Area?) = when (a?.type) {
    null, Area.TOWN -> "ganze Stadt"
    Area.DISTRICT -> "nur dieser Ortsteil"
    Area.VIEW -> "was die Karte zeigt"
    else -> "Nächste zuerst"
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isLetterOrDigit() || it == ' ' }.take(6)) },
        label = { Text("Nr.") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii),
        modifier = Modifier.width(84.dp),
    )
}

/**
 * The search mask: what is looked for (Alles, Straße, Ort, Stadt,
 * Haltestelle), where ("Wo?", not for towns, which are looked for
 * everywhere) and, for a street, its house number.
 */
@Composable
private fun SearchMask(
    kind: Kind,
    onKind: (Kind) -> Unit,
    number: String,
    onNumber: (String) -> Unit,
    whereLabel: String,
    whereHint: String,
    whereOpen: Boolean,
    onWhere: () -> Unit,
    modifier: Modifier = Modifier,
    /** False where the house number sits beside the sheet's own field. */
    showNumber: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("WAS SUCHST DU?", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in Kind.entries) FilterChip(selected = kind == k, onClick = { onKind(k) }, label = { Text(k.label) })
        }
        if (kind != Kind.TOWN) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("WO?", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AssistChip(
                    onClick = onWhere,
                    label = { Text("📍 $whereLabel ${if (whereOpen) "▴" else "▾"}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    whereHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (kind == Kind.STREET && showNumber) NumberField(number, onNumber)
            }
        }
    }
}

/**
 * Where the mask searches: the whole town (the default), one of its
 * districts, what the map shows, everywhere, or another town (typed into
 * the filter). [onPick] gets the area (null: the whole town) and its town.
 */
@Composable
private fun WhereList(town: City, current: Area?, onPick: (Area?, City) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var filter by remember { mutableStateOf("") }
    var districts by remember(town) { mutableStateOf<List<District>>(emptyList()) }
    var others by remember { mutableStateOf<List<City>>(emptyList()) }
    var favs by remember { mutableStateOf(Prefs.whereFavs(context)) }
    fun isFav(f: WhereFav) = favs.any { it.town.name == f.town.name && it.district?.name == f.district?.name }
    fun toggle(f: WhereFav) {
        favs = if (isFav(f)) favs.filterNot { it.town.name == f.town.name && it.district?.name == f.district?.name } else favs + f
        Prefs.setWhereFavs(context, favs)
    }
    LaunchedEffect(town) {
        districts = withContext(Dispatchers.IO) { runCatching { Search.districts(context, town) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(filter) {
        others = if (filter.trim().length < 2) emptyList() else {
            delay(200)
            withContext(Dispatchers.IO) { runCatching { Search.cities(context, filter, 8) }.getOrDefault(emptyList()) }
                .filter { it.name != town.name }
        }
    }
    @Composable
    fun row(text: String, sub: String?, chosen: Boolean, fav: WhereFav? = null, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick)
                .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .padding(start = 16.dp, end = if (fav != null) 0.dp else 16.dp, top = if (fav != null) 0.dp else 12.dp, bottom = if (fav != null) 0.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f), fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (fav != null) {
                // ☆ keeps this town or district at the top of the list; ★ takes it out again.
                val on = isFav(fav)
                IconButton(onClick = { toggle(fav) }) {
                    Text(if (on) "★" else "☆", color = if (on) Color(0xFFE0A526) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
    @Composable
    fun header(text: String) = Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
    )
    val f = filter.trim().lowercase()
    val shown = districts.filter { f.isEmpty() || it.name.lowercase().contains(f) }
    Column {
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            label = { Text("Ortsteil oder andere Stadt") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            val favShown = favs.filter { f.isEmpty() || it.label.lowercase().contains(f) }
            if (favShown.isNotEmpty()) {
                item { header("★ FAVORITEN") }
                items(favShown, key = { "f:${it.label}" }) { fv ->
                    val chosen = if (fv.district == null) fv.town.name == town.name && (current == null || current.type == Area.TOWN)
                    else current?.type == Area.DISTRICT && current.label == fv.label
                    row(fv.label, if (fv.district == null) "ganze Stadt" else "Ortsteil", chosen, fv) {
                        if (fv.district == null) onPick(null, fv.town) else onPick(Area.district(fv.town, fv.district), fv.town)
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
            }
            item { row("Ganz ${town.name}", "ganze Stadt", current == null || current.type == Area.TOWN, WhereFav(town)) { onPick(null, town) } }
            if (f.isEmpty()) {
                item { row("Hier auf der Karte", "sichtbarer Ausschnitt", current?.type == Area.VIEW) { onPick(Area(Area.VIEW, "Hier auf der Karte", 0.0, 0.0, null, town), town) } }
                item { row("Überall", "Nächste zuerst", current?.type == Area.EVERYWHERE) { onPick(Area(Area.EVERYWHERE, "Überall", 0.0, 0.0, null, town), town) } }
            }
            if (shown.isNotEmpty()) item {
                Text(
                    "ORTSTEILE VON ${town.name.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
                )
            }
            items(shown, key = { "d:${it.name}" }) { d ->
                row(d.name, "Ortsteil", current?.type == Area.DISTRICT && current.label.endsWith("› ${d.name}"), WhereFav(town, d)) { onPick(Area.district(town, d), town) }
            }
            if (others.isNotEmpty()) item {
                Text(
                    "ANDERE STADT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
                )
            }
            items(others, key = { "c:${it.name}:${it.lat}" }) { c -> row(c.name, "ganze Stadt", false, WhereFav(c)) { onPick(null, c) } }
            if (districts.isEmpty() && f.isEmpty()) item {
                Text(
                    "Für ${town.name} kennt das Suchpaket keine Ortsteile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/**
 * Looks a place up in the phone's browser (a web search for its name, street
 * and town), only when the button is pressed: nothing is sent otherwise.
 */
private fun openInBrowser(context: android.content.Context, words: List<String>) {
    val q = java.net.URLEncoder.encode(words.filter { it.isNotBlank() }.joinToString(" "), "UTF-8")
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://duckduckgo.com/?q=$q"))
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Kein Browser gefunden.", Toast.LENGTH_SHORT).show() }
}

/** Red while the emergency switch lets the app go online by itself, with the way to switch it off. */
@Composable
private fun NotfallHinweis(onAus: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bis = remember { Netz.bis(context) }
    val uhr = remember(bis) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(bis)) }
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Wo bin ich darf gerade selbst ins Internet (bis $uhr).",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAus) { Text("Ausschalten") }
        }
    }
}

/** Opens the hub's switches for maps and bus and train (when the hub said they are off). */
@Composable
private fun ImHubEinschalten() {
    val context = androidx.compose.ui.platform.LocalContext.current
    TextButton(onClick = { HubKarte.einstellungenOeffnen(context) }) { Text("Im Hub einschalten") }
}

/** A tapped stop: its name, lines, route buttons and the next departures (online). */
@Composable
private fun StopCard(
    stop: Stop,
    departures: List<Departure>?,
    error: String?,
    hubKnopf: Boolean,
    onRoute: (Stop) -> Unit,
    onFrom: (Stop) -> Unit,
    onSave: (Stop) -> Unit,
    onClose: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stop.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Schließen") }
            }
            Text(stop.kindText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (stop.lines.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(stop.lines.take(16)) { line -> LineBadge(line, null) }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onRoute(stop) }) { Text("Route hierher") }
                OutlinedButton(onClick = { onFrom(stop) }) { Text("Ab hier") }
                OutlinedButton(onClick = { onSave(stop) }) { Text("Merken") }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Nächste Abfahrten", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("online · Transitous", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                error != null -> Column {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (hubKnopf) ImHubEinschalten()
                }
                departures == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                departures.isEmpty() -> Text("Keine Abfahrten in nächster Zeit.", style = MaterialTheme.typography.bodySmall)
                else -> LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(departures) { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LineBadge(d.line.ifBlank { Transit.modeName(d.mode) }, d.mode)
                            Text(d.headsign, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            if (d.track.isNotBlank()) Text("Gl. ${d.track}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val late = d.delay >= 2
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    when {
                                        d.cancelled -> "fällt aus"
                                        d.minutes <= 0 -> "jetzt"
                                        d.minutes < 20 -> "${d.minutes} Min."
                                        else -> d.time
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (late || d.cancelled) MaterialTheme.colorScheme.error else Color.Unspecified,
                                )
                                if (late && !d.cancelled) Text("+${d.delay}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A line's name on its kind's colour: S green and round, U blue, tram red, bus yellow. */
@Composable
private fun LineBadge(line: String, mode: String?) {
    val kind = when {
        mode == "SUBURBAN" || line.startsWith("S") && line.drop(1).all { it.isDigit() } -> "sbahn"
        mode == "SUBWAY" || mode == "METRO" || line.startsWith("U") && line.drop(1).all { it.isDigit() } -> "ubahn"
        mode == "TRAM" -> "tram"
        mode == "BUS" || mode == "COACH" -> "bus"
        mode != null && mode.contains("RAIL") -> "train"
        else -> "ubahn"
    }
    val (bg, fg) = when (kind) {
        "sbahn" -> Color(0xFF2E7D32) to Color.White
        "tram" -> Color(0xFFC62828) to Color.White
        "bus" -> Color(0xFFFBC02D) to Color(0xFF1F2328)
        "train" -> Color(0xFF37474F) to Color.White
        else -> Color(0xFF1565C0) to Color.White
    }
    val shape = if (kind == "sbahn" || kind == "bus") RoundedCornerShape(11.dp) else RoundedCornerShape(4.dp)
    Box(Modifier.heightIn(min = 22.dp).widthIn(min = 40.dp).background(bg, shape).padding(horizontal = 6.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Text(line, color = fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Which symbols the map shows: transit kinds and place groups; kept in the settings. */
@Composable
private fun LayersSheet(off: Set<String>, onChange: (Set<String>) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val hasStops = remember { Search.hasStops(context) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).navigationBarsPadding().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Auf der Karte zeigen", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("BUS & BAHN", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, name) in MapLayers.TRANSIT) {
                val on = id !in off
                FilterChip(
                    selected = on,
                    onClick = { onChange(if (on) off + id else off - id) },
                    label = { Text(name) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!hasStops) {
            Text(
                "Dein Suchpaket hat noch keine Haltestellen. Baue das Paket auf dem Server mit dem neuen Packager neu und lade es dann unter Pakete.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text("ORTE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (g in MapLayers.GROUPS) {
            val on = g.id !in off
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(if (on) off + g.id else off - g.id) }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(20.dp).height(20.dp).background(Color(g.color), RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(g.hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Switch(checked = on, onCheckedChange = { onChange(if (on) off + g.id else off - g.id) })
            }
        }
        Text(
            "Alles kommt aus dem Suchpaket auf dem Handy, ohne Internet. Nur die Abfahrtszeiten an einer Haltestelle werden online geholt, wenn du sie antippst.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
    }
}

/** A floating button that also takes a long press (Material's has none). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LongPressFab(onClick: () -> Unit, onLongClick: () -> Unit, content: @Composable () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).combinedClickable(
            onClick = onClick,
            onLongClick = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onLongClick()
            },
        ),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
