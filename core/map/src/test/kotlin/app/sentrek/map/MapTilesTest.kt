package app.sentrek.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapTilesTest {
    private val served =
        """{"tilejson":"3.0.0","tiles":["https://tiles.openfreemap.org/planet/20261220_080001_pt/{z}/{x}/{y}.pbf"],"maxzoom":14}"""

    @Test
    fun `the served address is read, and the fixed one put in its place`() {
        assertEquals("https://tiles.openfreemap.org/planet/20261220_080001_pt/{z}/{x}/{y}.pbf", MapTiles.addressIn(served))
        assertEquals("""{"tilejson":"3.0.0","tiles":["${MapTiles.ADDRESS}"],"maxzoom":14}""", MapTiles.withFixedAddress(served))
    }

    @Test
    fun `other ways of writing it`() {
        val own = """{ "tiles" : [ "https:\/\/maps.example.org\/v3\/{z}\/{x}\/{y}.pbf", "https://b.example.org/{z}/{x}/{y}.pbf" ], "minzoom": 0 }"""
        assertEquals("https://maps.example.org/v3/{z}/{x}/{y}.pbf", MapTiles.addressIn(own))
        assertEquals("""{ "tiles":["${MapTiles.ADDRESS}"], "minzoom": 0 }""", MapTiles.withFixedAddress(own))
        assertNull(MapTiles.addressIn("""{"tilejson":"3.0.0"}"""))
    }

    @Test
    fun `a tile on the version served`() {
        assertEquals(
            "https://tiles.openfreemap.org/planet/20261220_080001_pt/12/2182/1450.pbf",
            MapTiles.url(MapTiles.addressIn(served)!!, 12, 2182, 1450),
        )
    }

    @Test
    fun `photos from the user's server, in either way of giving its address`() {
        assertEquals(
            "https://a.example.org/12/2182/1450.png?key=k",
            SatelliteTiles.customUrl("https://a.example.org/{z}/{x}/{y}.png?key=k", 12, 2182, 1450),
        )
        assertEquals("https://a.example.org/s2/12/1450/2182.jpg", SatelliteTiles.customUrl("https://a.example.org/s2/", 12, 2182, 1450))
    }
}
