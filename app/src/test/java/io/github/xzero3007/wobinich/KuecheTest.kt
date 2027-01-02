package io.github.xzero3007.wobinich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The examples of the board "Land oder Region plus Küche" and "Ähnliche Suchen". */
class KuecheTest {
    @Test
    fun kuecheIsNeverCake() {
        val s = Words.parse("italienische küche")!!
        assertEquals("italian", s.kueche)
        assertFalse("cafe" in s.kategorien)
        assertEquals(listOf("restaurant", "fast_food"), s.kategorien)
        assertEquals(listOf("restaurant", "fast_food"), Words.parse("italienische kuche")!!.kategorien)
        assertEquals(listOf("restaurant", "fast_food"), Words.parse("Italienische Küche")!!.kategorien)
    }

    @Test
    fun lebaneseWithArabBelow() {
        val s = Words.parse("libanesische Küche")!!
        assertEquals("lebanese", s.kueche)
        assertEquals("arab", s.aehnlich!!.id)
        assertTrue("libanon" in s.namensworte)
        assertEquals("Restaurant, Imbiss, Küche: Libanon", s.text())
    }

    @Test
    fun anyCountry() {
        assertEquals("georgian", Words.parse("georgische Küche")!!.kueche)
        assertEquals("russian", Words.parse("russische Küche")!!.kueche)
        assertEquals("polish", Words.parse("polnisch essen")!!.kueche)
        val sic = Words.parse("sizilianische Küche")!!
        assertEquals("sicilian", sic.kueche)
        assertEquals("italian", sic.aehnlich!!.id)
    }

    @Test
    fun kuecheAloneAsks() {
        val s = Words.parse("Küche")!!
        assertTrue(s.kuecheOffen)
        assertEquals("", s.kueche)
        assertEquals("Restaurant, Imbiss, Küche: ?", s.text())
    }

    @Test
    fun cakeIsDessert() {
        val s = Words.parse("Kuchen")!!
        assertEquals(listOf("cafe", "bakery", "pastry"), s.kategorien)
        assertFalse(s.kuecheOffen)
    }

    @Test
    fun typingKuechStaysOpen() {
        // "küch" while typing is not the start of "kuchen".
        assertNull(Words.parse("küch")?.kategorien?.firstOrNull { it == "pastry" })
    }

    @Test
    fun dishes() {
        val s = Words.parse("Spaghetti")!!
        assertEquals("italian", s.kueche)
        assertTrue("spaghetti" in s.gerichtWorte)
        assertEquals("italian", Words.parse("spagethi")!!.kueche)
        assertEquals("lebanese", Words.parse("falafel")!!.kueche)
        assertEquals("japanese", Words.parse("ramen")!!.kueche)
    }

    @Test
    fun umlautInBothForms() {
        val zwei = "Ku\u0308che" // u plus two dots, as some keyboards send it
        for (k in listOf("Küche", zwei, "Kueche", "KÜCHE")) {
            assertEquals(k, "italian", Words.parse("italienische $k")!!.kueche)
            assertEquals(k, "lebanese", Words.parse("libanesische $k")!!.kueche)
            assertTrue(k, Words.parse(k)!!.kuecheOffen)
        }
        for (k in listOf("Küchen", "Ku\u0308chen")) assertTrue(k, Words.parse(k)!!.kuecheOffen)
        assertTrue("pastry" in Words.parse("Kuchen")!!.kategorien)
        assertEquals("", Words.parse("Kuchen")!!.kueche)
        assertNull(Words.parse("ku\u0308ch")?.kategorien?.firstOrNull { it == "pastry" })
        assertEquals("turkish", Words.parse("tu\u0308rkische Küche")!!.kueche)
        assertEquals(Gemerkt.key("italienische Küche"), Gemerkt.key("italienische Ku\u0308che"))
    }

    @Test
    fun outdoorFitness() {
        val s = Words.parse("outdoor fitness")!!
        assertEquals(listOf("fitness_outdoor"), s.kategorien)
        assertTrue(s.merkmale.isEmpty())
        assertEquals(listOf("aussen"), Words.parse("draußen essen")!!.merkmale)
    }

    @Test
    fun signsCanBeTakenAway() {
        val s = Words.parse("vegan italienische Küche")!!
        val without = s.ohne(s.schilder().first { it.art == Schild.KUECHE })
        assertEquals("", without.kueche)
        assertTrue(without.kuechen.isEmpty())
        assertEquals(listOf("vegan"), without.merkmale)
        val changed = s.mitKueche(Kuechen.byId("greek")!!)
        assertEquals("Küche: Griechenland", changed.schilder().first { it.art == Schild.KUECHE }.label)
    }

    @Test
    fun remembered() {
        val suche = Words.parse("italienische Küche")!!.copy(vonKi = true)
        var alle = Gemerkt.merken(emptyList(), "was italienisches", suche, 1)
        assertEquals(1, alle.size)
        assertNotNull(Gemerkt.finde("Was  Italienisches", alle))
        assertFalse(Gemerkt.finde("was italienisches", alle)!!.aehnlich)
        alle = Gemerkt.merken(alle, "italienische Küche", suche, 2)
        assertTrue(Gemerkt.finde("küche italienische", alle)!!.aehnlich)
        assertTrue(Gemerkt.finde("italiensiche Küche", alle)!!.aehnlich)
        val indisch = Gemerkt.merken(emptyList(), "indisch essen", Words.parse("indisch essen")!!, 1)
        assertNull(Gemerkt.finde("indonesisch essen", indisch))
        // Fest first, and it stays when a new model comes.
        alle = Gemerkt.festhalten(alle, alle.first())
        assertEquals(1, Gemerkt.neuesModell(alle).size)
        assertTrue(Gemerkt.finde("was italienisches", alle)!!.eintrag.fest)
        // At most 200 in Zuletzt, the longest unused goes.
        var many = emptyList<Eintrag>()
        for (i in 0..205) many = Gemerkt.merken(many, "suche $i", suche, i.toLong())
        assertEquals(Gemerkt.MAX, many.size)
        assertNull(Gemerkt.finde("suche 0", many)?.takeIf { !it.aehnlich })
        assertEquals("italienisch" to "Köln", Gemerkt.ohneOrt("italienisch in Köln") { it == "Köln" })
    }
}
