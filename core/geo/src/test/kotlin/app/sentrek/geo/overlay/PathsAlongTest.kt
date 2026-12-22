package app.sentrek.geo.overlay

import app.sentrek.geo.BoundingBox
import app.sentrek.geo.Geo
import app.sentrek.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Test

class PathsAlongTest {
    private val start = LatLon(46.0, 11.0)
    private fun east(m: Double, north: Double = 0.0) = Geo.destination(Geo.destination(start, 90.0, m), 0.0, north)
    private fun line(from: Double, to: Double, north: Double = 0.0) = listOf(east(from, north), east(to, north))

    @Test
    fun `lists the named paths and routes in order, leaving unnamed parts out`() {
        val track = listOf((0..30).map { east(it * 100.0, 3.0) })
        val lines = listOf(
            LabelledLine("Sentiero del Bosco", LabelledLine.Kind.Path, line(0.0, 1000.0)),
            LabelledLine("701", LabelledLine.Kind.Route, line(0.0, 1000.0)),
            LabelledLine("E1", LabelledLine.Kind.Route, line(0.0, 1000.0)),
            // 1000 to 2000: an unnamed path.
            LabelledLine("Sentiero Italia", LabelledLine.Kind.Route, line(2000.0, 3000.0)),
        )
        val stretches = PathsAlong.of(track, lines)
        assertEquals(2, stretches.size)
        assertEquals("Sentiero del Bosco", stretches[0].name)
        assertEquals(listOf("701", "E1"), stretches[0].routes)
        assertEquals(1000.0, stretches[0].length, 25.0)
        assertEquals("Sentiero Italia", stretches[1].name)
        assertEquals(emptyList<String>(), stretches[1].routes)
        assertEquals(2000.0, stretches[1].from, 25.0)
    }

    @Test
    fun `a path crossed on the way isn't one walked`() {
        val track = listOf((0..20).map { east(it * 100.0) })
        val crossing = listOf(Geo.destination(east(1000.0), 0.0, 200.0), Geo.destination(east(1000.0), 180.0, 200.0))
        val lines = listOf(
            LabelledLine("Sentiero Alto", LabelledLine.Kind.Path, line(0.0, 2000.0)),
            LabelledLine("Sentiero Basso", LabelledLine.Kind.Path, crossing),
        )
        val stretches = PathsAlong.of(track, lines)
        assertEquals(1, stretches.size)
        assertEquals(2000.0, stretches[0].length, 1.0)
    }

    @Test
    fun `a path far from the track is not on it`() {
        val track = listOf((0..10).map { east(it * 100.0) })
        assertEquals(emptyList<PathStretch>(), PathsAlong.of(track, listOf(LabelledLine("Lontano", LabelledLine.Kind.Path, line(0.0, 1000.0, 60.0)))))
    }

    @Test
    fun `reads routes and via ferratas from an overlay file`() {
        val input = """{"type":"FeatureCollection","features":[
            {"type":"Feature","properties":{"v":0,"f":3,"n":"Ferrata  Merlone","id":"way/1"},"geometry":{"type":"LineString","coordinates":[[12.0,46.0],[12.01,46.01]]}},
            {"type":"Feature","properties":{"route_1_network":"lwn","w":1,"rid":7,"ref":"AV1"},"geometry":{"type":"LineString","coordinates":[[12.0,46.0],[12.1,46.1]]}},
            {"type":"Feature","properties":{"v":0,"id":"way/3"},"geometry":{"type":"LineString","coordinates":[[12.0,46.0],[12.1,46.1]]}},
            {"type":"Feature","properties":{"route_1_network":"lwn","rid":8,"n":"Far"},"geometry":{"type":"LineString","coordinates":[[13.0,47.0],[13.1,47.1]]}}
        ]}"""
        val lines = PathsAlong.readOverlay(input.reader(), BoundingBox(45.9, 11.9, 46.2, 12.2))
        assertEquals(listOf("Ferrata Merlone" to LabelledLine.Kind.Ferrata, "AV1" to LabelledLine.Kind.Route), lines.map { it.label to it.kind })
        assertEquals("route|7", lines[1].key)
    }
}

class OverpassChangesTest {
    @Test
    fun `asks for the changes since a date and reads the count`() {
        val query = OverpassChanges.query(MapKind.Hiking, BoundingBox(46.0, 11.0, 46.5, 11.5), 0)
        org.junit.Assert.assertTrue(query.contains("(newer:\"1970-01-01T00:00:00Z\")"))
        org.junit.Assert.assertTrue(query.endsWith("out count;"))
        val answer = """{"elements":[{"type":"count","id":0,"tags":{"nodes":"3","ways":"1","relations":"0","total":"4"}}]}"""
        assertEquals(4L, OverpassChanges.count(answer))
        assertEquals(0L, OverpassChanges.count("""{"elements":[{"type":"count","tags":{"total":"0"}}]}"""))
        assertEquals(null, OverpassChanges.count("""{"remark":"runtime error"}"""))
    }
}
