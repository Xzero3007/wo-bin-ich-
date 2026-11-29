package io.github.xzero3007.wobinich

import android.Manifest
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        mapView = MapView(this)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { m ->
            map = m
            val (lat, lon, zoom) = Prefs.camera(this)
            m.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
            m.uiSettings.isRotateGesturesEnabled = true
            m.uiSettings.isCompassEnabled = true
            loadStyle(force = true)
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
                    onPlaces = { list, sel, fit -> showPlaces(list, sel, fit = fit) },
                )
            }
        }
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
            showPlaces(places, picked, move = false)
        }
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

    companion object {
        private const val PLACES = "places"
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
        if (Prefs.alwaysLocate(this) && granted) Follow.start(this) { moveTo(it) }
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
    override fun onDestroy() { mapView.onDestroy(); super.onDestroy() }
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
    onPlaces: (List<Place>, Place?, Boolean) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showPackages by remember { mutableStateOf(false) }
    val state by Packages.state.collectAsState()
    var locating by remember { mutableStateOf(false) }

    // TextFieldValue, so a picked street can put the cursor after its name.
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val query = field.text
    var category by remember { mutableStateOf<Category?>(null) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var searched by remember { mutableStateOf(false) }
    // Addresses and streets are searched only around this town.
    var city by remember { mutableStateOf(Prefs.city(context)) }
    var pickCity by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(Prefs.places(context)) }
    val focus = LocalFocusManager.current

    LaunchedEffect(state.revision) { if (state.revision > 0) onPackagesChanged() }

    // Searches run on the phone's search package, a moment after typing stops.
    LaunchedEffect(query, category, state.revision, city) {
        val cat = category
        if (query.isBlank() && cat == null) {
            results = emptyList(); searched = false
            if (selected == null) onPlaces(emptyList(), null, false)
            return@LaunchedEffect
        }
        if (cat == null) delay(250)
        val (lat, lon) = center()
        val found = withContext(Dispatchers.IO) {
            runCatching {
                if (cat != null) Search.nearby(context, cat.ids, lat, lon) else Search.find(context, query, city.lat, city.lon, radius = 15_000.0)
            }.getOrDefault(emptyList())
        }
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

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) locate()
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

        // Top: search field, category chips, results.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(shape = RoundedCornerShape(28.dp), shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                TextField(
                    value = field,
                    onValueChange = { field = it; category = null },
                    placeholder = { Text("Adresse, Straße oder Ort suchen") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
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
                    modifier = Modifier.fillMaxWidth(),
                )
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

            if (selected == null) {
                AssistChip(
                    onClick = { pickCity = true },
                    label = { Text("Stadt: ${city.name} ▾") },
                    colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            }

            if (selected == null) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            if (selected == null && (query.isNotBlank() || category != null)) {
                Card(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    when {
                        !Search.available(context) -> Text(
                            "Das Suchpaket fehlt auf dem Handy. Lade es unter Pakete.",
                            modifier = Modifier.padding(16.dp),
                        )
                        searched && results.isEmpty() -> Text(
                            if (category != null) "Nichts in der Nähe der Kartenmitte gefunden (1,5 km)." else "Nichts gefunden.",
                            modifier = Modifier.padding(16.dp),
                        )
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
                            items(results, key = { it.id }) { p ->
                                fun show() {
                                    focus.clearFocus()
                                    selected = p
                                    onPlaces(results, p, false)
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

        // Bottom: attribution, buttons, the picked place.
        Column(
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FloatingActionButton(onClick = { showPackages = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Pakete")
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
            selected?.let { p ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.title, style = MaterialTheme.typography.titleMedium)
                        if (p.subtitle.isNotBlank()) Text(p.subtitle, style = MaterialTheme.typography.bodyMedium)
                        if (p.kind != "saved") Text(
                            "${Search.distanceText(p.distance)} von der Kartenmitte bei der Suche",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (p.kind != "saved" && saved.none { Search.metres(it.lat, it.lon, p.lat, p.lon) < 5 }) {
                                OutlinedButton(onClick = {
                                    Prefs.addPlace(context, SavedPlace(p.title, p.lat, p.lon))
                                    saved = Prefs.places(context)
                                }) { Text("Merken") }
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

        if (selected != null && !showPackages) {
            BackHandler { selected = null; onPlaces(results, null, false) }
        } else if ((query.isNotEmpty() || category != null) && !showPackages) {
            BackHandler { clearSearch() }
        }

        if (showPackages) {
            BackHandler { showPackages = false }
            PackagesScreen(state = state, onClose = { showPackages = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CityPicker(current: City, onPick: (City) -> Unit) {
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
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onComplete ?: onClick)
            .padding(start = 16.dp, end = if (onComplete != null) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.subtitle.isNotBlank()) {
                Text(
                    p.subtitle,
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
            IconButton(onClick = onClick) { Icon(Icons.Filled.LocationOn, contentDescription = "Auf der Karte zeigen") }
        }
    }
}

@Composable
private fun PackagesScreen(state: PackagesState, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var server by remember { mutableStateOf(Prefs.server(context)) }

    LaunchedEffect(Unit) { if (server.isNotBlank()) Packages.refresh(context) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
                Text("Pakete", style = MaterialTheme.typography.headlineSmall)
            }
            Text("Karte, Routing und Suche kommen von deinem Server zu Hause und werden nur im WLAN geladen.")
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { Text("Server, z. B. http://192.168.1.10:8088") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(enabled = !state.busy, onClick = {
                Prefs.setServer(context, server)
                server = Prefs.server(context)
                Packages.refresh(context)
            }) { Text("Verbinden") }

            if (!Packages.onHomeNetwork(context)) {
                Text("Gerade nicht im WLAN: Downloads sind gesperrt.", color = MaterialTheme.colorScheme.error)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.status.isNotEmpty()) Text(state.status)
            state.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }

            for (region in state.regions) {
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
                                Prefs.setRegion(context, region.id)
                                Packages.changed()
                                onClose()
                            }) { Text(if (active) "Wird angezeigt" else "Anzeigen") }
                        } else {
                            Button(enabled = !state.busy, onClick = { Packages.download(context, region.id) }) {
                                Text(if (region.upToDate.isEmpty()) "Laden" else "Aktualisieren")
                            }
                        }
                    }
                }
            }
            Text(
                "Kartendaten © OpenStreetMap-Mitwirkende (ODbL), Karte © OpenMapTiles.",
                style = MaterialTheme.typography.bodySmall,
            )
            // Version and the credits the data needs; not on the map itself.
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
            Spacer(Modifier.height(8.dp))
            Text("Wo bin ich? Version $version", style = MaterialTheme.typography.bodySmall)
            val places = remember { mutableStateListOf<SavedPlace>().apply { addAll(Prefs.places(context)) } }
            if (places.isNotEmpty()) {
                Text("Meine Orte", style = MaterialTheme.typography.titleMedium)
                for (sp in places.toList()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sp.name, Modifier.weight(1f))
                        TextButton(onClick = {
                            Prefs.removePlace(context, sp)
                            places.remove(sp)
                        }) { Text("Entfernen") }
                    }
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
            Text(
                "Schrift Noto Sans: SIL Open Font License 1.1. Quellcode: GPL-3.0, github.com/Xzero3007/wo-bin-ich-",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
