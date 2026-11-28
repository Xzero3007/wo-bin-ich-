package io.github.xzero3007.wobinich

import android.Manifest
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

class MainActivity : ComponentActivity() {
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    /** The map file the shown style uses, to reload only when it changed. */
    private var shownMap: String? = null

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
        m.setStyle(Style.Builder().fromJson(json)) { style = it }
    }

    @SuppressLint("MissingPermission") // asked for before Locate.once
    private fun showLocation(fix: Fix) {
        val location = when (fix) {
            is Fix.Found -> fix.location
            Fix.Off -> {
                Toast.makeText(this, "Standort ist in den Einstellungen des Handys ausgeschaltet.", Toast.LENGTH_LONG).show()
                return
            }
            Fix.NoSignal -> {
                Toast.makeText(this, "Kein Standort empfangen. Am Fenster oder draußen klappt es meist.", Toast.LENGTH_LONG).show()
                return
            }
        }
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
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() {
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

@Composable
private fun App(
    mapView: MapView,
    hasMap: () -> Boolean,
    onPackagesChanged: () -> Unit,
    onLocation: (Fix) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showPackages by remember { mutableStateOf(false) }
    val state by Packages.state.collectAsState()
    var locating by remember { mutableStateOf(false) }

    LaunchedEffect(state.revision) { if (state.revision > 0) onPackagesChanged() }

    fun locate() {
        locating = true
        Locate.once(context) { locating = false; onLocation(it) }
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

        Column(
            Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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

        Text(
            "© OpenStreetMap",
            modifier = Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(8.dp)
                .background(Color(0xAAFFFFFF)).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelSmall,
        )

        if (locating) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter).safeDrawingPadding())
        }

        if (showPackages) {
            BackHandler { showPackages = false }
            PackagesScreen(state = state, onClose = { showPackages = false })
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
        }
    }
}
