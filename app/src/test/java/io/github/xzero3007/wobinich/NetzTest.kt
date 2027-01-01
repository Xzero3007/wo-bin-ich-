package io.github.xzero3007.wobinich

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app goes online by itself only through the emergency switch. */
class NetzTest {
    @Test
    fun switchRunsOut() {
        val jetzt = 1_000_000_000L
        assertFalse(Netz.an(0, jetzt))
        assertTrue(Netz.an(jetzt + 1000, jetzt))
        assertFalse(Netz.an(jetzt - 1, jetzt))
        // A time too far ahead (a clock set back) does not keep it on.
        assertFalse(Netz.an(jetzt + Netz.DAUER_MS + 1, jetzt))
    }

    /** Every connection of the app's own sits behind the guard, in the same function. */
    @Test
    fun everyConnectionIsGuarded() {
        val quellen = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(quellen.size > 10)
        val ungeschuetzt = ArrayList<String>()
        for (f in quellen) {
            val zeilen = f.readLines()
            zeilen.forEachIndexed { i, z ->
                if (!z.contains("openConnection") && !z.contains("Socket(") && !z.contains("HttpClient")) return@forEachIndexed
                // Back to the start of the function: the guard must come before.
                val anfang = (i downTo 0).firstOrNull { zeilen[it].trimStart().let { t -> t.startsWith("fun ") || t.startsWith("private fun ") || t.startsWith("internal fun ") } } ?: 0
                if ((anfang until i).none { zeilen[it].contains("Netz.pruefen(context)") }) ungeschuetzt += "${f.name}:${i + 1}"
            }
        }
        assertEquals(emptyList<String>(), ungeschuetzt)
    }

    @Test
    fun onlyTheKnownHostsAreWritten() {
        val hosts = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { Regex("https?://([a-z0-9.-]+)").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
        // transitous: emergency only; github: the User-Agent and credits; duckduckgo: the browser on a tap; 192.168.1.10: an example in a label.
        assertEquals(setOf("api.transitous.org", "github.com", "transitous.org", "duckduckgo.com", "192.168.1.10"), hosts)
    }
}
