package io.github.xzero3007.wobinich

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Common words must stay what they are: none may be mended into a cuisine,
 * a dish, a feature or a kind of place, and none may be read as one by itself.
 */
class TippfehlerTest {
    private val datei = File("src/main/assets/woerter.txt")
    private val woerter: List<String> = datei.readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    @Before
    fun laden() { Words.woerterbuch = woerter.toSet() }

    /** The words the typo mending would look at (as Search.correct). */
    private fun unbekannt(): List<String> {
        val known = Words.known
        return woerter.filter { f -> f !in known && known.none { it.startsWith(f) } }
    }

    @Test
    fun enoughWords() = assertTrue(woerter.size > 15_000)

    @Test
    fun commonWordsAreNotMended() {
        val known = Words.known.map { it to 1 }
        val falsch = unbekannt().mapNotNull { f -> Words.closest(f, known)?.let { "$f → $it" } }
        assertEquals(emptyList<String>(), falsch)
    }

    @Test
    fun commonWordsAloneFindNothing() {
        val falsch = unbekannt().mapNotNull { f -> Words.parse(f)?.takeIf { !it.leer }?.let { "$f → ${it.text()}" } }
        assertEquals(emptyList<String>(), falsch)
    }

    @Test
    fun sentencesKeepTheirMeaning() {
        val s = Words.parse("wo krieg ich was zu futtern mit kindern")
        assertTrue(s == null || s.kueche.isEmpty())
        assertEquals(null, Words.parse("nichts mehr offen")?.takeIf { it.kueche.isNotEmpty() })
    }

    @Test
    fun commonWordsAreNotSearchedAsNames() {
        val s = Words.parse("wo krieg ich was zu essen mit kindern")!!
        assertEquals(emptyList<String>(), s.suchworte)
        assertEquals(listOf("krieg", "kindern"), s.ungedeutet)
        // Unless a place is so called: "Kirche" in a name is a real search word.
        assertEquals(listOf("kirche"), Words.parse("cafe kirche", inNamen = { it == "kirche" })!!.suchworte)
        // Words the list of common words lacks stay search words ("xyzabc").
        assertEquals(listOf("xyzabc"), Words.parse("cafe xyzabc")!!.suchworte)
    }

    @Test
    fun realTyposStillMended() {
        val known = Words.known.map { it to 1 }
        assertEquals("italienisch", Words.closest("italiensch", known))
        assertEquals("spaghetti", Kuechen.gericht("spagetti")?.second)
        assertFalse(Words.tippfehler("kindern", "inder"))
        assertFalse(Words.tippfehler("kirche", "kimchi"))
    }
}
