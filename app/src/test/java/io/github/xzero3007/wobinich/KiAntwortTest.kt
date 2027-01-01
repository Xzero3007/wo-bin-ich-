package io.github.xzero3007.wobinich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiAntwortTest {
    private fun check(answer: Map<String, Any>): OrtSuche? {
        @Suppress("UNCHECKED_CAST")
        return KiAntwort.pruefen(
            liste = { answer[it] as? List<String> },
            text = { answer[it] as? String },
            kategorien = KiAntwort.kategorien(),
            kuechen = KiAntwort.kuechen(listOf("italian", "pizza", "kebab")),
        )
    }

    @Test
    fun keepsOnlyOurValues() {
        val s = check(mapOf("kategorien" to listOf("restaurant", "casino"), "kuechen" to listOf("italian", "martian"), "merkmale" to listOf("aussen", "laut")))!!
        assertEquals(listOf("restaurant"), s.kategorien)
        assertEquals("italian", s.kueche)
        assertTrue("martian" !in s.kuechen)
        assertEquals(listOf("aussen"), s.merkmale)
        assertTrue("pizzeria" in s.namensworte)
        assertTrue(s.vonKi)
        assertEquals("Restaurant, Küche: Italien, draußen sitzen", s.text())
    }

    @Test
    fun aCuisineAloneMeansFood() {
        assertEquals(listOf("restaurant", "fast_food"), check(mapOf("kuechen" to listOf("kebab")))!!.kategorien)
    }

    @Test
    fun atMostFiveAndPlainWords() {
        val s = check(mapOf(
            "kategorien" to listOf("bar", "cafe", "restaurant", "fast_food", "bakery", "kiosk", "hotel"),
            "name" to "<a href=x>Klick</a>", "ort" to "Köln", "suchworte" to listOf("roma", "http://x.y", "a".repeat(50)),
        ))!!
        assertEquals(5, s.kategorien.size)
        assertEquals("", s.name)
        assertEquals("Köln", s.ort)
        assertEquals(listOf("roma"), s.suchworte)
    }

    @Test
    fun aNameAloneIsATextSearch() {
        val s = check(mapOf("name" to "Flughafen Berlin Brandenburg"))!!
        assertTrue(s.kategorien.isEmpty())
        assertEquals("Flughafen Berlin Brandenburg", s.name)
    }

    @Test
    fun nothingUsable() {
        assertNull(check(mapOf("kategorien" to listOf("casino"), "suchworte" to listOf("x"))))
        assertNull(check(emptyMap()))
    }
}
