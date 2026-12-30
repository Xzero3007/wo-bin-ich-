package io.github.xzero3007.wobinich

import java.text.Normalizer

/** One kind in an overview: its chip label and the index categories it covers; [feature] narrows it further. */
data class PlaceType(val label: String, val ids: List<String>, val feature: String? = null)

/** A group of the overviews (Notfall, Unterwegs, ...): a coloured card with its kinds. */
data class Overview(val id: String, val name: String, val sub: String, val color: Long, val types: List<PlaceType>) {
    val ids get() = types.flatMap { it.ids }.distinct()
}

/**
 * What a search asks for, read from the typed words ("italienisch essen in
 * Köln"). The word list below fills it now; a local AI may fill the same
 * object later (format ort_suche of the AI app's interface). The search
 * behind it stays the same.
 */
data class OrtSuche(
    val kategorien: List<String> = emptyList(),
    val kuechen: List<String> = emptyList(),
    val merkmale: List<String> = emptyList(),
    /** Words a name may hold instead of a cuisine tag ("pizzeria", "trattoria"). */
    val namensworte: List<String> = emptyList(),
    /** A named town, or empty. */
    val ort: String = "",
    /** Words that are none of the above: the text search gets them. */
    val suchworte: List<String> = emptyList(),
    /** How the cuisines were named ("italienisch"), for [text]. */
    val kuechenText: List<String> = emptyList(),
    /** A proper name the AI made out ("Flughafen Berlin Brandenburg"), searched as text. */
    val name: String = "",
    /** True when the local AI read it, not the word list. */
    val vonKi: Boolean = false,
) {
    val empty get() = kategorien.isEmpty() && kuechen.isEmpty() && merkmale.isEmpty()

    /** "Restaurant, Imbiss, italienisch" for the line above the results. */
    fun text(): String = (
        kategorien.map { Labels.of(it) } +
            kuechenText.ifEmpty { kuechen.take(1).mapNotNull { Words.cuisineLabel(it) } } +
            merkmale.map { Words.featureLabel(it) }
        ).distinct().joinToString(", ").let { if (name.isNotBlank()) listOf(it, "„$name“").filter { t -> t.isNotBlank() }.joinToString(", ") else it } +
            if (ort.isNotBlank()) " in $ort" else ""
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
        "hostel" to "Hostel", "camping" to "Camping",
    )

    fun of(category: String?) = MAP[category] ?: category ?: "Ort"
}

object Overviews {
    /** Places of these kinds may have no name; they come from the package's spot table. */
    val SPOTS = setOf("toilets", "drinking_water", "defibrillator")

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
    private data class Cuisine(val values: List<String>, val label: String, val names: List<String> = emptyList())

    private val FOOD = listOf("restaurant", "fast_food")

    private val CUISINES: Map<String, Cuisine> = buildMap {
        fun add(words: String, c: Cuisine) = words.split(" ").forEach { put(it, c) }
        add("italienisch italienische italienischen italiener italien", Cuisine(listOf("italian", "pizza", "italian_pizza"), "italienisch", listOf("pizzeria", "trattoria", "osteria", "ristorante")))
        add("pizza pizzeria pizzen", Cuisine(listOf("pizza", "italian_pizza", "italian"), "Pizza", listOf("pizza", "pizzeria")))
        add("pasta", Cuisine(listOf("italian", "pasta"), "Pasta", listOf("pasta", "trattoria")))
        add("griechisch griechische grieche griechen", Cuisine(listOf("greek"), "griechisch", listOf("taverna", "taverne", "gyros")))
        add("gyros", Cuisine(listOf("greek", "gyros"), "Gyros", listOf("gyros")))
        add("turkisch turkische turke", Cuisine(listOf("turkish", "kebab"), "türkisch", listOf("kebap", "kebab")))
        add("doner doener kebab kebap", Cuisine(listOf("kebab", "turkish"), "Döner", listOf("doner", "döner", "kebap", "kebab")))
        add("asiatisch asiatische asiate", Cuisine(listOf("asian", "chinese", "vietnamese", "thai", "japanese", "korean", "sushi"), "asiatisch", listOf("asia", "wok")))
        add("chinesisch chinesische chinese", Cuisine(listOf("chinese"), "chinesisch", listOf("china")))
        add("japanisch japanische japaner", Cuisine(listOf("japanese", "sushi", "ramen"), "japanisch"))
        add("sushi", Cuisine(listOf("sushi", "japanese"), "Sushi", listOf("sushi")))
        add("ramen", Cuisine(listOf("ramen", "japanese"), "Ramen", listOf("ramen")))
        add("thai thailandisch thailandische", Cuisine(listOf("thai"), "thailändisch", listOf("thai")))
        add("vietnamesisch vietnamesische vietnamese", Cuisine(listOf("vietnamese"), "vietnamesisch", listOf("pho")))
        add("koreanisch koreanische", Cuisine(listOf("korean"), "koreanisch"))
        add("indisch indische inder", Cuisine(listOf("indian"), "indisch"))
        add("mexikanisch mexikanische mexikaner", Cuisine(listOf("mexican", "tex-mex"), "mexikanisch", listOf("taco", "burrito")))
        add("spanisch spanische tapas", Cuisine(listOf("spanish", "tapas"), "spanisch", listOf("tapas", "bodega")))
        add("portugiesisch portugiesische", Cuisine(listOf("portuguese"), "portugiesisch"))
        add("franzosisch franzosische franzose", Cuisine(listOf("french"), "französisch", listOf("bistro", "brasserie")))
        add("deutsch deutsche gutburgerlich regional", Cuisine(listOf("german", "regional"), "deutsch", listOf("brauhaus", "gasthaus", "gasthof")))
        add("burger burgers", Cuisine(listOf("burger"), "Burger", listOf("burger")))
        add("steak steaks steakhaus steakhouse", Cuisine(listOf("steak_house"), "Steak", listOf("steak")))
        add("fisch meeresfruchte", Cuisine(listOf("fish", "seafood", "fish_and_chips"), "Fisch", listOf("fisch")))
        add("libanesisch libanesische arabisch arabische", Cuisine(listOf("lebanese", "arab", "middle_eastern"), "arabisch"))
        add("falafel", Cuisine(listOf("falafel", "lebanese"), "Falafel", listOf("falafel")))
        add("persisch persische", Cuisine(listOf("persian"), "persisch"))
        add("balkan kroatisch serbisch", Cuisine(listOf("balkan", "croatian", "serbian"), "Balkan"))
        add("polnisch polnische", Cuisine(listOf("polish"), "polnisch"))
        add("afrikanisch afrikanische athiopisch", Cuisine(listOf("african", "ethiopian", "eritrean"), "afrikanisch"))
        add("amerikanisch amerikanische", Cuisine(listOf("american", "burger"), "amerikanisch"))
        add("hahnchen chicken", Cuisine(listOf("chicken"), "Hähnchen", listOf("chicken", "hähnchen")))
        add("currywurst wurst", Cuisine(listOf("sausage", "german"), "Wurst", listOf("currywurst", "wurst")))
    }

    private val CATEGORY_WORDS: Map<String, List<String>> = buildMap {
        fun add(words: String, ids: List<String>) = words.split(" ").forEach { put(it, ids) }
        add("essen restaurant restaurants lokal speisen mittagessen abendessen", FOOD)
        add("imbiss imbisse fastfood schnellimbiss", listOf("fast_food"))
        add("cafe cafes kaffee kuchen fruhstuck", listOf("cafe"))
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
    }

    private val EIS = setOf("eis", "eiscafe", "eisdiele")

    private val FEATURE_WORDS = mapOf(
        "vegan" to "vegan", "vegane" to "vegan", "veganes" to "vegan",
        "vegetarisch" to "vegetarisch", "vegetarische" to "vegetarisch", "veggie" to "vegetarisch",
        "draussen" to "aussen", "draußen" to "aussen", "außen" to "aussen", "terrasse" to "aussen", "aussen" to "aussen", "biergarten" to "aussen",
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

    /** Words in names that stand for these cuisines ("pizzeria" for pizza). */
    fun namesFor(values: List<String>): List<String> =
        CUISINES.values.filter { c -> c.values.first() in values }.flatMap { it.names }.distinct()

    /** Every cuisine value the list knows. */
    fun cuisineValues(): List<String> = CUISINES.values.flatMap { it.values }.distinct()

    fun cuisineLabel(value: String): String? = CUISINES.values.firstOrNull { value == it.values.first() }?.label

    /** Every word the list knows, folded: the typo search tries them too. */
    val known: Set<String> get() = CUISINES.keys + CATEGORY_WORDS.keys + FEATURE_WORDS.keys

    /**
     * Reads a search. Null unless it names a kind, a cuisine or a feature
     * ("italienisch essen", "pizza", "vegan in Köln"). A word not on the
     * list goes to [OrtSuche.suchworte]; [isTown] tells whether the words
     * after "in" (or the last ones) are a town's name.
     */
    fun parse(query: String, isTown: (String) -> Boolean = { false }): OrtSuche? {
        val raw = query.trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (raw.isEmpty()) return null
        // "… in Köln": what follows "in" is the town when it is one.
        var ort = ""
        var words = raw
        val inAt = raw.indexOfLast { fold(it) == "in" }
        if (inAt in 0 until raw.size - 1) {
            val name = raw.drop(inAt + 1).joinToString(" ")
            if (isTown(name)) { ort = name; words = raw.take(inAt) }
        }
        val cats = LinkedHashSet<String>()
        val cuisines = LinkedHashSet<String>()
        val features = LinkedHashSet<String>()
        val names = LinkedHashSet<String>()
        val labels = LinkedHashSet<String>()
        val rest = ArrayList<String>()
        for ((i, w) in words.withIndex()) {
            val f = fold(w).trim('.', '!', '?')
            if (f.isEmpty() || f in FILLER) continue
            val last = i == words.size - 1
            val c = CUISINES[f] ?: if (last) prefixOf(CUISINES, f) else null
            val k = CATEGORY_WORDS[f] ?: if (last) prefixOf(CATEGORY_WORDS, f) else null
            val ft = FEATURE_WORDS[f]
            when {
                c != null -> { cuisines += c.values; names += c.names; labels += c.label }
                ft != null && k == null -> features += ft
                k != null -> { cats += k; if (f in EIS) { cuisines += "ice_cream"; labels += "Eis" }; ft?.let { features += it } }
                else -> rest += w
            }
        }
        if (cats.isEmpty() && cuisines.isEmpty() && features.isEmpty()) return null
        // A town without "in": "pizza köln".
        if (ort.isEmpty() && rest.isNotEmpty() && isTown(rest.joinToString(" "))) {
            ort = rest.joinToString(" ")
            rest.clear()
        }
        // A cuisine or a feature alone means somewhere to eat.
        if (cats.isEmpty()) cats += if ("ice_cream" in cuisines) listOf("cafe") else FOOD
        return OrtSuche(cats.toList(), cuisines.toList(), features.toList(), names.toList(), ort, rest, labels.toList())
    }

    /** The one entry whose key starts with a word of 4 letters or more (typing "italie"). */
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

    /** The best of [candidates] (word, how often) for a typed word, or null. */
    fun closest(word: String, candidates: List<Pair<String, Int>>): String? {
        val max = allowed(word.length)
        return candidates.asSequence()
            .filter { it.first != word }
            .map { Triple(it.first, distance(word, it.first, max), it.second) }
            .filter { it.second <= max }
            .sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
            .firstOrNull()?.first
    }
}
