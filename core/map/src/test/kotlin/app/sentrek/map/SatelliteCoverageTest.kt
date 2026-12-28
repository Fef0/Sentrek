package app.sentrek.map

import app.sentrek.geo.LatLon
import app.sentrek.geo.RegionGrid
import org.junit.Assert.assertEquals
import org.junit.Test

class SatelliteCoverageTest {
    private fun zoom(lat: Double, lon: Double, detail: SatelliteDetail = SatelliteDetail.Medium) =
        SatelliteCoverage.offlineZoom(RegionGrid.cellAt(LatLon(lat, lon)).bbox, detail)

    @Test
    fun `aerial photos all over Italy`() {
        val places = listOf(
            45.74 to 7.32, 46.41 to 11.84, 45.65 to 13.77, 44.1 to 9.7, 42.47 to 13.57, 41.9 to 12.5,
            40.12 to 9.6, 38.16 to 15.95, 40.15 to 18.4, 37.75 to 15.0, 36.8 to 11.95, 42.75 to 10.2,
        )
        for ((lat, lon) in places) assertEquals("$lat, $lon", SatelliteDetail.Medium.zoom, zoom(lat, lon))
    }

    @Test
    fun `the mosaic elsewhere`() {
        for ((lat, lon) in listOf(47.6 to 11.0, 42.2 to 9.1, 45.1 to 15.2, 41.3 to 19.8, 45.9 to 6.2, 39.6 to 2.8, -33.0 to 151.0)) {
            assertEquals("$lat, $lon", SatelliteCoverage.WORLD_MAX_ZOOM, zoom(lat, lon))
        }
    }

    @Test
    fun `the detail chosen counts in Italy only`() {
        for (detail in SatelliteDetail.entries) {
            assertEquals(detail.zoom, zoom(46.41, 11.84, detail))
            assertEquals(SatelliteCoverage.WORLD_MAX_ZOOM, zoom(47.6, 11.0, detail))
            assertEquals(detail, SatelliteDetail.ofZoom(detail.zoom))
        }
    }

    @Test
    fun `a tile knows where it is`() {
        val box = SatelliteCoverage.box(1, 1, 0)
        assertEquals(0.0, box.south, 1e-9)
        assertEquals(85.0511, box.north, 1e-3)
        assertEquals(0.0, box.west, 1e-9)
        assertEquals(180.0, box.east, 1e-9)
    }
}
