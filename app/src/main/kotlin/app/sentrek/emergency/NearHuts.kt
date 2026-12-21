package app.sentrek.emergency

import app.sentrek.geo.BoundingBox
import app.sentrek.geo.Geo
import app.sentrek.geo.LatLon
import app.sentrek.geo.RegionGrid
import app.sentrek.geo.overlay.OverlayPoiSource
import app.sentrek.geo.overlay.OverlayTrails
import app.sentrek.geo.overlay.PoiKind
import app.sentrek.geo.plan.PlanGeometry
import app.sentrek.geo.plan.TrailGraph
import app.sentrek.geo.route.HikingTime
import app.sentrek.geo.route.Route
import app.sentrek.maps.RegionRepository
import app.sentrek.record.ElevationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * A hut or shelter near the user: [walk] is the way there along the paths (null when the paths
 * don't lead there), with its climb and time; [straight] the distance as the crow flies.
 */
data class NearHut(
    val kind: PoiKind,
    val name: String?,
    val position: LatLon,
    val straight: Double,
    val walk: Double?,
    val ascent: Double = 0.0,
    val millis: Long = 0,
)

/**
 * The huts and shelters nearest on foot: the closest ones as the crow flies, each reached
 * along the downloaded areas' paths, the shortest walk first. Offline: the paths and huts are
 * the downloaded ones.
 */
class NearHuts @Inject constructor(
    private val pois: OverlayPoiSource,
    private val regions: RegionRepository,
    private val elevation: ElevationRepository,
) {
    suspend fun around(here: LatLon): List<NearHut> {
        val box = box(here, RADIUS_M)
        val candidates = pois.pois(box)
            .filter { it.kind in KINDS }
            .map { it to Geo.distance(here, it.position) }
            .filter { it.second <= RADIUS_M }
            .sortedBy { it.second }
            .distinctBy { (poi, _) -> poi.name to (poi.position.lat * 2_000).toLong() }
            .take(MAX_HUTS)
        if (candidates.isEmpty()) return emptyList()
        // The paths around: a little past the farthest hut, for a way that goes round.
        val reach = box(here, (candidates.last().second + MARGIN_M).coerceAtMost(RADIUS_M + MARGIN_M))
        val lines = withContext(Dispatchers.IO) {
            RegionGrid.cellsIn(reach).map(regions::trailFile).filter { it.exists() }.flatMap { file ->
                runCatching { file.bufferedReader().use { OverlayTrails.read(it, reach) } }.getOrDefault(emptyList())
            }
        }
        val graph = if (lines.isEmpty()) null else withContext(Dispatchers.Default) { TrailGraph(lines) }
        val huts = candidates.map { (poi, straight) ->
            val path = graph?.let { g -> withContext(Dispatchers.Default) { g.route(here, poi.position, CONNECT_M) } }
            if (path == null) {
                NearHut(poi.kind, poi.name, poi.position, straight, walk = null)
            } else {
                val points = listOf(here) + path + listOf(poi.position)
                val dense = elevation.withElevation(PlanGeometry.densify(points))
                val route = Route(if (dense.all { it.ele != null }) dense else dense.map { it.copy(ele = null) })
                NearHut(
                    poi.kind, poi.name, poi.position, straight,
                    walk = route.length,
                    ascent = route.ascent,
                    millis = HikingTime.millis(route.length, route.ascent, route.descent),
                )
            }
        }
        return huts.sortedWith(compareBy({ it.walk == null }, { it.walk ?: it.straight }))
    }

    private fun box(p: LatLon, m: Double): BoundingBox {
        val dLat = Math.toDegrees(m / Geo.EARTH_RADIUS_M)
        val dLon = dLat / Math.cos(Math.toRadians(p.lat))
        return BoundingBox(p.lat - dLat, p.lon - dLon, p.lat + dLat, p.lon + dLon)
    }

    private companion object {
        val KINDS = setOf(PoiKind.AlpineHut, PoiKind.WildernessHut, PoiKind.Shelter)

        /** Huts this far as the crow flies: a few hours' walk at most. */
        const val RADIUS_M = 6_000.0
        const val MARGIN_M = 1_500.0
        const val MAX_HUTS = 10

        /** The user, or a hut, this far from a path still joins it. */
        const val CONNECT_M = 300.0
    }
}
