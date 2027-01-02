package io.github.xzero3007.wobinich

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** One file of a region as the home server's manifest describes it. */
data class RemoteFile(val name: String, val size: Long, val sha256: String)

/** A data source the packages are built from: its name and licence, as the manifest gives them. */
data class Source(val name: String, val by: String, val licence: String, val url: String)

/** One region on the home server, and how far this phone has it. */
data class Region(
    val id: String,
    val name: String,
    val built: String,
    val files: List<RemoteFile>,
    /** Files whose local copy matches the server's. */
    val upToDate: Set<String>,
    /** The sources and their licences, for the credits. Empty for older servers. */
    val sources: List<Source> = emptyList(),
    /** The credit line the server writes for the region. */
    val attribution: String = "",
    /** city, region, state or country, as the manifest says; older servers give none. */
    val level: String = "city",
) {
    val totalBytes get() = files.sumOf { it.size }
    val complete get() = files.isNotEmpty() && files.all { it.name in upToDate }
}

data class PackagesState(
    val regions: List<Region> = emptyList(),
    val busy: Boolean = false,
    /** What is happening now, for the user. */
    val status: String = "",
    /** 0..1 while a download runs, else null. */
    val progress: Float? = null,
    val error: String? = null,
    /** The error came from a switch in the hub: offer to open it. */
    val hub: Boolean = false,
    /** Raised each time a region's files changed on disk, so the map reloads. */
    val revision: Int = 0,
)

/**
 * Offline packages: the home server lists regions in manifest.json
 * (written by the packager); this downloads a region's files over Wi-Fi
 * only, checks each file's SHA-256 and replaces the old copy only when the
 * new one is whole and correct.
 */
object Packages {
    val FILES = listOf("map.pmtiles", "routing.tar", "search.sqlite")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow(PackagesState())
    val state: StateFlow<PackagesState> = _state

    fun dir(context: Context, region: String): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "regions/$region")

    fun mapFile(context: Context, region: String): File? =
        File(dir(context, region), "map.pmtiles").takeIf { it.isFile && it.length() > 0 }

    /** True on Wi-Fi or Ethernet that is not metered: downloads only there. */
    fun onHomeNetwork(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        val local = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return local && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Reads the server's manifest and compares it with what is on the phone. */
    fun refresh(context: Context) {
        keinZiel(context)?.let { e -> _state.update { it.copy(error = e) }; return }
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(busy = true, status = if (Netz.selbst(context)) "Frage den Server …" else "Frage den Hub …", error = null, hub = false) }
            try {
                val regions = readManifest(context)
                _state.update { it.copy(regions = regions, busy = false, status = "") }
            } catch (e: HubKarte.HubFehler) {
                _state.update { it.copy(busy = false, status = "", error = e.message, hub = HubKarte.zumHub(e.grund)) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, status = "", error = "Server nicht erreicht: ${e.message ?: e}") }
            }
        }
    }

    /**
     * Why packages cannot be asked for now, or null: normally through the
     * hub; only with the emergency switch on from the server's address.
     */
    fun keinZiel(context: Context): String? = when {
        Netz.selbst(context) -> if (Prefs.server(context).isBlank()) "Für den Notfall bitte die Adresse deines Servers eintragen." else null
        !HubKarte.verfuegbar(context) -> "Karten kommen über den Hub, und der ist nicht installiert."
        else -> null
    }

    /**
     * Downloads the region's changed files in the background (see
     * [DownloadWorker]): it goes on when the app is closed, waits for Wi-Fi
     * and continues a broken download where it stopped.
     */
    fun download(context: Context, regionId: String) {
        keinZiel(context)?.let { e -> _state.update { it.copy(error = e) }; return }
        DownloadWorker.start(context, regionId)
        _state.update {
            it.copy(
                busy = true, error = null, progress = it.progress ?: 0f,
                status = if (!Netz.selbst(context) || onHomeNetwork(context)) "Download startet …" else "Wartet auf WLAN …",
            )
        }
    }

    /** Called by the worker while it runs, so an open settings screen shows it. */
    internal fun report(status: String? = null, progress: Float? = null, error: String? = null, busy: Boolean = true, hub: Boolean = false) =
        _state.update { it.copy(busy = busy, status = status ?: it.status, progress = if (busy) progress ?: it.progress else null, error = error, hub = hub) }

    /** After the worker loaded a region: reread the manifest, tell the map. */
    internal fun loaded(context: Context, regionId: String?, nachts: Boolean = false) {
        if (regionId != null && !Prefs.hasRegion(context)) Prefs.setRegion(context, regionId)
        val regions = runCatching { readManifest(context, nachts) }.getOrNull()
        _state.update {
            it.copy(regions = regions ?: it.regions, busy = false, progress = null, status = "Fertig.", error = null, revision = it.revision + 1)
        }
    }

    /** The regions on the phone whose files differ from the server's (for the nightly update). */
    internal fun outdated(context: Context, nachts: Boolean = true): List<String> {
        if (keinZiel(context) != null) return emptyList()
        return readManifest(context, nachts).filter { r -> onPhone(context, r.id) && !r.complete }.map { it.id }
    }

    /**
     * Fetches the region's changed files. Blocking; run by the worker. A
     * file's ".part" is kept when the download breaks and continued with an
     * HTTP range next time, as long as the server still has the same file.
     */
    internal fun fetch(context: Context, regionId: String, nachts: Boolean = false, stopped: () -> Boolean = { false }, progress: (String, Float) -> Unit) {
        val region = readManifest(context, nachts).first { it.id == regionId }
        val missing = region.files.filter { it.name !in region.upToDate }
        val total = missing.sumOf { it.size }.coerceAtLeast(1)
        var done = 0L
        val target = dir(context, regionId).apply { mkdirs() }
        for (file in missing) {
            val what = "${region.name}: ${label(file.name)} (${mb(file.size)})"
            val part = File(target, file.name + ".part")
            val partFor = File(target, file.name + ".part.sha")
            // A part of an older build of this file is of no use.
            if (part.exists() && (!partFor.isFile || partFor.readText() != file.sha256 || part.length() > file.size)) part.delete()
            partFor.writeText(file.sha256)
            val digest = MessageDigest.getInstance("SHA-256")
            var have = if (part.isFile) part.length() else 0L
            if (have > 0) {
                progress("$what: prüfe Begonnenes …", done.toFloat() / total)
                part.inputStream().use { input ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                }
            }
            if (have < file.size) {
                oeffnen(context, nachts, regionId, file.name, have, stopped) { code, input ->
                    if (code == 200 && have > 0) {
                        // The server sent the whole file: start again.
                        have = 0
                        digest.reset()
                        part.delete()
                    } else if (code != 200 && code != 206) {
                        error("HTTP $code für ${file.name}")
                    }
                    java.io.FileOutputStream(part, have > 0).use { output ->
                        val buffer = ByteArray(1 shl 16)
                        var shown = 0L
                        while (true) {
                            if (stopped()) throw java.io.IOException("angehalten")
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            have += n
                            if (have > file.size) throw java.io.IOException("${label(file.name)}: mehr Daten als angekündigt")
                            if (have - shown > 4_000_000) {
                                shown = have
                                progress(what, (done + have).toFloat() / total)
                            }
                        }
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash != file.sha256) {
                part.delete()
                partFor.delete()
                error("${label(file.name)}: Prüfsumme stimmt nicht, wird neu geladen")
            }
            if (!part.renameTo(File(target, file.name))) error("Konnte ${file.name} nicht speichern")
            partFor.delete()
            Prefs.setHash(context, regionId, file.name, hash)
            done += file.size
        }
    }

    /** Levels in the order the package list shows them, with their headings. */
    val LEVELS = listOf("city" to "Städte", "region" to "Regionen", "state" to "Bundesländer", "country" to "Deutschland")

    /** True when any file of the region is on the phone. */
    fun onPhone(context: Context, region: String) = FILES.any { File(dir(context, region), it).isFile }

    /** Frees the space of a region that is not shown, e.g. after loading a larger one. */
    fun remove(context: Context, regionId: String) {
        if (state.value.busy || Prefs.region(context) == regionId) return
        dir(context, regionId).deleteRecursively()
        _state.update { s ->
            s.copy(regions = s.regions.map { if (it.id == regionId) it.copy(upToDate = emptySet()) else it }, status = "Gelöscht.")
        }
    }

    /** Tells the map that the shown region changed. */
    fun changed() = _state.update { it.copy(revision = it.revision + 1) }

    /**
     * One file from byte [ab] on: [lesen] gets the HTTP code and the stream.
     * Through the hub; only with the emergency switch on from the server itself.
     */
    private fun oeffnen(context: Context, nachts: Boolean, regionId: String, name: String, ab: Long, stopped: () -> Boolean, lesen: (Int, InputStream) -> Unit) {
        if (!Netz.selbst(context)) {
            // The hub says where the bytes start: 0 means the whole file (as HTTP 200).
            var code = 0
            HubKarte.datei(context, nachts, regionId, name, ab, stopped, { von, _ -> code = if (von == 0L) 200 else if (von == ab) 206 else 0 }) { input -> lesen(code, input) }
            return
        }
        Netz.pruefen(context)
        val conn = URL("${Prefs.server(context).trimEnd('/')}/$regionId/$name").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            if (ab > 0) conn.setRequestProperty("Range", "bytes=$ab-")
            val code = conn.responseCode
            if (code != 200 && code != 206) error("HTTP $code für $name")
            conn.inputStream.use { lesen(code, it) }
        } finally {
            conn.disconnect()
        }
    }

    /** The server's manifest.json: through the hub, or with the emergency switch from the server. */
    private fun manifestText(context: Context, nachts: Boolean): String {
        if (!Netz.selbst(context)) return HubKarte.pakete(context, nachts)
        Netz.pruefen(context)
        return open(context, URL("${Prefs.server(context).trimEnd('/')}/manifest.json")).use { conn ->
            conn.inputStream.bufferedReader().readText()
        }
    }

    internal fun readManifest(context: Context, nachts: Boolean = false): List<Region> = parseManifest(context, manifestText(context, nachts))

    internal fun parseManifest(context: Context, text: String): List<Region> {
        val regions = JSONObject(text).getJSONObject("regions")
        return regions.keys().asSequence().map { id ->
            val r = regions.getJSONObject(id)
            val files = r.getJSONObject("files")
            val list = files.keys().asSequence().map { name ->
                val f = files.getJSONObject(name)
                RemoteFile(name, f.getLong("size"), f.getString("sha256"))
            }.toList()
            val upToDate = list.filter { f ->
                File(dir(context, id), f.name).isFile && Prefs.hash(context, id, f.name) == f.sha256
            }.map { it.name }.toSet()
            val sources = r.optJSONArray("sources")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { o ->
                        Source(o.optString("name"), o.optString("by"), o.optString("licence"), o.optString("url"))
                    }
                }
            } ?: emptyList()
            Region(id, r.optString("name", id), r.optString("built"), list, upToDate, sources, r.optString("attribution"), r.optString("level", "city"))
        }.sortedBy { it.name }.toList()
    }

    private fun open(context: Context, url: URL): AutoCloseableConnection {
        Netz.pruefen(context)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 20000
        conn.instanceFollowRedirects = false
        if (conn.responseCode != 200) {
            val code = conn.responseCode
            conn.disconnect()
            error("HTTP $code für ${url.path}")
        }
        return AutoCloseableConnection(conn)
    }

    class AutoCloseableConnection(private val conn: HttpURLConnection) : AutoCloseable {
        val inputStream get() = conn.inputStream
        override fun close() = conn.disconnect()
    }

    fun label(file: String) = when (file) {
        "map.pmtiles" -> "Karte"
        "routing.tar" -> "Routing"
        "search.sqlite" -> "Suche"
        else -> file
    }

    fun mb(bytes: Long) = "%.0f MB".format(bytes / 1_000_000.0)
}
