package io.github.xzero3007.wobinich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class RoutingTest {
    @Test
    fun decodesGooglesExample() {
        val pts = Geo.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-9)
        assertEquals(-120.2, pts[0].lon, 1e-9)
        assertEquals(43.252, pts[2].lat, 1e-9)
        assertEquals(-126.453, pts[2].lon, 1e-9)
    }

    @Test
    fun snapsAndMeasuresAlongALine() {
        // About 111 m per 0.001° latitude.
        val line = listOf(Pt(50.0, 7.0), Pt(50.001, 7.0), Pt(50.002, 7.0))
        val snap = Geo.snap(line, Pt(50.0005, 7.0001))!!
        assertEquals(0, snap.segment)
        assertEquals(0.5, snap.t, 0.01)
        assertTrue(snap.off in 5.0..9.0)
        assertEquals(167.0, Geo.along(line, snap, 2), 2.0)
    }

    @Test
    fun readsAValhallaRoute() {
        val raw = """{"trip":{"summary":{"length":1.25,"time":900},"legs":[{"shape":"_p~iF~ps|U_ulLnnqC",
            "maneuvers":[{"type":1,"instruction":"Gehen Sie nach Norden.","verbal_pre_transition_instruction":"Gehen Sie nach Norden.","length":1.2,"begin_shape_index":0},
            {"type":4,"instruction":"Sie haben Ihr Ziel erreicht.","length":0,"begin_shape_index":1}]}]}}"""
        val r = Router.parse(raw, Mode.FOOT)
        assertEquals(1250.0, r.length, 0.01)
        assertEquals(2, r.maneuvers.size)
        assertEquals(1, r.maneuvers[1].begin)
        assertEquals("Sie haben Ihr Ziel erreicht.", r.maneuvers[1].verbalPre)
        assertEquals(2, r.line.size)
    }

    @Test
    fun readsTransitousConnections() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val body = """{"itineraries":[{"duration":1800,"startTime":"2026-11-29T09:05:00Z","endTime":"2026-11-29T09:35:00Z","transfers":0,
            "legs":[{"mode":"WALK","startTime":"2026-11-29T09:05:00Z","endTime":"2026-11-29T09:10:00Z","distance":320,
              "from":{"name":"Start","lat":50.9,"lon":6.9},"to":{"name":"Neumarkt","lat":50.93,"lon":6.94},
              "legGeometry":{"points":"_p~iF~ps|U","precision":5,"length":1}},
             {"mode":"TRAM","displayName":"1","headsign":"Weiden West","startTime":"2026-11-29T09:12:00Z","scheduledStartTime":"2026-11-29T09:10:00Z",
              "endTime":"2026-11-29T09:35:00Z","from":{"name":"Neumarkt","lat":50.93,"lon":6.94,"track":"2"},"to":{"name":"Weiden","lat":50.94,"lon":6.83},
              "legGeometry":{"points":"_p~iF~ps|U_ulLnnqC","precision":5,"length":2}}]}]}"""
        val list = Transit.parse(body)
        assertEquals(1, list.size)
        val t = list[0]
        assertEquals("10:05", t.start)
        assertEquals(2, t.legs.size)
        assertTrue(t.legs[0].walk)
        assertEquals("1", t.legs[1].line)
        assertEquals("10:12", t.legs[1].start)
        assertEquals("10:10", t.legs[1].plannedStart)
        assertEquals("2", t.legs[1].track)
        assertEquals(2, t.legs[1].shape.size)
    }

    @Test
    fun readsDepartures() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val body = """{"stopTimes":[{"mode":"TRAM","displayName":"12","headsign":"Zollstock",
            "place":{"name":"Hansaring","lat":50.95,"lon":6.95,"departure":"2026-11-29T09:06:00Z","scheduledDeparture":"2026-11-29T09:04:00Z","track":"2"}}],
            "place":{"name":"Hansaring","lat":50.95,"lon":6.95},"previousPageCursor":"","nextPageCursor":""}"""
        val list = Transit.parseDepartures(body, java.time.Instant.parse("2026-11-29T09:00:00Z"))
        assertEquals(1, list.size)
        assertEquals("12", list[0].line)
        assertEquals("10:06", list[0].time)
        assertEquals(6L, list[0].minutes)
        assertEquals(2, list[0].delay)
        assertEquals("2", list[0].track)
    }

    @Test
    fun joinsTransferPoints() {
        val raw = listOf(
            Stop("Hansaring", listOf("sbahn"), listOf("S11"), 50.9480, 6.9440),
            Stop("Hansaring", listOf("ubahn"), listOf("12", "15"), 50.9483, 6.9447),
            Stop("Hansaring", listOf("bus"), emptyList(), 50.9700, 6.9900),
        )
        val joined = MapLayers.join(raw).sortedBy { it.lat }
        assertEquals(2, joined.size)
        assertEquals(listOf("sbahn", "ubahn"), joined[0].kinds)
        assertEquals(1, joined[0].rank)
        assertEquals(3, joined[1].rank)
        assertEquals("stop:sbahn+ubahn", joined[0].badge)
    }

    @Test
    fun readsTheMapBoundsFromAPmtilesHeader() {
        val head = ByteArray(127)
        "PMTiles".toByteArray().copyInto(head)
        head[7] = 3
        val b = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putInt(102, 61_000_000) // west 6.1
        b.putInt(106, 506_000_000) // south 50.6
        b.putInt(110, 75_000_000) // east 7.5
        b.putInt(114, 513_000_000) // north 51.3
        val r = Regions.parseHeader("koeln", head)!!
        assertEquals(50.6, r.south, 1e-9)
        assertEquals(7.5, r.east, 1e-9)
        assertTrue(r.contains(50.94, 6.96))
        assertTrue(!r.contains(52.52, 13.40))
        assertEquals(null, Regions.parseHeader("x", ByteArray(127)))
    }

    @Test
    fun aReportHasOnlyTheTickedFacts() {
        val r = Report(
            "1", 0L, "Haltestelle zeigt nichts\nzweite Zeile", listOf("bild-1.jpg"),
            mapOf("app" to "Version 0.1.1", "map" to "Paket Köln", "position" to "50.9, 6.9"),
            setOf("position"),
        )
        val text = Reports.text(r)
        assertEquals("Haltestelle zeigt nichts", r.title)
        assertTrue("App und Handy: Version 0.1.1" in text)
        assertTrue("Kartenausschnitt und Paket: Paket Köln" in text)
        assertTrue("50.9" !in text)
        assertTrue("Bilder: bild-1.jpg" in text)
    }

    @Test
    fun theSearchMaskFindsDistrictsAndCategories() {
        val berlin = City("Berlin", 52.517, 13.389)
        val rows = listOf(
            "city" to berlin,
            "city" to City("Potsdam", 52.400, 13.059),
            "suburb" to City("Kreuzberg", 52.497, 13.411),
            "suburb" to City("Neukölln", 52.481, 13.435),
            "suburb" to City("Babelsberg", 52.391, 13.093), // Potsdam's
            "quarter" to City("Wrangelkiez", 52.498, 13.432),
        )
        val d = Search.districtsOf(berlin, rows)
        assertEquals(listOf("Kreuzberg", "Neukölln"), d.map { it.name })
        assertTrue(d.all { it.radius in 800.0..3000.0 })
        val kreuzberg = Area.district(berlin, d[0])
        assertEquals("Berlin › Kreuzberg", kreuzberg.label)
        assertTrue(kreuzberg.holds(52.499, 13.405))
        assertFalse(kreuzberg.holds(52.540, 13.300))
        assertTrue(Search.categoryFor("Fitness").containsAll(listOf("gym", "sport", "swimming")))
        assertEquals(listOf("pharmacy"), Search.categoryFor("apoth"))
        assertTrue(Search.categoryFor("Hannover").isEmpty())
        val view = Area.view(listOf(51.50, 7.40, 51.53, 7.50), null)
        assertTrue(view.holds(51.51, 7.45))
        assertFalse(view.holds(51.60, 7.45))
    }
}
