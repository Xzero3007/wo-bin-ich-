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
        val server = Prefs.server(context)
        if (server.isBlank()) {
            _state.update { it.copy(error = "Bitte zuerst die Adresse deines Servers eintragen.") }
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(busy = true, status = "Frage den Server …", error = null) }
            try {
                val regions = readManifest(context, server)
                _state.update { it.copy(regions = regions, busy = false, status = "") }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, status = "", error = "Server nicht erreicht: ${e.message ?: e}") }
            }
        }
    }

    /** Downloads the region's changed files; refuses on mobile data. */
    fun download(context: Context, regionId: String) {
        if (job?.isActive == true) return
        if (!onHomeNetwork(context)) {
            _state.update { it.copy(error = "Pakete werden nur im WLAN geladen.") }
            return
        }
        val server = Prefs.server(context)
        job = scope.launch {
            _state.update { it.copy(busy = true, error = null, progress = 0f) }
            try {
                val region = readManifest(context, server).first { it.id == regionId }
                val missing = region.files.filter { it.name !in region.upToDate }
                val total = missing.sumOf { it.size }.coerceAtLeast(1)
                var done = 0L
                val target = dir(context, regionId).apply { mkdirs() }
                for (file in missing) {
                    _state.update { it.copy(status = "Lade ${label(file.name)} (${mb(file.size)}) …") }
                    val part = File(target, file.name + ".part")
                    val digest = MessageDigest.getInstance("SHA-256")
                    open(URL("${server.trimEnd('/')}/$regionId/${file.name}")).use { conn ->
                        conn.inputStream.use { input ->
                            part.outputStream().use { output ->
                                val buffer = ByteArray(1 shl 16)
                                while (true) {
                                    if (!onHomeNetwork(context)) error("WLAN verlassen, Download angehalten")
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    output.write(buffer, 0, n)
                                    digest.update(buffer, 0, n)
                                    done += n
                                    _state.update { it.copy(progress = done.toFloat() / total) }
                                }
                            }
                        }
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    if (hash != file.sha256) {
                        part.delete()
                        error("${label(file.name)}: Prüfsumme stimmt nicht")
                    }
                    if (!part.renameTo(File(target, file.name))) error("Konnte ${file.name} nicht speichern")
                    Prefs.setHash(context, regionId, file.name, hash)
                }
                Prefs.setRegion(context, regionId)
                val regions = readManifest(context, server)
                _state.update {
                    it.copy(regions = regions, busy = false, progress = null, status = "Fertig.", revision = it.revision + 1)
                }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, progress = null, status = "", error = e.message ?: e.toString()) }
            }
        }
    }

    /** Levels in the order the package list shows them, with their headings. */
    val LEVELS = listOf("city" to "Städte", "region" to "Regionen", "state" to "Bundesländer", "country" to "Deutschland")

    /** True when any file of the region is on the phone. */
    fun onPhone(context: Context, region: String) = FILES.any { File(dir(context, region), it).isFile }

    /** Frees the space of a region that is not shown, e.g. after loading a larger one. */
    fun remove(context: Context, regionId: String) {
        if (job?.isActive == true || Prefs.region(context) == regionId) return
        dir(context, regionId).deleteRecursively()
        _state.update { s ->
            s.copy(regions = s.regions.map { if (it.id == regionId) it.copy(upToDate = emptySet()) else it }, status = "Gelöscht.")
        }
    }

    /** Tells the map that the shown region changed. */
    fun changed() = _state.update { it.copy(revision = it.revision + 1) }

    private fun readManifest(context: Context, server: String): List<Region> {
        val text = open(URL("${server.trimEnd('/')}/manifest.json")).use { conn ->
            conn.inputStream.bufferedReader().readText()
        }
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

    private fun open(url: URL): AutoCloseableConnection {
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
