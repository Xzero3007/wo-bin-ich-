package io.github.xzero3007.wobinich

/**
 * A cuisine by country or region ("Küche: Italien"): its name, the
 * adjective the search reads ("italienisch", also "italienische",
 * "italienischen" …), the OpenStreetMap values, words that stand for it in
 * a name ("Pizzeria"), and the wider cuisine it belongs to ("Sizilien"
 * belongs to "Italien"). [eigen] marks one the owner added.
 */
data class Kueche(
    val id: String,
    val name: String,
    val adjektiv: String,
    val osm: List<String>,
    val namensworte: List<String> = emptyList(),
    val teilVon: String? = null,
    val weitere: List<String> = emptyList(),
    val eigen: Boolean = false,
) {
    /** Every folded word that means this cuisine. */
    fun worte(): List<String> {
        val a = Words.fold(adjektiv)
        val forms = if (a.isBlank()) emptyList() else listOf("", "e", "en", "er", "es", "em").map { a + it }
        return (forms + Words.fold(name) + weitere.map { Words.fold(it) }).filter { it.length >= 3 }.distinct()
    }
}

/** A dish that points to a cuisine ("Spaghetti" → Italien), searched in names first. */
data class Gericht(val worte: List<String>, val kueche: String?, val osm: List<String> = emptyList(), val label: String)

object Kuechen {
    val EINGEBAUT: List<Kueche> = listOf(
        Kueche("italian", "Italien", "italienisch", listOf("italian", "pizza", "italian_pizza", "pasta"), listOf("pizzeria", "trattoria", "osteria", "ristorante"), weitere = listOf("italiener")),
        Kueche("sicilian", "Sizilien", "sizilianisch", listOf("sicilian"), listOf("sicilia", "sizilien"), teilVon = "italian"),
        Kueche("neapolitan", "Neapel", "neapolitanisch", listOf("neapolitan"), listOf("napoli"), teilVon = "italian"),
        Kueche("greek", "Griechenland", "griechisch", listOf("greek"), listOf("taverna", "taverne"), weitere = listOf("grieche", "griechen")),
        Kueche("turkish", "Türkei", "türkisch", listOf("turkish"), listOf("kebap", "kebab"), weitere = listOf("türke")),
        Kueche("kurdish", "Kurdistan", "kurdisch", listOf("kurdish")),
        Kueche("arab", "Arabien", "arabisch", listOf("arab", "arabic", "middle_eastern")),
        Kueche("lebanese", "Libanon", "libanesisch", listOf("lebanese"), listOf("libanon", "liban", "beirut"), teilVon = "arab", weitere = listOf("libanese")),
        Kueche("syrian", "Syrien", "syrisch", listOf("syrian"), listOf("syri", "damask"), teilVon = "arab"),
        Kueche("moroccan", "Marokko", "marokkanisch", listOf("moroccan"), listOf("marrakesch", "marokko"), teilVon = "arab"),
        Kueche("persian", "Iran", "persisch", listOf("persian", "iranian"), listOf("persi"), weitere = listOf("iranisch", "iranische")),
        Kueche("afghan", "Afghanistan", "afghanisch", listOf("afghan")),
        Kueche("israeli", "Israel", "israelisch", listOf("israeli")),
        Kueche("african", "Afrika", "afrikanisch", listOf("african", "ethiopian", "eritrean", "west_african", "nigerian", "ghanaian")),
        Kueche("ethiopian", "Äthiopien", "äthiopisch", listOf("ethiopian"), teilVon = "african"),
        Kueche("eritrean", "Eritrea", "eritreisch", listOf("eritrean"), teilVon = "african"),
        Kueche("asian", "Asien", "asiatisch", listOf("asian", "chinese", "vietnamese", "thai", "japanese", "korean"), listOf("asia", "wok")),
        Kueche("chinese", "China", "chinesisch", listOf("chinese"), listOf("china"), teilVon = "asian", weitere = listOf("chinese")),
        Kueche("sichuan", "Sichuan", "sichuanesisch", listOf("sichuan", "szechuan"), listOf("sichuan", "szechuan"), teilVon = "chinese"),
        Kueche("cantonese", "Kanton", "kantonesisch", listOf("cantonese"), teilVon = "chinese"),
        Kueche("japanese", "Japan", "japanisch", listOf("japanese", "sushi", "ramen"), listOf("sushi", "ramen"), teilVon = "asian", weitere = listOf("japaner")),
        Kueche("korean", "Korea", "koreanisch", listOf("korean"), teilVon = "asian"),
        Kueche("vietnamese", "Vietnam", "vietnamesisch", listOf("vietnamese"), listOf("pho"), teilVon = "asian"),
        Kueche("thai", "Thailand", "thailändisch", listOf("thai"), listOf("thai"), teilVon = "asian", weitere = listOf("thai")),
        Kueche("indonesian", "Indonesien", "indonesisch", listOf("indonesian"), teilVon = "asian"),
        Kueche("malaysian", "Malaysia", "malaysisch", listOf("malaysian"), teilVon = "asian"),
        Kueche("filipino", "Philippinen", "philippinisch", listOf("filipino"), teilVon = "asian"),
        Kueche("indian", "Indien", "indisch", listOf("indian"), listOf("india", "indien"), weitere = listOf("inder")),
        Kueche("pakistani", "Pakistan", "pakistanisch", listOf("pakistani"), teilVon = "indian"),
        Kueche("nepalese", "Nepal", "nepalesisch", listOf("nepalese"), listOf("nepal", "himalaya"), teilVon = "indian"),
        Kueche("sri_lankan", "Sri Lanka", "srilankisch", listOf("sri_lankan"), teilVon = "indian"),
        Kueche("mexican", "Mexiko", "mexikanisch", listOf("mexican", "tex-mex"), listOf("taco", "burrito"), weitere = listOf("mexikaner")),
        Kueche("american", "USA", "amerikanisch", listOf("american", "burger"), listOf("diner")),
        Kueche("brazilian", "Brasilien", "brasilianisch", listOf("brazilian")),
        Kueche("argentinian", "Argentinien", "argentinisch", listOf("argentinian"), listOf("argentin")),
        Kueche("peruvian", "Peru", "peruanisch", listOf("peruvian")),
        Kueche("caribbean", "Karibik", "karibisch", listOf("caribbean", "jamaican")),
        Kueche("hawaiian", "Hawaii", "hawaiianisch", listOf("hawaiian", "poke"), listOf("poke")),
        Kueche("spanish", "Spanien", "spanisch", listOf("spanish", "tapas"), listOf("tapas", "bodega")),
        Kueche("portuguese", "Portugal", "portugiesisch", listOf("portuguese")),
        Kueche("french", "Frankreich", "französisch", listOf("french"), listOf("bistro", "brasserie"), weitere = listOf("franzose")),
        Kueche("german", "Deutschland", "deutsch", listOf("german", "regional"), listOf("brauhaus", "gasthaus", "gasthof", "wirtshaus"), weitere = listOf("gutbürgerlich", "gutbürgerliche")),
        Kueche("bavarian", "Bayern", "bayerisch", listOf("bavarian"), teilVon = "german", weitere = listOf("bayrisch", "bayrische")),
        Kueche("swabian", "Schwaben", "schwäbisch", listOf("swabian"), teilVon = "german"),
        Kueche("austrian", "Österreich", "österreichisch", listOf("austrian"), listOf("wien", "beisl")),
        Kueche("swiss", "Schweiz", "schweizerisch", listOf("swiss"), weitere = listOf("schweizer")),
        Kueche("polish", "Polen", "polnisch", listOf("polish")),
        Kueche("russian", "Russland", "russisch", listOf("russian")),
        Kueche("ukrainian", "Ukraine", "ukrainisch", listOf("ukrainian")),
        Kueche("georgian", "Georgien", "georgisch", listOf("georgian")),
        Kueche("armenian", "Armenien", "armenisch", listOf("armenian")),
        Kueche("hungarian", "Ungarn", "ungarisch", listOf("hungarian")),
        Kueche("czech", "Tschechien", "tschechisch", listOf("czech")),
        Kueche("balkan", "Balkan", "", listOf("balkan", "croatian", "serbian", "bosnian"), weitere = listOf("balkan")),
        Kueche("croatian", "Kroatien", "kroatisch", listOf("croatian"), teilVon = "balkan"),
        Kueche("serbian", "Serbien", "serbisch", listOf("serbian"), teilVon = "balkan"),
        Kueche("bosnian", "Bosnien", "bosnisch", listOf("bosnian"), teilVon = "balkan"),
        Kueche("british", "Großbritannien", "britisch", listOf("british", "english"), weitere = listOf("englisch", "englische")),
        Kueche("irish", "Irland", "irisch", listOf("irish")),
        Kueche("scandinavian", "Skandinavien", "skandinavisch", listOf("scandinavian", "swedish", "danish", "norwegian")),
        Kueche("dutch", "Niederlande", "niederländisch", listOf("dutch"), weitere = listOf("holländisch", "holländische")),
        Kueche("mediterranean", "Mittelmeer", "mediterran", listOf("mediterranean")),
    )

    /** Directions that are no country: searched like a cuisine. */
    val RICHTUNGEN: List<Kueche> = listOf(
        Kueche("pizza", "Pizza", "", listOf("pizza", "italian_pizza", "italian"), listOf("pizza", "pizzeria"), teilVon = "italian", weitere = listOf("pizza", "pizzeria", "pizzen")),
        Kueche("burger", "Burger", "", listOf("burger"), listOf("burger"), weitere = listOf("burger", "burgers")),
        Kueche("steak_house", "Steak", "", listOf("steak_house"), listOf("steak"), weitere = listOf("steak", "steaks", "steakhaus", "steakhouse")),
        Kueche("fish", "Fisch", "", listOf("fish", "seafood", "fish_and_chips"), listOf("fisch"), weitere = listOf("fisch", "meeresfrüchte")),
        Kueche("chicken", "Hähnchen", "", listOf("chicken"), listOf("chicken", "hähnchen"), weitere = listOf("hähnchen", "chicken")),
        Kueche("sausage", "Wurst", "", listOf("sausage", "german"), listOf("currywurst", "wurst"), weitere = listOf("currywurst", "wurst")),
        Kueche("kebab", "Döner", "", listOf("kebab", "turkish"), listOf("döner", "doner", "kebap", "kebab"), teilVon = "turkish", weitere = listOf("döner", "doener", "kebab", "kebap")),
    )

    /** Dishes: "Spaghetti" finds places with Spaghetti in the name first, then the cuisine. */
    val GERICHTE: List<Gericht> = listOf(
        Gericht(listOf("spaghetti", "pasta", "lasagne", "risotto", "gnocchi", "tiramisu"), "italian", label = "Pasta"),
        Gericht(listOf("lahmacun", "pide", "börek"), "turkish", label = "Lahmacun"),
        Gericht(listOf("gyros", "souvlaki", "moussaka", "tzatziki"), "greek", label = "Gyros"),
        Gericht(listOf("falafel", "hummus", "humus", "shawarma", "schawarma"), "lebanese", label = "Falafel"),
        Gericht(listOf("sushi", "ramen", "tempura", "udon", "maki"), "japanese", label = "Sushi"),
        Gericht(listOf("banh", "bobun"), "vietnamese", label = "Banh Mi"),
        Gericht(listOf("curry", "tandoori", "naan", "biryani", "masala"), "indian", label = "Curry"),
        Gericht(listOf("dimsum", "dumplings"), "chinese", label = "Dim Sum"),
        Gericht(listOf("tacos", "taco", "burrito", "nachos", "quesadilla", "enchilada"), "mexican", label = "Tacos"),
        Gericht(listOf("paella", "tapas"), "spanish", label = "Paella"),
        Gericht(listOf("hamburger", "cheeseburger"), "burger", label = "Burger"),
        Gericht(listOf("schnitzel", "bratwurst", "schweinshaxe", "haxe", "spätzle", "knödel"), "german", label = "Schnitzel"),
        Gericht(listOf("pierogi", "piroggen"), "polish", label = "Pierogi"),
        Gericht(listOf("pelmeni", "borschtsch", "blini"), "russian", label = "Pelmeni"),
        Gericht(listOf("khachapuri", "chatschapuri", "chinkali"), "georgian", label = "Chatschapuri"),
        Gericht(listOf("cevapcici", "ćevapčići", "pljeskavica"), "balkan", label = "Ćevapčići"),
        Gericht(listOf("bibimbap", "kimchi", "bulgogi"), "korean", label = "Bibimbap"),
        Gericht(listOf("poke", "bowl"), "hawaiian", label = "Poke"),
        Gericht(listOf("croissant", "crepes", "crêpes", "quiche"), "french", label = "Crêpes"),
        Gericht(listOf("pho"), "vietnamese", label = "Pho"),
    )

    /** The owner's own entries (Einstellungen → Küchen), set by the app at the start. */
    @Volatile var eigene: List<Kueche> = emptyList()

    fun alle(): List<Kueche> = EINGEBAUT + RICHTUNGEN + eigene

    fun byId(id: String?): Kueche? = id?.let { i -> alle().firstOrNull { it.id == i } }

    /** The cuisine a folded word means, own entries first. */
    fun zuWort(f: String): Kueche? = (eigene + EINGEBAUT + RICHTUNGEN).firstOrNull { f in it.worte() }

    /** The dish a folded word means, also with a typo ("spagethi"). */
    fun gericht(f: String): Pair<Gericht, String>? {
        if (f.length < 3) return null
        for (g in GERICHTE) for (w in g.worte) if (Words.fold(w) == f) return g to w
        if (f.length < 5) return null
        for (g in GERICHTE) for (w in g.worte) {
            val fw = Words.fold(w)
            if (fw.length >= 5 && Words.distance(f, fw, Words.allowed(fw.length)) <= Words.allowed(fw.length)) return g to w
        }
        return null
    }

    /** "italienische Küche", for a line like "Keine italienische Küche im Umkreis …". */
    fun alsText(k: Kueche): String = if (k.adjektiv.isNotBlank()) "${k.adjektiv}e Küche" else "Küche „${k.name}“"
}
