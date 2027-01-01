package io.github.xzero3007.wobinich

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The lists the owner can see and change, kept on the phone only (the
 * app's own files, no backup): remembered searches ("Gemerkte Suchen") and
 * own cuisines ("Küchen"). Text and meaning only, never a position.
 */
object Listen {
    private fun gemerktFile(context: Context) = File(context.filesDir, "gemerkt.json")
    private fun kuechenFile(context: Context) = File(context.filesDir, "kuechen.json")

    @Volatile private var cache: List<Eintrag>? = null

    // --- Gemerkte Suchen ---

    @Synchronized
    fun gemerkt(context: Context): List<Eintrag> = cache ?: runCatching {
        val f = gemerktFile(context)
        if (!f.isFile) emptyList() else eintraege(JSONObject(f.readText()).optJSONArray("eintraege") ?: JSONArray())
    }.getOrDefault(emptyList()).also { cache = it }

    @Synchronized
    fun speichern(context: Context, alle: List<Eintrag>) {
        cache = alle
        val json = JSONObject().put("modell", modell(context)).put("eintraege", JSONArray().apply { alle.forEach { put(eintragJson(it)) } })
        val f = gemerktFile(context)
        val tmp = File(f.path + ".part")
        tmp.writeText(json.toString())
        tmp.renameTo(f)
    }

    /** "Zuletzt" is filled by itself unless switched off. */
    fun zuletztAn(context: Context) = prefs(context).getBoolean("zuletzt_an", true)
    fun setZuletztAn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("zuletzt_an", on).apply()
        if (!on) speichern(context, gemerkt(context).filter { it.fest })
    }

    private fun modell(context: Context) = prefs(context).getString("ki_modell", "") ?: ""

    /** A new AI model reads differently: "Zuletzt" is emptied (only for a new, non-empty name). */
    fun modellGesehen(context: Context, name: String) {
        if (name.isBlank()) return
        val old = modell(context)
        prefs(context).edit().putString("ki_modell", name).apply()
        if (old.isNotBlank() && old != name) speichern(context, Gemerkt.neuesModell(gemerkt(context)))
    }

    /** All remembered searches as one file (for "Sichern als Datei"). */
    fun alsDatei(context: Context): String =
        JSONObject().put("app", "wo-bin-ich").put("art", "gemerkte-suchen").put("eintraege", JSONArray().apply { gemerkt(context).forEach { put(eintragJson(it)) } })
            .toString(1)

    private fun prefs(context: Context) = context.getSharedPreferences("listen", Context.MODE_PRIVATE)

    private fun eintragJson(e: Eintrag) = JSONObject()
        .put("text", e.text).put("mal", e.mal).put("zuletzt", e.zuletzt).put("fest", e.fest).put("suche", sucheJson(e.suche))

    private fun eintraege(a: JSONArray): List<Eintrag> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val s = o.optJSONObject("suche") ?: return@mapNotNull null
        Eintrag(o.optString("text"), suche(s), o.optInt("mal", 1), o.optLong("zuletzt"), o.optBoolean("fest"))
    }

    private fun arr(l: List<String>) = JSONArray().apply { l.forEach { put(it) } }
    private fun list(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.optString(i) }.filter { s -> s.isNotBlank() } } ?: emptyList()

    fun sucheJson(s: OrtSuche): JSONObject = JSONObject()
        .put("kategorien", arr(s.kategorien)).put("kuechen", arr(s.kuechen)).put("merkmale", arr(s.merkmale))
        .put("namensworte", arr(s.namensworte)).put("suchworte", arr(s.suchworte)).put("kuechenText", arr(s.kuechenText))
        .put("name", s.name).put("vonKi", s.vonKi).put("kueche", s.kueche).put("kuecheOffen", s.kuecheOffen)
        .put("gerichtWorte", arr(s.gerichtWorte)).put("gerichtText", s.gerichtText)

    fun suche(o: JSONObject) = OrtSuche(
        kategorien = list(o.optJSONArray("kategorien")).filter { it in Labels.MAP },
        kuechen = list(o.optJSONArray("kuechen")),
        merkmale = list(o.optJSONArray("merkmale")),
        namensworte = list(o.optJSONArray("namensworte")),
        suchworte = list(o.optJSONArray("suchworte")),
        kuechenText = list(o.optJSONArray("kuechenText")),
        name = o.optString("name"),
        vonKi = o.optBoolean("vonKi"),
        kueche = o.optString("kueche"),
        kuecheOffen = o.optBoolean("kuecheOffen"),
        gerichtWorte = list(o.optJSONArray("gerichtWorte")),
        gerichtText = o.optString("gerichtText"),
    )

    // --- Own cuisines ---

    /** Reads the own cuisines into [Kuechen.eigene]; call once at the start. */
    /** The common words the typo mending leaves alone (assets/woerter.txt). */
    fun woerterLaden(context: Context) {
        if (Words.woerterbuch.isNotEmpty()) return
        Words.woerterbuch = context.assets.open("woerter.txt").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.toHashSet()
        }
    }

    fun kuechenLaden(context: Context) {
        Kuechen.eigene = runCatching {
            val f = kuechenFile(context)
            if (!f.isFile) emptyList() else {
                val a = JSONArray(f.readText())
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("name").trim()
                    if (name.isBlank()) return@mapNotNull null
                    Kueche(
                        id = o.optString("id").ifBlank { "eigen_" + Words.fold(name) },
                        name = name,
                        adjektiv = o.optString("adjektiv").trim(),
                        osm = list(o.optJSONArray("osm")),
                        namensworte = list(o.optJSONArray("namensworte")),
                        teilVon = o.optString("teilVon").ifBlank { null },
                        weitere = list(o.optJSONArray("weitere")),
                        eigen = true,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun kuechenSpeichern(context: Context, eigene: List<Kueche>) {
        Kuechen.eigene = eigene
        val a = JSONArray()
        for (k in eigene) a.put(
            JSONObject().put("id", k.id).put("name", k.name).put("adjektiv", k.adjektiv).put("osm", arr(k.osm))
                .put("namensworte", arr(k.namensworte)).put("teilVon", k.teilVon ?: "").put("weitere", arr(k.weitere)),
        )
        kuechenFile(context).writeText(a.toString())
    }
}
