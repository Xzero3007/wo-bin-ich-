package io.github.xzero3007.wobinich

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A region whose map is on the phone, with the box its map covers. */
data class Installed(val id: String, val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east
    val area get() = (north - south) * (east - west)
    val centre get() = Pt((south + north) / 2, (west + east) / 2)
}

/**
 * The regions on the phone and which one fits a place: the map, search and
 * routing follow wherever the map is, so Köln, Berlin, a state or Germany
 * can all be loaded and the app moves between them by itself.
 */
object Regions {
    private val boxes = HashMap<String, Pair<String, Installed?>>()

    /** Every region with a map file on the phone. */
    fun installed(context: Context): List<Installed> {
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "regions")
        return root.listFiles()?.filter { it.isDirectory }?.mapNotNull { dir -> box(dir.name, File(dir, "map.pmtiles")) } ?: emptyList()
    }

    /** The smallest region on the phone that holds this point, or null. */
    fun at(context: Context, lat: Double, lon: Double): String? =
        installed(context).filter { it.contains(lat, lon) }.minByOrNull { it.area }?.id

    /** The smallest region holding both points (a route), or the one holding the start. */
    fun covering(context: Context, a: Pt, b: Pt): String? {
        val all = installed(context)
        return all.filter { it.contains(a.lat, a.lon) && it.contains(b.lat, b.lon) }.minByOrNull { it.area }?.id
            ?: all.filter { it.contains(a.lat, a.lon) }.minByOrNull { it.area }?.id
    }

    fun get(context: Context, id: String): Installed? = installed(context).firstOrNull { it.id == id }

    /** The map's bounds from its PMTiles header (bytes 102 to 117), read once per file version. */
    @Synchronized
    private fun box(id: String, file: File): Installed? {
        if (!file.isFile) return null
        val stamp = "${file.length()}:${file.lastModified()}"
        boxes[id]?.takeIf { it.first == stamp }?.let { return it.second }
        val found = runCatching {
            RandomAccessFile(file, "r").use { f ->
                val head = ByteArray(127)
                f.readFully(head)
                parseHeader(id, head)
            }
        }.getOrNull()
        boxes[id] = stamp to found
        return found
    }

    /** PMTiles v3: "PMTiles", version 3, then at 102 min lon, min lat, max lon, max lat as int32 × 10⁷. */
    fun parseHeader(id: String, head: ByteArray): Installed? {
        if (head.size < 118 || String(head, 0, 7, Charsets.US_ASCII) != "PMTiles" || head[7].toInt() != 3) return null
        val b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val west = b.getInt(102) / 1e7
        val south = b.getInt(106) / 1e7
        val east = b.getInt(110) / 1e7
        val north = b.getInt(114) / 1e7
        if (north <= south || east <= west) return null
        return Installed(id, south, west, north, east)
    }
}
