package app.sentrek.geo.overlay

import app.sentrek.geo.BoundingBox
import app.sentrek.geo.Geo
import app.sentrek.geo.LatLon
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * A line with a name the user would know: a named path (from the map), a waymarked route (its
 * name or number) or a via ferrata. Lines with the same [key] are the same way.
 */
data class LabelledLine(val label: String, val kind: Kind, val points: List<LatLon>, val key: String = kind.name + "|" + label) {
    enum class Kind { Path, Route, Ferrata }
}

/** Where to find [LabelledLine]s: the downloaded areas' routes and via ferratas. */
fun interface LabelledLineSource {
    suspend fun labelledLines(box: BoundingBox): List<LabelledLine>
}

/**
 * A stretch of a track along one path: [name] is the path's (or, on an unnamed path, the first
 * route's), [routes] the waymarked routes on it. [from] and [to] are metres along the track,
 * measured as its profile is (no distance across gaps between segments).
 */
data class PathStretch(val name: String, val routes: List<String>, val from: Double, val to: Double) {
    val length: Double get() = to - from
}

object PathsAlong {
    /** How often along the track the paths under it are looked at. */
    const val STEP_M = 20.0

    /** A path this close to the track is the one it follows (GPS wanders, maps are drawn by hand). */
    const val NEAR_M = 15.0

    /** Shorter stretches are crossings and wobbles, not paths walked: they go to their neighbours. */
    const val MIN_STRETCH_M = 60.0

    private const val CELL_M = 50.0

    /**
     * The named paths and routes [segments] goes along, in order. Parts on unnamed paths, or
     * off any path, are left out.
     */
    fun of(segments: List<List<LatLon>>, lines: List<LabelledLine>): List<PathStretch> {
        val first = segments.firstOrNull { it.isNotEmpty() }?.first() ?: return emptyList()
        val kx = Geo.EARTH_RADIUS_M * Math.toRadians(1.0) * cos(Math.toRadians(first.lat))
        val ky = Geo.EARTH_RADIUS_M * Math.toRadians(1.0)
        fun x(p: LatLon) = (p.lon - first.lon) * kx
        fun y(p: LatLon) = (p.lat - first.lat) * ky

        // Every piece of every line, in a grid of cells, for the pieces near a point.
        class Piece(val line: Int, val ax: Double, val ay: Double, val bx: Double, val by: Double)
        val grid = HashMap<Long, MutableList<Piece>>()
        fun cell(cx: Int, cy: Int) = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
        lines.forEachIndexed { index, line ->
            for (i in 1 until line.points.size) {
                val piece = Piece(index, x(line.points[i - 1]), y(line.points[i - 1]), x(line.points[i]), y(line.points[i]))
                // The cells along the piece, as wide as "near": a long straight piece isn't a big box.
                val cells = HashSet<Long>()
                val steps = (hypot(piece.bx - piece.ax, piece.by - piece.ay) / (CELL_M / 2)).toInt() + 1
                for (k in 0..steps) {
                    val sx = piece.ax + (piece.bx - piece.ax) * k / steps
                    val sy = piece.ay + (piece.by - piece.ay) * k / steps
                    for (cx in floor((sx - NEAR_M) / CELL_M).toInt()..floor((sx + NEAR_M) / CELL_M).toInt()) {
                        for (cy in floor((sy - NEAR_M) / CELL_M).toInt()..floor((sy + NEAR_M) / CELL_M).toInt()) cells += cell(cx, cy)
                    }
                }
                for (c in cells) grid.getOrPut(c) { ArrayList(2) } += piece
            }
        }

        data class Key(val name: String?, val routes: List<String>)
        class Run(var key: Key?, val from: Double, var to: Double)
        val runs = ArrayList<Run>()
        fun look(p: LatLon, along: Double) {
            val px = x(p)
            val py = y(p)
            val near = grid[cell(floor(px / CELL_M).toInt(), floor(py / CELL_M).toInt())].orEmpty()
            var path: String? = null
            var pathDistance = Double.MAX_VALUE
            var ferrata = false
            val routes = LinkedHashMap<String, String>()
            for (piece in near) {
                val d = distance(px, py, piece.ax, piece.ay, piece.bx, piece.by)
                if (d > NEAR_M) continue
                val line = lines[piece.line]
                when (line.kind) {
                    LabelledLine.Kind.Route -> routes.putIfAbsent(line.key, line.label)
                    LabelledLine.Kind.Ferrata -> if (!ferrata || d < pathDistance) {
                        ferrata = true; path = line.label; pathDistance = d
                    }
                    LabelledLine.Kind.Path -> if (!ferrata && d < pathDistance) {
                        path = line.label; pathDistance = d
                    }
                }
            }
            val key = if (path == null && routes.isEmpty()) null else Key(path, routes.values.sorted())
            val last = runs.lastOrNull()
            if (last != null && last.key == key) last.to = along else runs += Run(key, last?.to ?: along, along)
        }

        var along = 0.0
        for (segment in segments) {
            if (segment.isEmpty()) continue
            look(segment[0], along)
            var nextAt = along + STEP_M
            for (i in 1 until segment.size) {
                val a = segment[i - 1]
                val b = segment[i]
                val step = Geo.distance(a, b)
                while (step > 0 && nextAt <= along + step) {
                    val f = (nextAt - along) / step
                    look(LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f), nextAt)
                    nextAt += STEP_M
                }
                along += step
            }
            look(segment.last(), along)
        }

        // Wobbles and crossings out; what's around them joins up again.
        val kept = runs.filter { it.to - it.from >= MIN_STRETCH_M }.ifEmpty { runs.filter { it.key != null } }
        val joined = ArrayList<Run>()
        for (run in kept) {
            val last = joined.lastOrNull()
            if (last != null && last.key == run.key) last.to = run.to else joined += Run(run.key, run.from, run.to)
        }
        return joined.mapNotNull { run ->
            val key = run.key ?: return@mapNotNull null
            val name = key.name ?: key.routes.first()
            PathStretch(name, if (key.name == null) key.routes.drop(1) else key.routes, run.from, run.to)
        }
    }

    /** The part of [segments] from [from] to [to] metres along, as measured by [of]. */
    fun cut(segments: List<List<LatLon>>, from: Double, to: Double): List<LatLon> {
        val out = ArrayList<LatLon>()
        var along = 0.0
        for (segment in segments) {
            for (i in segment.indices) {
                if (i > 0) along += Geo.distance(segment[i - 1], segment[i])
                if (along in from..to) out += segment[i]
            }
        }
        return out
    }

    /**
     * The waymarked routes and via ferratas of one overlay file ([OverpassOverlay]) that reach
     * into [box], with their lines. Streamed: the files are several megabytes.
     */
    fun readOverlay(input: Reader, box: BoundingBox): List<LabelledLine> {
        val out = ArrayList<LabelledLine>()
        JsonReader(input).use { json ->
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != "features") { json.skipValue(); continue }
                json.beginArray()
                while (json.hasNext()) readFeature(json)?.takeIf { line -> line.points.any { it in box } }?.let(out::add)
                json.endArray()
            }
            json.endObject()
        }
        return out
    }

    private fun readFeature(json: JsonReader): LabelledLine? {
        var name: String? = null
        var ref: String? = null
        var route: String? = null
        var ferrata = false
        var network = false
        var points: List<LatLon>? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "properties" -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        val key = json.nextName()
                        if (json.peek() != JsonToken.STRING && json.peek() != JsonToken.NUMBER) { json.skipValue(); continue }
                        val value = json.nextString()
                        when (key) {
                            "n" -> name = value
                            "ref" -> ref = value
                            "rid" -> route = value
                            "f" -> ferrata = true
                            OverpassOverlay.NETWORK -> network = true
                        }
                    }
                    json.endObject()
                }
                "geometry" -> points = readLine(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
        val line = points?.takeIf { it.size >= 2 } ?: return null
        return when {
            ferrata -> name?.let(NamedLines::clean)?.takeIf { it.isNotEmpty() }?.let { LabelledLine(it, LabelledLine.Kind.Ferrata, line) }
            network -> {
                val label = name?.let(NamedLines::clean)?.takeIf { it.isNotEmpty() }
                    ?: ref?.let(NamedLines::clean)?.takeIf { it.isNotEmpty() }
                    ?: return null
                LabelledLine(label, LabelledLine.Kind.Route, line, key = route?.let { "route|$it" } ?: "route|$label")
            }
            else -> null
        }
    }

    /** A LineString's points; null for anything else. */
    private fun readLine(json: JsonReader): List<LatLon>? {
        var type: String? = null
        var points: List<LatLon>? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "type" -> type = json.nextString()
                "coordinates" -> if (type == "LineString") {
                    val list = ArrayList<LatLon>()
                    json.beginArray()
                    while (json.hasNext()) {
                        json.beginArray()
                        val lon = json.nextDouble()
                        val lat = json.nextDouble()
                        while (json.peek() != JsonToken.END_ARRAY) json.skipValue()
                        json.endArray()
                        runCatching { LatLon(lat, lon) }.getOrNull()?.let(list::add)
                    }
                    json.endArray()
                    points = list
                } else {
                    json.skipValue()
                }
                else -> json.skipValue()
            }
        }
        json.endObject()
        return points
    }

    private operator fun BoundingBox.contains(p: LatLon) = p.lat in south..north && p.lon in west..east

    private fun distance(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val len = dx * dx + dy * dy
        val t = if (len > 0) (((px - ax) * dx + (py - ay) * dy) / len).coerceIn(0.0, 1.0) else 0.0
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
