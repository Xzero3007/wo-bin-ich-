package io.github.xzero3007.wobinich

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The overviews: important places by group (Notfall, Unterwegs, …), each
 * a list by kind, nearest first or A–Z. All from the search package on
 * the phone. A tap shows the place on the map, with "Route".
 *
 * [centre] is where "nearest" is measured from (the map's middle);
 * [town] is the search town, offered under "Wo?".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    centre: Pair<Double, Double>,
    town: City,
    onClose: () -> Unit,
    onPick: (Place, List<Place>) -> Unit,
) {
    val context = LocalContext.current
    var group by remember { mutableStateOf<Overview?>(null) }
    var type by remember { mutableStateOf<PlaceType?>(null) }
    var byName by remember { mutableStateOf(false) }
    // Null: around the map's middle; else around this town's centre.
    var where by remember { mutableStateOf<City?>(null) }
    var pickWhere by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Place>?>(null) }
    val (lat, lon) = where?.let { it.lat to it.lon } ?: centre
    var extras by remember { mutableStateOf(true) }
    LaunchedEffect(lat, lon) {
        extras = withContext(Dispatchers.IO) { runCatching { Search.hasExtras(context, lat, lon) }.getOrDefault(false) }
    }

    BackHandler { if (group != null) { group = null; type = null } else onClose() }

    LaunchedEffect(group, type, lat, lon) {
        val g = group ?: return@LaunchedEffect
        list = null
        val ids = type?.ids ?: g.ids
        val wish = OrtSuche(kategorien = ids, merkmale = listOfNotNull(type?.feature))
        list = withContext(Dispatchers.IO) {
            runCatching { Search.kinds(context, wish, lat, lon, radii = Overviews.radii(ids)) }.getOrDefault(emptyList())
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (group != null) { group = null; type = null } else onClose() }) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück")
                }
                Text(group?.name ?: "Übersichten", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (group != null) {
                    TextButton(onClick = { byName = !byName }) { Text(if (byName) "A–Z" else "Nächste zuerst") }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = { pickWhere = true }, label = { Text("Wo? ${where?.name ?: "Kartenmitte"} ▾") })
            }
            if (!extras) {
                Text(
                    "Das Suchpaket auf dem Handy ist älter: Flughäfen, Ämter, Toiletten und Küchen kennt erst ein neues. Lade es unter Pakete neu, wenn es auf dem Server neu gebaut ist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            val g = group
            if (g == null) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    items(Overviews.GROUPS, key = { it.id }) { o ->
                        Card(Modifier.fillMaxWidth().clickable { group = o; type = null }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier.size(32.dp).background(Color(o.color), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { Text(o.name.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                Text(o.name, style = MaterialTheme.typography.titleMedium)
                                Text(o.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    item { FilterChip(selected = type == null, onClick = { type = null }, label = { Text("Alle") }) }
                    items(g.types) { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) }) }
                }
                val found = list
                when {
                    found == null -> Text("Suche …", modifier = Modifier.padding(16.dp))
                    found.isEmpty() -> Text(
                        "Nichts in der Nähe gefunden. Unter „Wo?“ geht eine andere Stadt.",
                        modifier = Modifier.padding(16.dp),
                    )
                    else -> {
                        val shown = if (byName) found.sortedBy { it.title.lowercase() } else found
                        LazyColumn(Modifier.weight(1f)) {
                            item {
                                Text(
                                    "${found.size} um ${where?.name ?: "die Kartenmitte"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp),
                                )
                            }
                            items(shown, key = { it.id }) { p ->
                                OverviewRow(p, Color(g.color)) { onPick(p, shown) }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickWhere) {
        ModalBottomSheet(onDismissRequest = { pickWhere = false }) {
            TextButton(onClick = { where = null; pickWhere = false }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Um die Kartenmitte")
            }
            CityPicker(current = where ?: town) { picked -> where = picked; pickWhere = false }
        }
    }
}

@Composable
private fun OverviewRow(p: Place, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(5.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val also = if (p.also.isEmpty()) "" else "auch " + p.also.joinToString(", ") { "„$it“" }
            Text(
                listOf(p.subtitle, also).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(Search.distanceText(p.distance), style = MaterialTheme.typography.labelMedium)
    }
}
