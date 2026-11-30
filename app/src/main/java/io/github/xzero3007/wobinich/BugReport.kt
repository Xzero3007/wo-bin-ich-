package io.github.xzero3007.wobinich

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A bug report the user writes in the app: text, up to three pictures and a
 * few facts they tick. Kept on the phone as a draft; the app never sends it,
 * the user shares it (text and pictures together) wherever they like.
 */
data class Report(
    val id: String,
    val created: Long,
    val text: String,
    val images: List<String>,
    /** What goes along, each with its text: app, map, route, position. */
    val facts: Map<String, String>,
    /** Facts the user switched off. */
    val off: Set<String>,
) {
    val title get() = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: "Ohne Text"
}

object Reports {
    const val MAX_IMAGES = 3
    val FACT_NAMES = listOf(
        "app" to "App und Handy",
        "map" to "Kartenausschnitt und Paket",
        "route" to "Letzte Suche oder Route",
        "position" to "Mein Standort",
    )

    private fun root(context: Context) = File(context.filesDir, "reports").apply { mkdirs() }
    private fun dir(context: Context, id: String) = File(root(context), id)

    fun list(context: Context): List<Report> =
        root(context).listFiles()?.mapNotNull { load(context, it.name) }?.sortedByDescending { it.created } ?: emptyList()

    fun load(context: Context, id: String): Report? = runCatching {
        val o = JSONObject(File(dir(context, id), "report.json").readText())
        val facts = o.optJSONObject("facts")
        Report(
            id = id,
            created = o.getLong("created"),
            text = o.optString("text"),
            images = o.optJSONArray("images")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            facts = facts?.keys()?.asSequence()?.associateWith { facts.getString(it) } ?: emptyMap(),
            off = o.optJSONArray("off")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet(),
        )
    }.getOrNull()

    fun save(context: Context, r: Report) {
        val d = dir(context, r.id).apply { mkdirs() }
        val o = JSONObject()
            .put("created", r.created)
            .put("text", r.text)
            .put("images", JSONArray(r.images))
            .put("facts", JSONObject(r.facts))
            .put("off", JSONArray(r.off.toList()))
        File(d, "report.json").writeText(o.toString())
    }

    fun delete(context: Context, id: String) {
        dir(context, id).deleteRecursively()
    }

    /** A new draft. [facts] are filled by the caller; the position is off until ticked. */
    fun create(context: Context, facts: Map<String, String>, picture: Bitmap? = null): Report {
        val id = System.currentTimeMillis().toString()
        var r = Report(id, System.currentTimeMillis(), "", emptyList(), facts + ("app" to appFact(context)), setOf("position", "route"))
        save(context, r)
        if (picture != null) r = addImage(context, r, picture)
        return r
    }

    fun appFact(context: Context): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        return "Version $version · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"
    }

    /** Stores a picture (made smaller, at most 1600 px) with the report. */
    fun addImage(context: Context, r: Report, bmp: Bitmap): Report {
        if (r.images.size >= MAX_IMAGES) return r
        val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        val name = "bild-${r.images.size + 1}-${System.currentTimeMillis() % 100000}.jpg"
        File(dir(context, r.id), name).outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return r.copy(images = r.images + name).also { save(context, it) }
    }

    fun addImage(context: Context, r: Report, uri: Uri): Report {
        val bmp = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }.getOrNull() ?: return r
        return addImage(context, r, bmp)
    }

    fun removeImage(context: Context, r: Report, name: String): Report {
        File(dir(context, r.id), name).delete()
        return r.copy(images = r.images - name).also { save(context, it) }
    }

    fun imageFile(context: Context, r: Report, name: String) = File(dir(context, r.id), name)

    fun thumb(context: Context, r: Report, name: String, size: Int = 300): Bitmap? = runCatching {
        val f = imageFile(context, r, name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    /** The report as text: what the user wrote, then the ticked facts. */
    fun text(r: Report): String = buildString {
        append("Fehlerbericht Wo bin ich?\n")
        append(SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(r.created))).append("\n\n")
        append(r.text.trim().ifEmpty { "(kein Text)" }).append("\n")
        val shown = FACT_NAMES.filter { (id, _) -> id !in r.off && !r.facts[id].isNullOrBlank() }
        if (shown.isNotEmpty()) {
            append("\n")
            for ((id, name) in shown) append(name).append(": ").append(r.facts[id]).append("\n")
        }
        if (r.images.isNotEmpty()) append("\nBilder: ").append(r.images.joinToString(", ")).append("\n")
    }

    /** Copies the text and opens Android's share sheet with text and pictures together. */
    fun share(context: Context, r: Report) {
        val text = text(r)
        copy(context, text)
        val uris = ArrayList(r.images.map { FileProvider.getUriForFile(context, "${context.packageName}.files", imageFile(context, r, it)) })
        // One picture goes as a plain send: more apps take its text along than with several.
        val intent = if (uris.isEmpty()) {
            Intent(Intent.ACTION_SEND).setType("text/plain")
        } else if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
            .putExtra(Intent.EXTRA_TEXT, text)
            .putExtra(Intent.EXTRA_SUBJECT, "Fehlerbericht: ${r.title}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.isNotEmpty()) intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        runCatching { context.startActivity(Intent.createChooser(intent, "Bericht teilen")) }
            .onFailure { Toast.makeText(context, "Teilen geht hier nicht.", Toast.LENGTH_SHORT).show() }
    }

    /**
     * Text and pictures as one ZIP file in Downloads/Wo bin ich, to attach
     * anywhere (a chat in the browser, a mail). Returns its name, or null.
     */
    fun saveZip(context: Context, r: Report): String? = runCatching {
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.GERMANY).format(Date(r.created))
        val name = "Fehlerbericht-$stamp.zip"
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Wo bin ich")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("kein Platz")
        context.contentResolver.openOutputStream(uri)?.use { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("bericht.txt"))
                zip.write(text(r).toByteArray())
                zip.closeEntry()
                for (img in r.images) {
                    zip.putNextEntry(java.util.zip.ZipEntry(img))
                    imageFile(context, r, img).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        name
    }.getOrNull()

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Fehlerbericht", text))
    }
}

/** The card at the top of the settings: a new report and the drafts. */
@Composable
fun ReportsCard(onOpen: (Report) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val drafts = remember { Reports.list(context) }
    val clock = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFFDECEA)),
                    contentAlignment = Alignment.Center,
                ) { Text("🐞", style = MaterialTheme.typography.titleMedium) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Fehler melden", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Notiz schreiben, Bild anhängen, später teilen", style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(onClick = { onOpen(Reports.create(context, emptyMap())) }, modifier = Modifier.fillMaxWidth()) { Text("Neuer Bericht") }
            Text(
                "Schneller: auf der Karte das Zahnrad lange drücken. Dann kommt ein Bild der App und der Kartenausschnitt gleich mit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (drafts.isNotEmpty()) {
                Text("ENTWÜRFE (${drafts.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (r in drafts) {
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().clickable { onOpen(r) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val pics = when (r.images.size) { 0 -> "nur Text"; 1 -> "1 Bild"; else -> "${r.images.size} Bilder" }
                            Text("${clock.format(Date(r.created))} · $pics", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("›", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** Writing a report: text, pictures, what goes along; saved as it is typed. */
@Composable
fun ReportScreen(start: Report, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var report by remember { mutableStateOf(start) }
    var thumbs by remember { mutableStateOf<Map<String, Bitmap?>>(emptyMap()) }
    LaunchedEffect(report.images) {
        thumbs = report.images.associateWith { thumbs[it] ?: Reports.thumb(context, report, it) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) report = Reports.addImage(context, report, uri)
    }
    fun change(r: Report) { report = r; Reports.save(context, r) }
    // An empty new report is not kept as a draft.
    fun close() {
        if (report.text.isBlank() && report.images.isEmpty()) Reports.delete(context, report.id)
        onClose()
    }
    BackHandler { close() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { close() }) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück") }
                Text("Fehler melden", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Text("gespeichert", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                OutlinedTextField(
                    value = report.text,
                    onValueChange = { change(report.copy(text = it)) },
                    label = { Text("Was ist passiert?") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                )
                Text("BILDER", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (name in report.images) {
                        Box(Modifier.size(width = 84.dp, height = 150.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE7E3DA))) {
                            thumbs[name]?.let {
                                Image(it.asImageBitmap(), contentDescription = "Bild", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(RoundedCornerShape(13.dp))
                                    .background(Color(0xBF1F2328)).clickable { change(Reports.removeImage(context, report, name)) },
                                contentAlignment = Alignment.Center,
                            ) { Text("×", color = Color.White) }
                        }
                    }
                    if (report.images.size < Reports.MAX_IMAGES) {
                        Box(
                            Modifier.size(width = 84.dp, height = 150.dp).clip(RoundedCornerShape(10.dp))
                                .border(BorderStroke(1.5.dp, Color(0xFF9AA0A6)), RoundedCornerShape(10.dp))
                                .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            contentAlignment = Alignment.Center,
                        ) { Text("+\nBild aus\nGalerie", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Text("MITSCHICKEN", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column {
                    for ((id, name) in Reports.FACT_NAMES) {
                        val value = report.facts[id]
                        val on = id !in report.off && !value.isNullOrBlank()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .clickable(enabled = !value.isNullOrBlank()) { change(report.copy(off = if (on) report.off + id else report.off - id)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(name)
                                Text(
                                    when {
                                        value.isNullOrBlank() -> "nicht bekannt"
                                        on -> value
                                        else -> "aus: wird nicht mitgeschickt"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Checkbox(
                                checked = on,
                                enabled = !value.isNullOrBlank(),
                                onCheckedChange = { change(report.copy(off = if (on) report.off + id else report.off - id)) },
                            )
                        }
                        HorizontalDivider()
                    }
                }
                Text(
                    "Die App schickt selbst nichts. „Als ZIP speichern“ legt Text und Bilder als eine Datei in Downloads/Wo bin ich, die du überall anhängen kannst. „Teilen“ gibt sie an eine App weiter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    Reports.copy(context, Reports.text(report))
                    Toast.makeText(context, "Text kopiert.", Toast.LENGTH_SHORT).show()
                }) { Text("Text kopieren") }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    val name = Reports.saveZip(context, report)
                    Reports.copy(context, Reports.text(report))
                    Toast.makeText(
                        context,
                        if (name != null) "Gespeichert: Downloads/Wo bin ich/$name. Der Text ist auch kopiert." else "Speichern ging nicht.",
                        Toast.LENGTH_LONG,
                    ).show()
                }) { Text("Als ZIP speichern") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Reports.delete(context, report.id); onClose() }) {
                    Text("Löschen", color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = { Reports.share(context, report) }, modifier = Modifier.weight(1f)) { Text("Teilen …") }
            }
        }
    }
}
