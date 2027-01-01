package io.github.xzero3007.wobinich

/**
 * A remembered search: what was typed and what it means. "Zuletzt" holds
 * the AI's answers by itself (at most [Gemerkt.MAX]); "Fest" holds what the
 * owner kept or corrected and is never deleted by the app. Only the text
 * and its meaning, never a place or the position.
 */
data class Eintrag(
    val text: String,
    val suche: OrtSuche,
    val mal: Int = 1,
    val zuletzt: Long = 0,
    val fest: Boolean = false,
) {
    val key get() = Gemerkt.key(text)
}

/** A remembered search that fits what is typed; [aehnlich] when only written differently. */
data class Treffer(val eintrag: Eintrag, val aehnlich: Boolean)

object Gemerkt {
    const val MAX = 200

    /** Upper and lower case, spaces and end marks do not count. */
    fun key(text: String): String =
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC).lowercase().trim().trim('.', '!', '?').split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * The remembered search for [text] (the town already taken off): first
     * the same words in "Fest", then in "Zuletzt", then the same words in
     * another order or with small typos. A word the list knows by itself is
     * never taken for another ("indisch" is not "indonesisch").
     */
    fun finde(text: String, alle: List<Eintrag>): Treffer? {
        val k = key(text)
        if (k.isBlank()) return null
        val ordered = alle.filter { it.fest } + alle.filter { !it.fest }
        ordered.firstOrNull { it.key == k }?.let { return Treffer(it, false) }
        val words = k.split(" ").map { Words.fold(it) }
        for (e in ordered) if (gleich(words, e.key.split(" ").map { Words.fold(it) })) return Treffer(e, true)
        return null
    }

    /** The same words, maybe in another order and with small typos. */
    internal fun gleich(a: List<String>, b: List<String>): Boolean {
        if (a.size != b.size || a.isEmpty()) return false
        if (a.sorted() == b.sorted()) return true
        val rest = b.toMutableList()
        for (w in a) {
            val exact = rest.indexOf(w)
            if (exact >= 0) { rest.removeAt(exact); continue }
            if (w.length < 4 || Words.isKnown(w)) return false
            val i = rest.indexOfFirst { o -> o.length >= 4 && Words.tippfehler(w, o) }
            if (i < 0) return false
            rest.removeAt(i)
        }
        return true
    }

    /** [alle] with the AI's answer for [text] put into "Zuletzt"; the longest unused goes when there are too many. */
    fun merken(alle: List<Eintrag>, text: String, suche: OrtSuche, jetzt: Long): List<Eintrag> {
        val k = key(text)
        if (k.isBlank()) return alle
        val fest = alle.filter { it.fest }
        val old = alle.firstOrNull { !it.fest && it.key == k }
        var zuletzt = alle.filter { !it.fest && it.key != k } + Eintrag(text.trim(), suche, (old?.mal ?: 0) + 1, jetzt, false)
        if (zuletzt.size > MAX) zuletzt = zuletzt.sortedByDescending { it.zuletzt }.take(MAX)
        return fest + zuletzt
    }

    /** One more use of a remembered search. */
    fun benutzt(alle: List<Eintrag>, e: Eintrag, jetzt: Long): List<Eintrag> =
        alle.map { if (it.key == e.key && it.fest == e.fest) it.copy(mal = it.mal + 1, zuletzt = jetzt) else it }

    /** Moves an entry to "Fest" (with a corrected meaning, if given). */
    fun festhalten(alle: List<Eintrag>, e: Eintrag, suche: OrtSuche = e.suche): List<Eintrag> =
        alle.filter { it.key != e.key } + e.copy(suche = suche.copy(vonKi = false), fest = true)

    fun loeschen(alle: List<Eintrag>, e: Eintrag): List<Eintrag> = alle.filter { !(it.key == e.key && it.fest == e.fest) }

    /** A new model reads differently: "Zuletzt" is emptied, "Fest" stays. */
    fun neuesModell(alle: List<Eintrag>): List<Eintrag> = alle.filter { it.fest }

    /** The town at the end ("… in Köln") taken off, so that two towns are the same search. */
    fun ohneOrt(text: String, isTown: (String) -> Boolean): Pair<String, String> {
        val raw = text.trim().split(Regex("\\s+"))
        val inAt = raw.indexOfLast { it.lowercase() == "in" }
        if (inAt in 1 until raw.size - 1) {
            val name = raw.drop(inAt + 1).joinToString(" ")
            if (isTown(name)) return raw.take(inAt).joinToString(" ") to name
        }
        return text.trim() to ""
    }
}
