package io.github.xzero3007.wobinich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    @Test
    fun italianFood() {
        val s = Words.parse("italienisch essen")!!
        assertEquals(listOf("restaurant", "fast_food"), s.kategorien)
        assertTrue("italian" in s.kuechen)
        assertTrue("pizzeria" in s.namensworte)
        assertTrue(s.suchworte.isEmpty())
        assertEquals("Restaurant, Imbiss, Küche: Italien", s.text())
        assertEquals("italian", s.kueche)
    }

    @Test
    fun aCuisineAloneMeansSomewhereToEat() {
        val s = Words.parse("Ich will Sushi")!!
        assertEquals(listOf("restaurant", "fast_food"), s.kategorien)
        assertTrue("sushi" in s.kuechen)
    }

    @Test
    fun townAfterIn() {
        val s = Words.parse("Pizza in Köln") { it == "Köln" }!!
        assertEquals("Köln", s.ort)
        assertTrue("pizza" in s.kuechen)
        val t = Words.parse("döner köln") { it.lowercase() == "köln" }!!
        assertEquals("köln", t.ort)
        assertTrue("kebab" in t.kuechen || "turkish" in t.kuechen)
    }

    @Test
    fun featuresAndKinds() {
        val s = Words.parse("vegan draußen")!!
        assertEquals(listOf("vegan", "aussen"), s.merkmale)
        val b = Words.parse("Kneipe")!!
        assertEquals(listOf("bar"), b.kategorien)
        val e = Words.parse("eisdiele")!!
        assertEquals(listOf("cafe"), e.kategorien)
        assertEquals(listOf("ice_cream"), e.kuechen)
    }

    @Test
    fun typingTheLastWord() {
        assertTrue("italian" in Words.parse("essen itali")!!.kuechen)
    }

    @Test
    fun plainSearchesStayPlain() {
        assertNull(Words.parse("Kurfürstendamm 10"))
        assertNull(Words.parse("Barbarossaplatz"))
        assertNull(Words.parse(""))
    }

    @Test
    fun otherWordsGoToTheTextSearch() {
        val s = Words.parse("pizza roma")!!
        assertEquals(listOf("roma"), s.suchworte)
    }

    @Test
    fun foldAndTypos() {
        assertEquals("koln", Words.fold("Köln"))
        assertEquals(1, Words.distance("pizzaria", "pizzeria"))
        assertEquals(1, Words.distance("bahnhfo", "bahnhof")) // two letters swapped
        assertEquals(3, Words.distance("abc", "xyzabc"))
        assertEquals("pizzeria", Words.closest("pizzaria", listOf("pizzeria" to 50, "pizza" to 900, "pistazie" to 3)))
        assertEquals("italienisch", Words.closest("italiensch", Words.known.map { it to 1 }))
        assertNull(Words.closest("haus", listOf("maus" to 1).filter { false }))
    }

    @Test
    fun everyKindHasALabel() {
        for (g in Overviews.GROUPS) for (t in g.types) for (id in t.ids) {
            assertTrue("$id has no label", Labels.MAP.containsKey(id))
        }
    }
}
