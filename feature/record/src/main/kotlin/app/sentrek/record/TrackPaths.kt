package app.sentrek.record

import app.sentrek.geo.BoundingBox
import app.sentrek.geo.overlay.LabelledLineSource
import app.sentrek.geo.overlay.PathStretch
import app.sentrek.geo.overlay.PathsAlong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The named paths, routes and via ferratas a track or route goes along, in order: from the
 * downloaded areas (routes, via ferratas) and their map (path names). Nothing outside them.
 */
@Singleton
class TrackPaths @Inject constructor(
    private val tracks: TrackRepository,
    private val routes: LabelledLineSource,
    private val names: MapNames,
) {
    /** By track id, with what the track was then (an edited route changes). */
    private val found = HashMap<String, Pair<SavedTrack, List<PathStretch>>>()

    suspend fun of(track: SavedTrack): List<PathStretch> {
        found[track.id]?.takeIf { it.first == track }?.let { return it.second }
        val line = tracks.line(track)
        val points = line.flatten()
        if (points.size < 2) return emptyList()
        val box = BoundingBox(
            points.minOf { it.lat } - MARGIN_DEG, points.minOf { it.lon } - MARGIN_DEG,
            points.maxOf { it.lat } + MARGIN_DEG, points.maxOf { it.lon } + MARGIN_DEG,
        )
        val lines = routes.labelledLines(box) + names.pathLines(box)
        val stretches = withContext(Dispatchers.Default) { PathsAlong.of(line, lines) }
        found[track.id] = track to stretches
        return stretches
    }

    private companion object {
        /** About 100 m around the track: enough for a path drawn a little to the side. */
        const val MARGIN_DEG = 0.001
    }
}
