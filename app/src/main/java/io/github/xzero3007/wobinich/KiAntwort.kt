package io.github.xzero3007.wobinich

/**
 * What goes to the local AI for a search in plain words (art ort_suche of
 * the AI app's interface, version 3) and the check of what comes back.
 * The AI only names kinds, cuisines and features from our own lists; the
 * search itself runs here, offline. Nothing about where the phone is.
 */
object KiAntwort {
    const val MAX_TEXT = 200
    val MERKMALE = listOf("vegetarisch", "vegan", "aussen", "24h", "notaufnahme", "rollstuhl")
    private val FOOD = listOf("restaurant", "fast_food")

    /** The app's kinds, at most 150. */
    fun kategorien(): List<String> = Labels.MAP.keys.sorted().take(150)

    /** Cuisines to offer: the package's most frequent, then the word list's, at most 150. */
    fun kuechen(ausPaket: List<String>): List<String> = (ausPaket + Words.cuisineValues()).distinct().take(150).sorted()

    private val SAFE = Regex("[\\p{L}\\p{N} .'’-]+")

    private fun clean(v: String?, max: Int): String {
        val t = v?.trim() ?: return ""
        return if (t.length <= max && SAFE.matches(t)) t else ""
    }

    /**
     * Checks an answer: only values from the lists sent, at most 5 each;
     * a name and a town only as plain words. Null when nothing usable is
     * left (the normal search stays). [liste] reads a String[] or a list
     * field of the answer, [text] a string field.
     */
    fun pruefen(
        liste: (String) -> List<String>?,
        text: (String) -> String?,
        kategorien: List<String>,
        kuechen: List<String>,
    ): OrtSuche? {
        fun from(key: String, allowed: List<String>) = (liste(key) ?: emptyList()).filter { it in allowed }.distinct().take(5)
        var cats = from("kategorien", kategorien)
        val cuisines = from("kuechen", kuechen)
        val features = from("merkmale", MERKMALE)
        val name = clean(text("name"), 80)
        val ort = clean(text("ort"), 60)
        val words = (liste("suchworte") ?: emptyList()).map { clean(it, 40) }.filter { it.isNotBlank() }.take(5)
        if (cats.isEmpty() && cuisines.isEmpty() && features.isEmpty() && name.isBlank()) return null
        if (cats.isEmpty() && (cuisines.isNotEmpty() || features.isNotEmpty())) cats = if ("ice_cream" in cuisines) listOf("cafe") else FOOD
        val kueche = cuisines.firstNotNullOfOrNull { Words.kuecheFor(it) }
        if (kueche != null) {
            return OrtSuche(
                kategorien = cats, kuechen = (kueche.osm + cuisines).distinct(), merkmale = features,
                namensworte = Words.namensworteFor(kueche), ort = ort,
                suchworte = if (cats.isEmpty()) emptyList() else words, name = name, vonKi = true, kueche = kueche.id,
            )
        }
        return OrtSuche(
            kategorien = cats,
            kuechen = cuisines,
            merkmale = features,
            namensworte = Words.namesFor(cuisines),
            ort = ort,
            suchworte = if (cats.isEmpty()) emptyList() else words,
            kuechenText = cuisines.take(2),
            name = name,
            vonKi = true,
        )
    }
}
