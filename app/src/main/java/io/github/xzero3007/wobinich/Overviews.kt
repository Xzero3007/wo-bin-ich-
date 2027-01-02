package io.github.xzero3007.wobinich

import java.text.Normalizer

/** One kind in an overview: its chip label and the index categories it covers; [feature] narrows it further. */
data class PlaceType(val label: String, val ids: List<String>, val feature: String? = null)

/** A group of the overviews (Notfall, Unterwegs, ...): a coloured card with its kinds. */
data class Overview(val id: String, val name: String, val sub: String, val color: Long, val types: List<PlaceType>) {
    val ids get() = types.flatMap { it.ids }.distinct()
}

/**
 * What a search asks for, read from the typed words ("italienische Küche
 * in Köln"), from a remembered search or from the local AI (art ort_suche
 * of the AI app's interface). The search behind it is always the same.
 */
data class OrtSuche(
    val kategorien: List<String> = emptyList(),
    /** OpenStreetMap cuisine values to look for. */
    val kuechen: List<String> = emptyList(),
    val merkmale: List<String> = emptyList(),
    /** Words a name may hold instead of a cuisine tag ("pizzeria", "trattoria"). */
    val namensworte: List<String> = emptyList(),
    /** A named town, or empty. */
    val ort: String = "",
    /** Words that are none of the above: the text search gets them. */
    val suchworte: List<String> = emptyList(),
    /** How the cuisines were named when no [kueche] is known ("Eis"). */
    val kuechenText: List<String> = emptyList(),
    /** A proper name the AI made out ("Flughafen Berlin Brandenburg"), searched as text. */
    val name: String = "",
    /** True when the local AI read it, not the word list. */
    val vonKi: Boolean = false,
    /** The cuisine by country or region ("italian"), see [Kuechen]; empty for none. */
    val kueche: String = "",
    /** "Küche" was typed without a country: the app asks which. */
    val kuecheOffen: Boolean = false,
    /** A dish ("Spaghetti"): places with these words in the name come first. */
    val gerichtWorte: List<String> = emptyList(),
    val gerichtText: String = "",
    /**
     * Common words the list does not read and no place name in the package
     * holds ("krieg", "kindern"): not searched, but the AI may read them.
     */
    val ungedeutet: List<String> = emptyList(),
) {
    val empty get() = kategorien.isEmpty() && kuechen.isEmpty() && merkmale.isEmpty()

    /** The wider cuisine ("arab" for Libanon), searched as a group of its own below. */
    val aehnlich: Kueche? get() = Kuechen.byId(kueche)?.teilVon?.let { Kuechen.byId(it) }

    /** The parts of the search as removable signs, in order. */
    fun schilder(): List<Schild> = buildList {
        kategorien.forEach { add(Schild(Schild.ART, it, Labels.of(it))) }
        Kuechen.byId(kueche)?.let { add(Schild(Schild.KUECHE, it.id, "Küche: ${it.name}")) }
            ?: run {
                if (kuecheOffen) add(Schild(Schild.KUECHE, "", "Küche: ?"))
                else kuechenText.forEach { add(Schild(Schild.KUECHE, it, it)) }
            }
        if (gerichtText.isNotBlank()) add(Schild(Schild.GERICHT, gerichtText, gerichtText))
        merkmale.forEach { add(Schild(Schild.MERKMAL, it, Words.featureLabel(it))) }
        if (name.isNotBlank()) add(Schild(Schild.NAME, name, "„$name“"))
        suchworte.forEach { add(Schild(Schild.WORT, it, "„$it“")) }
        if (ort.isNotBlank()) add(Schild(Schild.ORT, ort, "in $ort"))
    }

    /** "Restaurant, Imbiss, Küche: Italien" for a line or a list. */
    fun text(): String = schilder().joinToString(", ") { it.label }

    /** The search without one of its parts (a sign tapped away). */
    fun ohne(s: Schild): OrtSuche = when (s.art) {
        Schild.ART -> copy(kategorien = kategorien - s.wert)
        Schild.KUECHE -> copy(kueche = "", kuecheOffen = false, kuechen = emptyList(), kuechenText = emptyList(), namensworte = emptyList())
        Schild.GERICHT -> copy(gerichtWorte = emptyList(), gerichtText = "")
        Schild.MERKMAL -> copy(merkmale = merkmale - s.wert)
        Schild.NAME -> copy(name = "")
        Schild.WORT -> copy(suchworte = suchworte - s.wert)
        else -> copy(ort = "")
    }

    /** The same search with another cuisine ("Küche: Italien ▾" changed). */
    fun mitKueche(k: Kueche): OrtSuche = copy(
        kueche = k.id, kuecheOffen = false, kuechen = k.osm, kuechenText = emptyList(),
        namensworte = Words.namensworteFor(k),
        kategorien = kategorien.ifEmpty { listOf("restaurant", "fast_food") },
    )

    /** Nothing left to look for by kind. */
    val leer get() = kategorien.isEmpty() && kuechen.isEmpty() && merkmale.isEmpty() && name.isBlank() && !kuecheOffen
}

/** One part of a search, shown as a sign with ×. */
data class Schild(val art: String, val wert: String, val label: String) {
    companion object {
        const val ART = "art"
        const val KUECHE = "kueche"
        const val GERICHT = "gericht"
        const val MERKMAL = "merkmal"
        const val NAME = "name"
        const val WORT = "wort"
        const val ORT = "ort"
    }
}

/** German names of the index categories. */
object Labels {
    val MAP = mapOf(
        "bar" to "Bar", "cafe" to "Café", "restaurant" to "Restaurant", "fast_food" to "Imbiss",
        "gym" to "Fitnessstudio", "sport" to "Sport", "swimming" to "Schwimmbad",
        "supermarket" to "Supermarkt", "bakery" to "Bäcker", "kiosk" to "Kiosk",
        "drugstore" to "Drogerie", "pharmacy" to "Apotheke", "doctor" to "Arzt",
        "hospital" to "Krankenhaus", "atm" to "Geldautomat", "bank" to "Bank",
        "fuel" to "Tankstelle", "charging" to "Ladestation", "parking" to "Parkplatz",
        "bike_rental" to "Fahrradverleih", "toilets" to "Toilette", "post" to "Post",
        "culture" to "Kultur", "hotel" to "Hotel", "sight" to "Sehenswürdigkeit",
        "park" to "Park", "station" to "Bahnhof",
        // Since search packages of schema 2.
        "police" to "Polizei", "fire_station" to "Feuerwehr", "defibrillator" to "Defibrillator",
        "airport" to "Flughafen", "bus_station" to "Busbahnhof", "ferry" to "Fähre", "taxi" to "Taxi",
        "car_rental" to "Autovermietung", "townhall" to "Rathaus", "government" to "Amt", "embassy" to "Botschaft",
        "library" to "Bücherei", "university" to "Hochschule", "drinking_water" to "Trinkwasser",
        "parcel_locker" to "Paketstation", "laundry" to "Waschsalon", "market" to "Markt",
        "mall" to "Einkaufszentrum", "zoo" to "Zoo", "stadium" to "Stadion", "guest_house" to "Pension",
        "hostel" to "Hostel", "camping" to "Camping", "fitness_outdoor" to "Fitness draußen", "pastry" to "Konditorei",
    )

    fun of(category: String?) = MAP[category] ?: category ?: "Ort"
}

object Overviews {
    /** Places of these kinds may have no name; they come from the package's spot table. */
    val SPOTS = setOf("toilets", "drinking_water", "defibrillator", "fitness_outdoor")

    val GROUPS = listOf(
        Overview(
            "notfall", "Notfall", "Krankenhaus, Apotheke, Polizei", 0xFFC62828,
            listOf(
                PlaceType("Krankenhaus", listOf("hospital")),
                PlaceType("Notaufnahme", listOf("hospital", "doctor"), feature = "notaufnahme"),
                PlaceType("Apotheke", listOf("pharmacy")),
                PlaceType("Arzt", listOf("doctor")),
                PlaceType("Polizei", listOf("police")),
                PlaceType("Feuerwehr", listOf("fire_station")),
                PlaceType("Defibrillator", listOf("defibrillator")),
            ),
        ),
        Overview(
            "unterwegs", "Unterwegs", "Flughafen, Bahnhof, Parken", 0xFF1565C0,
            listOf(
                PlaceType("Flughafen", listOf("airport")),
                PlaceType("Bahnhof", listOf("station")),
                PlaceType("Busbahnhof", listOf("bus_station")),
                PlaceType("Fähre", listOf("ferry")),
                PlaceType("Parken", listOf("parking")),
                PlaceType("Tanken", listOf("fuel")),
                PlaceType("Laden", listOf("charging")),
            ),
        ),
        Overview(
            "aemter", "Ämter", "Rathaus, Bürgeramt, Post", 0xFF5E35B1,
            listOf(
                PlaceType("Rathaus", listOf("townhall")),
                PlaceType("Bürgeramt", listOf("government")),
                PlaceType("Botschaft", listOf("embassy")),
                PlaceType("Post", listOf("post")),
                PlaceType("Bücherei", listOf("library")),
                PlaceType("Uni", listOf("university")),
            ),
        ),
        Overview(
            "alltag", "Alltag", "Geld, Toilette, Paketstation", 0xFF00796B,
            listOf(
                PlaceType("Geldautomat", listOf("atm", "bank")),
                PlaceType("Toilette", listOf("toilets")),
                PlaceType("Trinkwasser", listOf("drinking_water")),
                PlaceType("Paketstation", listOf("parcel_locker")),
                PlaceType("Waschsalon", listOf("laundry")),
            ),
        ),
        Overview(
            "essen", "Essen", "Restaurant, Café, Bar", 0xFFE65100,
            listOf(
                PlaceType("Restaurant", listOf("restaurant")),
                PlaceType("Café", listOf("cafe")),
                PlaceType("Bar", listOf("bar")),
                PlaceType("Bäcker", listOf("bakery")),
                PlaceType("Imbiss", listOf("fast_food")),
            ),
        ),
        Overview(
            "einkaufen", "Einkaufen", "Supermarkt, Drogerie, Markt", 0xFF6D4C41,
            listOf(
                PlaceType("Supermarkt", listOf("supermarket")),
                PlaceType("Drogerie", listOf("drugstore")),
                PlaceType("Markt", listOf("market")),
                PlaceType("Einkaufszentrum", listOf("mall")),
                PlaceType("Kiosk", listOf("kiosk")),
            ),
        ),
        Overview(
            "freizeit", "Freizeit", "Park, Fitness, Kultur", 0xFF2E7D32,
            listOf(
                PlaceType("Park", listOf("park")),
                PlaceType("Fitness", listOf("gym", "sport", "swimming")),
                PlaceType("Fitness draußen", listOf("fitness_outdoor")),
                PlaceType("Kultur", listOf("culture", "sight")),
                PlaceType("Zoo", listOf("zoo")),
                PlaceType("Stadion", listOf("stadium")),
            ),
        ),
        Overview(
            "uebernachten", "Übernachten", "Hotel, Pension, Camping", 0xFF455A64,
            listOf(
                PlaceType("Hotel", listOf("hotel")),
                PlaceType("Pension", listOf("guest_house")),
                PlaceType("Hostel", listOf("hostel")),
                PlaceType("Camping", listOf("camping")),
            ),
        ),
    )

    /** How far a list looks, step by step, until it has enough: airports lie far apart. */
    fun radii(ids: List<String>): List<Double> =
        if (ids == listOf("airport")) listOf(40_000.0, 120_000.0, 300_000.0)
        else listOf(2_000.0, 10_000.0, 30_000.0)
}

/**
 * The word list: typed words and what they mean. All on the phone, no AI.
 * Keys are folded (lower case, no accents), see [fold].
 */
object Words {
    private val FOOD = listOf("restaurant", "fast_food")

    /** "Küche" in all spellings: a direction of food, never cake. */
    private val KUECHE_WORTE = setOf("kuche", "kueche")
    private val KUCHEN_WORTE = setOf("kuchen", "torte", "torten", "nachtisch", "dessert", "desserts", "nachspeise", "konditorei", "patisserie")
    private val KUCHEN_ARTEN = listOf("cafe", "bakery", "pastry")

    private val CATEGORY_WORDS: Map<String, List<String>> = buildMap {
        fun add(words: String, ids: List<String>) = words.split(" ").forEach { put(it, ids) }
        add("essen restaurant restaurants lokal speisen mittagessen abendessen", FOOD)
        add("imbiss imbisse fastfood schnellimbiss", listOf("fast_food"))
        add("cafe cafes kaffee fruhstuck", listOf("cafe"))
        add("eis eiscafe eisdiele", listOf("cafe"))
        add("bar bars kneipe kneipen pub pubs trinken biergarten", listOf("bar"))
        add("backer backerei brotchen", listOf("bakery"))
        add("supermarkt einkaufen lebensmittel", listOf("supermarket"))
        add("apotheke apotheken", listOf("pharmacy"))
        add("arzt arzte doktor zahnarzt", listOf("doctor"))
        add("krankenhaus krankenhauser klinik notaufnahme", listOf("hospital"))
        add("polizei", listOf("police"))
        add("flughafen flughafens airport", listOf("airport"))
        add("bahnhof bahnhofe", listOf("station"))
        add("busbahnhof", listOf("bus_station"))
        add("tankstelle tanken", listOf("fuel"))
        add("toilette toiletten klo wc", listOf("toilets"))
        add("geldautomat bankautomat", listOf("atm", "bank"))
        add("hotel hotels ubernachten", listOf("hotel", "guest_house", "hostel"))
        add("fitness fitnessstudio gym sport training", listOf("gym", "sport"))
        add("trimm trimmdich calisthenics outdoorfitness fitnessplatz fitnessgerate", listOf("fitness_outdoor"))
    }

    private val EIS = setOf("eis", "eiscafe", "eisdiele")
    private val FITNESS = setOf("gym", "sport", "swimming")

    private val FEATURE_WORDS = mapOf(
        "vegan" to "vegan", "vegane" to "vegan", "veganes" to "vegan",
        "vegetarisch" to "vegetarisch", "vegetarische" to "vegetarisch", "veggie" to "vegetarisch",
        "draussen" to "aussen", "draußen" to "aussen", "außen" to "aussen", "aussen" to "aussen", "terrasse" to "aussen",
        "outdoor" to "aussen", "freien" to "aussen", "biergarten" to "aussen",
        "24h" to "24h", "nachts" to "24h",
    )

    /** Words that only fill the sentence. */
    private val FILLER = setOf(
        "ich", "will", "mochte", "mochten", "suche", "such", "wir", "gehen", "geh", "gibt", "es", "wo", "was", "wie",
        "ein", "eine", "einen", "einem", "der", "die", "das", "den", "dem", "zum", "zur", "zu", "mit", "und", "oder",
        "beim", "bei", "nach", "in", "im", "am", "an", "auf", "hier", "nahe", "nah", "umgebung",
        "gut", "gute", "guten", "gutes", "lecker", "leckeres", "bitte", "mal", "etwas", "irgendwo", "hunger",
        "naher", "nachste", "nachsten", "nachstes", "offen",
    )

    private val FEATURE_LABELS = mapOf(
        "vegan" to "vegan", "vegetarisch" to "vegetarisch", "aussen" to "draußen sitzen", "24h" to "rund um die Uhr",
        "notaufnahme" to "Notaufnahme", "rollstuhl" to "rollstuhlgerecht",
    )

    fun featureLabel(f: String) = FEATURE_LABELS[f] ?: f

    /** The cuisine whose first OpenStreetMap value this is. */
    fun kuecheFor(value: String): Kueche? = Kuechen.alle().firstOrNull { it.osm.firstOrNull() == value }
        ?: Kuechen.alle().firstOrNull { value in it.osm }

    fun cuisineLabel(value: String): String? = kuecheFor(value)?.name

    /** Words in names that stand for a cuisine: its own, and its name ("Libanon"). */
    fun namensworteFor(k: Kueche): List<String> =
        (k.namensworte + k.name.lowercase()).filter { it.length >= 4 }.distinct()

    /** Words in names that stand for these cuisines ("pizzeria" for pizza). */
    fun namesFor(values: List<String>): List<String> =
        Kuechen.alle().filter { c -> c.osm.firstOrNull() in values }.flatMap { namensworteFor(it) }.distinct()

    /** Every cuisine value the list knows, in a fixed order. */
    fun cuisineValues(): List<String> = Kuechen.alle().flatMap { it.osm }.distinct()

    /**
     * Common German words, folded (assets/woerter.txt, loaded at the start):
     * a word that is one of them is never taken for a typo ("kirche" is not
     * "kimchi", "nichts" not "nachos").
     */
    @Volatile var woerterbuch: Set<String> = emptySet()

    /** Every word the list knows, folded: the typo search tries them too. */
    val known: Set<String>
        get() {
            val eigene = Kuechen.eigene
            knownCache?.let { (von, set) -> if (von === eigene) return set }
            val set = Kuechen.alle().flatMap { it.worte() }.toSet() + Kuechen.GERICHTE.flatMap { g -> g.worte.map { fold(it) } } +
                CATEGORY_WORDS.keys + FEATURE_WORDS.keys + KUCHEN_WORTE + KUECHE_WORTE
            knownCache = eigene to set
            return set
        }
    @Volatile private var knownCache: Pair<List<Kueche>, Set<String>>? = null

    /** True when the word (folded) is one the list knows by itself ("indisch", not "indosch"). */
    fun isKnown(f: String) = f in known

    /**
     * Reads a search. Null unless it names a kind, a cuisine, a dish or a
     * feature ("italienische Küche", "pizza in Köln", "vegan", "Kuchen").
     * A word not on the list goes to [OrtSuche.suchworte]; [isTown] tells
     * whether the words after "in" (or the rest) are a town's name, [inNamen]
     * whether a place name in the package holds a (folded) word.
     */
    fun parse(query: String, inNamen: (String) -> Boolean = { false }, isTown: (String) -> Boolean = { false }): OrtSuche? {
        // "ü" may come as u plus two dots (some keyboards, pasted text): one form for the checks below.
        val raw = Normalizer.normalize(query, Normalizer.Form.NFC).trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (raw.isEmpty()) return null
        var ort = ""
        var words = raw
        val inAt = raw.indexOfLast { fold(it) == "in" }
        if (inAt in 0 until raw.size - 1) {
            val name = raw.drop(inAt + 1).joinToString(" ")
            if (isTown(name)) { ort = name; words = raw.take(inAt) }
        }
        val cats = LinkedHashSet<String>()
        val features = LinkedHashSet<String>()
        val labels = LinkedHashSet<String>()
        val cuisines = LinkedHashSet<String>()
        var kueche: Kueche? = null
        var gericht: Gericht? = null
        var sawKueche = false
        var kuchen = false
        val rest = ArrayList<String>()
        val ungedeutet = ArrayList<String>()
        for ((i, w) in words.withIndex()) {
            val f = fold(w).trim('.', '!', '?')
            if (f.isEmpty() || f in FILLER) continue
            val last = i == words.size - 1
            // Whole words first; a word's start only while typing the last one,
            // and only when it has no umlaut ("küch" is not "kuchen").
            val start = last && w.lowercase().trim('.', '!', '?') == f && f.length >= 4
            when {
                f == "kuche" || f == "kueche" || (w.lowercase() == "küchen") -> sawKueche = true
                f in KUCHEN_WORTE -> kuchen = true
                Kuechen.zuWort(f) != null -> { val k = Kuechen.zuWort(f)!!; if (kueche == null) kueche = k }
                CATEGORY_WORDS[f] != null -> {
                    cats += CATEGORY_WORDS.getValue(f)
                    if (f in EIS) { cuisines += "ice_cream"; labels += "Eis" }
                    FEATURE_WORDS[f]?.let { features += it }
                }
                FEATURE_WORDS[f] != null -> features += FEATURE_WORDS.getValue(f)
                Kuechen.gericht(f) != null -> { if (gericht == null) gericht = Kuechen.gericht(f)!!.first }
                start && prefixKueche(f) != null -> { if (kueche == null) kueche = prefixKueche(f) }
                start && prefixOf(CATEGORY_WORDS, f) != null -> cats += prefixOf(CATEGORY_WORDS, f)!!
                // A common word ("kindern") only as a name's word when a place is so called.
                f in woerterbuch && !inNamen(f) -> ungedeutet += w
                else -> rest += w
            }
        }
        if (kuchen) { cats += KUCHEN_ARTEN; labels += "Nachspeise" }
        if (gericht != null && kueche == null) kueche = Kuechen.byId(gericht.kueche)
        if (cats.isEmpty() && kueche == null && features.isEmpty() && cuisines.isEmpty() && !sawKueche && gericht == null) return null
        // A town without "in": "pizza köln".
        val unread = words.filter { it in rest || it in ungedeutet }
        if (ort.isEmpty() && unread.isNotEmpty() && isTown(unread.joinToString(" "))) {
            ort = unread.joinToString(" ")
            rest.clear()
            ungedeutet.clear()
        }
        // Fitness outdoors is the fitness place, not a terrace.
        if ("aussen" in features && cats.any { it in FITNESS }) {
            features -= "aussen"
            cats.removeAll(FITNESS)
            cats += "fitness_outdoor"
        }
        val k = kueche
        if (k != null) cuisines += k.osm
        // A cuisine, a dish, "Küche" or a feature alone means somewhere to eat.
        if (cats.isEmpty()) cats += if ("ice_cream" in cuisines) listOf("cafe") else FOOD
        return OrtSuche(
            kategorien = cats.toList(),
            kuechen = cuisines.toList(),
            merkmale = features.toList(),
            namensworte = k?.let { namensworteFor(it) } ?: emptyList(),
            ort = ort,
            suchworte = rest,
            kuechenText = labels.toList(),
            kueche = k?.id ?: "",
            kuecheOffen = sawKueche && k == null,
            gerichtWorte = gericht?.worte ?: emptyList(),
            gerichtText = gericht?.label ?: "",
            ungedeutet = ungedeutet,
        )
    }

    /** The one cuisine one of whose words starts with a word of 4 letters or more ("italie"). */
    private fun prefixKueche(f: String): Kueche? =
        Kuechen.alle().filter { k -> k.worte().any { it.startsWith(f) } }.distinctBy { it.id }.singleOrNull()

    /** The one entry whose key starts with a word of 4 letters or more. */
    private fun <T> prefixOf(map: Map<String, T>, f: String): T? {
        if (f.length < 4) return null
        val hits = map.filterKeys { it.startsWith(f) }.values.distinct()
        return hits.singleOrNull()
    }

    /** Lower case without accents: "Köln" gives "koln", as the package's word table. */
    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "")

    /** Edits (insert, delete, replace, swap of two letters) from a to b, up to [max]; max + 1 when more. */
    fun distance(a: String, b: String, max: Int = 2): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        val prev2 = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var best = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < best) best = v
            }
            if (best > max) return max + 1
            prev.copyInto(prev2)
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length].coerceAtMost(max + 1)
    }

    /** How many edits a word of this length may have: 1 up to 5 letters, 2 from 6. */
    fun allowed(length: Int) = if (length < 6) 1 else 2

    /**
     * True when [typed] may be a typo of [word]: the same first letter, and
     * no more edits than the shorter of the two words allows ("kindern" is
     * not "inder", "pizzaria" is "pizzeria").
     */
    fun tippfehler(typed: String, word: String): Boolean {
        if (typed.isEmpty() || word.isEmpty() || typed[0] != word[0]) return false
        if (typed in woerterbuch && typed !in known) return false
        // Two edits only between long words: short German words lie one or
        // two letters apart all the time ("frisch", "fisch").
        val kurz = minOf(typed.length, word.length)
        val max = if (kurz < 4) 0 else if (kurz < 8) 1 else 2
        return distance(typed, word, max) <= max
    }

    /** The best of [candidates] (word, how often) for a typed word, or null. */
    fun closest(word: String, candidates: List<Pair<String, Int>>): String? {
        val max = allowed(word.length)
        return candidates.asSequence()
            .filter { it.first != word && tippfehler(word, it.first) }
            .map { Triple(it.first, distance(word, it.first, max), it.second) }
            .sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
            .firstOrNull()?.first
    }
}
