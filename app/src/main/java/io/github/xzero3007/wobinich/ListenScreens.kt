package io.github.xzero3007.wobinich

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** A cuisine picker: those around first, then all, with a filter. */
@Composable
fun KuechePicker(nah: List<Kueche>, onPick: (Kueche) -> Unit) {
    var filter by remember { mutableStateOf("") }
    val f = Words.fold(filter.trim())
    val all = Kuechen.alle().sortedBy { it.name }
    val shown = if (f.isBlank()) all else all.filter { k -> Words.fold(k.name).contains(f) || k.worte().any { it.startsWith(f) } }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Welche Küche?", style = MaterialTheme.typography.titleMedium)
        if (nah.isNotEmpty()) {
            Text("In der Nähe", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(nah, key = { it.id }) { k -> AssistChip(onClick = { onPick(k) }, label = { Text(k.name) }) }
            }
        }
        OutlinedTextField(value = filter, onValueChange = { filter = it }, label = { Text("Land oder Region") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(shown, key = { it.id }) { k ->
                Row(Modifier.fillMaxWidth().clickable { onPick(k) }.padding(vertical = 12.dp)) {
                    Text(k.name, Modifier.weight(1f))
                    Kuechen.byId(k.teilVon)?.let { Text("gehört zu ${it.name}", style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}

/**
 * "Gemerkte Suchen": Zuletzt (the AI's answers, at most 200) and Fest.
 * Tap: keep, change or delete; long press selects several.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GemerktScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var alle by remember { mutableStateOf(Listen.gemerkt(context)) }
    var tab by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<Eintrag?>(null) }
    var editing by remember { mutableStateOf<Eintrag?>(null) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var zuletztAn by remember { mutableStateOf(Listen.zuletztAn(context)) }
    fun save(l: List<Eintrag>) { alle = l; Listen.speichern(context, l) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(Listen.alsDatei(context).toByteArray()) }
        }
    }
    BackHandler { if (chosen.isNotEmpty()) chosen = emptySet() else onClose() }

    val zuletzt = alle.filter { !it.fest }.sortedByDescending { it.zuletzt }
    val fest = alle.filter { it.fest }.sortedBy { it.text.lowercase() }
    val shown = if (tab == 0) zuletzt else fest

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
                Text("Gemerkte Suchen", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0; chosen = emptySet() }, label = { Text("Zuletzt ${zuletzt.size} von ${Gemerkt.MAX}") })
                FilterChip(selected = tab == 1, onClick = { tab = 1; chosen = emptySet() }, label = { Text("Fest ${fest.size}") })
            }
            Text(
                if (tab == 0) "Hier landet jede Antwort der KI von selbst. Kommt Nummer ${Gemerkt.MAX + 1}, fällt weg, was am längsten nicht gesucht wurde. Ein neues KI-Modell leert diese Liste."
                else "Bleibt, bis du es löschst. Gilt sofort beim Tippen, ohne KI, und geht vor der eingebauten Wortliste.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            if (chosen.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${chosen.size} gewählt", Modifier.weight(1f))
                    if (tab == 0) TextButton(onClick = {
                        var l = alle
                        for (e in zuletzt.filter { it.key in chosen }) l = Gemerkt.festhalten(l, e)
                        save(l); chosen = emptySet()
                    }) { Text("Fest übernehmen") }
                    TextButton(onClick = {
                        save(alle.filter { !(it.fest == (tab == 1) && it.key in chosen) }); chosen = emptySet()
                    }) { Text("Löschen") }
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                if (shown.isEmpty()) item {
                    Text(
                        if (tab == 0) "Noch nichts. Tippst du bei einer Suche „Satz mit KI deuten“, steht die Antwort hier." else "Noch nichts fest übernommen.",
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(shown, key = { (if (it.fest) "f:" else "z:") + it.key }) { e ->
                    val on = e.key in chosen
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                            .combinedClickable(
                                onClick = { if (chosen.isNotEmpty()) chosen = if (on) chosen - e.key else chosen + e.key else open = e },
                                onLongClick = { chosen = chosen + e.key },
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.text, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                e.suche.text() + if (e.fest) "" else " · ${e.mal}-mal",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Zuletzt merken", Modifier.weight(1f))
                Switch(checked = zuletztAn, onCheckedChange = { zuletztAn = it; Listen.setZuletztAn(context, it); alle = Listen.gemerkt(context) })
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { export.launch("gemerkte-suchen.json") }) { Text("Sichern als Datei") }
            }
        }
    }

    open?.let { e ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(e.text) },
            text = { Text("Verstanden: " + e.suche.text()) },
            confirmButton = {
                Row {
                    if (!e.fest) TextButton(onClick = { save(Gemerkt.festhalten(alle, e)); open = null }) { Text("Fest übernehmen") }
                    TextButton(onClick = { editing = e; open = null }) { Text("Ändern") }
                }
            },
            dismissButton = { TextButton(onClick = { save(Gemerkt.loeschen(alle, e)); open = null }) { Text("Löschen") } },
        )
    }

    editing?.let { e ->
        SucheBearbeiten(e, onDismiss = { editing = null }) { neu ->
            save(Gemerkt.festhalten(alle, e, neu)); editing = null
        }
    }
}

/** Corrects what a remembered search means; saving puts it into "Fest". */
@Composable
private fun SucheBearbeiten(e: Eintrag, onDismiss: () -> Unit, onSave: (OrtSuche) -> Unit) {
    var s by remember { mutableStateOf(e.suche) }
    var adding by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Verstanden als", style = MaterialTheme.typography.labelMedium)
                for (sch in s.schilder()) {
                    AssistChip(
                        onClick = { s = s.ohne(sch) },
                        label = { Text(sch.label) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Weg") },
                    )
                }
                Text("Etwas hinzufügen", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { adding = "art" }) { Text("Art") }
                    TextButton(onClick = { adding = "kueche" }) { Text("Küche") }
                    TextButton(onClick = { adding = "merkmal" }) { Text("Merkmal") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(s) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
    when (adding) {
        "art" -> AlertDialog(
            onDismissRequest = { adding = null },
            confirmButton = {},
            title = { Text("Art") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(Labels.MAP.entries.sortedBy { it.value }.toList(), key = { it.key }) { (id, label) ->
                        Text(label, Modifier.fillMaxWidth().clickable { s = s.copy(kategorien = (s.kategorien + id).distinct()); adding = null }.padding(vertical = 10.dp))
                    }
                }
            },
        )
        "kueche" -> AlertDialog(
            onDismissRequest = { adding = null },
            confirmButton = {},
            text = { KuechePicker(emptyList()) { k -> s = s.mitKueche(k); adding = null } },
        )
        "merkmal" -> AlertDialog(
            onDismissRequest = { adding = null },
            confirmButton = {},
            title = { Text("Merkmal") },
            text = {
                Column {
                    for (m in KiAntwort.MERKMALE) {
                        Text(Words.featureLabel(m), Modifier.fillMaxWidth().clickable { s = s.copy(merkmale = (s.merkmale + m).distinct()); adding = null }.padding(vertical = 10.dp))
                    }
                }
            },
        )
    }
}

/** "Küchen": every country and region the search knows; own ones can be added and removed. */
@Composable
fun KuechenScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var eigene by remember { mutableStateOf(Kuechen.eigene) }
    var adding by remember { mutableStateOf(false) }
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
                Text("Küchen", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { adding = true }) { Text("+ Eigene") }
            }
            Text(
                "„Italienische Küche“, „georgisch essen“: das Wort davor kommt aus dieser Liste. Die Lokale kommen aus dem Suchpaket (Feld cuisine von OpenStreetMap).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                items((eigene + Kuechen.EINGEBAUT + Kuechen.RICHTUNGEN), key = { (if (it.eigen) "e:" else "b:") + it.id }) { k ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(k.name + if (k.eigen) " (eigene)" else "", style = MaterialTheme.typography.bodyLarge)
                            val parts = listOfNotNull(
                                k.adjektiv.takeIf { it.isNotBlank() },
                                Kuechen.byId(k.teilVon)?.let { "gehört zu ${it.name}" },
                                "OSM: " + k.osm.joinToString(", "),
                                k.namensworte.takeIf { it.isNotEmpty() }?.let { "im Namen: " + it.joinToString(", ") },
                            )
                            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (k.eigen) TextButton(onClick = {
                            eigene = eigene.filter { it.id != k.id }
                            Listen.kuechenSpeichern(context, eigene)
                        }) { Text("Löschen") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var adj by remember { mutableStateOf("") }
        var osm by remember { mutableStateOf("") }
        var parent by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Eigene Küche") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Land oder Region, z. B. Kreta") }, singleLine = true)
                    OutlinedTextField(adj, { adj = it }, label = { Text("Wie man sagt, z. B. kretisch") }, singleLine = true)
                    OutlinedTextField(osm, { osm = it }, label = { Text("OSM-Wert, z. B. cretan (frei lassen geht)") }, singleLine = true)
                    OutlinedTextField(parent, { parent = it }, label = { Text("Gehört zu, z. B. Griechenland") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = name.trim()
                    if (n.isNotBlank()) {
                        val p = Kuechen.alle().firstOrNull { Words.fold(it.name) == Words.fold(parent.trim()) }
                        val value = osm.trim().lowercase().replace(" ", "_").filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                        val k = Kueche(
                            id = "eigen_" + Words.fold(n).filter { it.isLetterOrDigit() },
                            name = n,
                            adjektiv = adj.trim().lowercase(),
                            osm = listOfNotNull(value.ifBlank { null }),
                            namensworte = listOf(n.lowercase()),
                            teilVon = p?.id,
                            eigen = true,
                        )
                        eigene = eigene.filter { it.id != k.id } + k
                        Listen.kuechenSpeichern(context, eigene)
                    }
                    adding = false
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Abbrechen") } },
        )
    }
}
