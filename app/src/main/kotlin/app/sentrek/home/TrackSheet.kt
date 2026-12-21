package app.sentrek.home

import app.sentrek.ui.SectionList
import app.sentrek.ui.sectionFlags
import app.sentrek.geo.plan.SectionTotals
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.sentrek.R
import app.sentrek.geo.LatLon
import app.sentrek.geo.route.HikingTime
import app.sentrek.geo.overlay.PathStretch
import app.sentrek.geo.overlay.PathsAlong
import app.sentrek.geo.route.ProfileMath
import app.sentrek.record.ColorSwatch
import app.sentrek.record.SavedTrack
import app.sentrek.record.TrackNote
import app.sentrek.feature.record.R as RecordR
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import app.sentrek.record.TrackColorDialog
import app.sentrek.record.WeatherResult
import app.sentrek.record.WeatherSection
import app.sentrek.ui.ElevationProfile
import app.sentrek.ui.Format
import app.sentrek.ui.TouchTarget

/** A shown track, long-pressed on the map: follow it, change its colour, or take it off the map. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSheet(
    track: SavedTrack,
    isFollowed: Boolean,
    onFollow: () -> Unit,
    onStopFollowing: () -> Unit,
    /** Walk the followed route the other way. */
    onReverse: () -> Unit,
    onColor: (Int) -> Unit,
    onHide: () -> Unit,
    /** Null for recorded tracks, which can't be edited. */
    onEdit: (() -> Unit)?,
    /** Name, note and photos. */
    onDetails: () -> Unit,
    onDismiss: () -> Unit,
    /** Elevation profile of the track (see TrackRepository.profile). */
    loadProfile: suspend (SavedTrack) -> List<Pair<Double, Double>>,
    /** The forecast at the track's highest point. */
    loadWeather: suspend () -> WeatherResult,
    /** Each section's totals, for a route cut into sections in the planner. */
    loadSections: suspend (SavedTrack) -> List<SectionTotals> = { emptyList() },
    /** The track's line, to find the spot picked on the profile. */
    loadLine: suspend (SavedTrack) -> List<List<LatLon>> = { emptyList() },
    /** The spot under the finger on the profile, for the map; null when the finger's gone. */
    onProfilePick: (LatLon?) -> Unit = {},
    /** The named paths and routes the track goes along, in order. */
    loadPaths: suspend (SavedTrack) -> List<PathStretch> = { emptyList() },
    /** One of them picked: its name, length and line, to show on the map. */
    onShowStretch: (PathStretch, List<LatLon>) -> Unit = { _, _ -> },
) {
    var choosingColor by remember { mutableStateOf(false) }
    val profile by produceState(emptyList<Pair<Double, Double>>(), track.id) { value = loadProfile(track) }
    val sections by produceState(emptyList<SectionTotals>(), track) { value = loadSections(track) }
    val line by produceState(emptyList<List<LatLon>>(), track.id) { value = loadLine(track) }
    val paths by produceState(emptyList<PathStretch>(), track) { value = loadPaths(track) }
    val wide = Modifier.fillMaxWidth().heightIn(min = TouchTarget)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TouchTarget)
                    .clickable(onClickLabel = stringResource(RecordR.string.tracks_details), onClick = onDetails),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ColorSwatch(track.color, selected = false, size = TouchTarget * 0.6f, onClick = { choosingColor = true })
                Text(track.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Edit, contentDescription = stringResource(RecordR.string.tracks_details))
            }
            val time = if (track.duration > 0) {
                Format.duration(track.duration)
            } else {
                Format.estimate(HikingTime.millis(track.distance, track.ascent, track.descent))
            }
            Text(
                "${Format.distance(track.distance)} · $time · ↑ ${Format.elevation(track.ascent)} ↓ ${Format.elevation(track.descent)}",
                style = MaterialTheme.typography.bodyLarge,
            )
            ElevationProfile(
                profile,
                Modifier.fillMaxWidth().height(72.dp),
                flags = sectionFlags(sections, profile),
                onPick = { d -> onProfilePick(d?.let { ProfileMath.pointAt(line, it) }) },
            )
            if (sections.isNotEmpty()) SectionList(sections)
            if (paths.isNotEmpty()) PathList(paths) { onShowStretch(it, PathsAlong.cut(line, it.from, it.to)) }
            TrackNote(track.note, track.photos, expanded = true, onExpand = null, photoSize = TouchTarget * 1.5f)
            WeatherSection(loadWeather, highest = true)
            if (isFollowed) {
                Button(onClick = onStopFollowing, modifier = wide) { Text(stringResource(R.string.track_stop_following)) }
                OutlinedButton(onClick = onReverse, modifier = wide) { Text(stringResource(R.string.track_reverse)) }
            } else {
                Button(onClick = onFollow, modifier = wide) { Text(stringResource(R.string.track_follow)) }
            }
            onEdit?.let { OutlinedButton(onClick = it, modifier = wide) { Text(stringResource(R.string.track_edit)) } }
            OutlinedButton(onClick = { choosingColor = true }, modifier = wide) { Text(stringResource(R.string.track_color)) }
            OutlinedButton(onClick = onHide, modifier = wide) { Text(stringResource(R.string.track_hide)) }
        }
    }
    if (choosingColor) {
        TrackColorDialog(
            current = track.color,
            onPick = { onColor(it); choosingColor = false },
            onDismiss = { choosingColor = false },
        )
    }
}

/** The named paths and routes along the track, in order; a tap shows one on the map. */
@Composable
private fun PathList(paths: List<PathStretch>, onPick: (PathStretch) -> Unit) {
    Column {
        Text(stringResource(R.string.track_paths), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        for (path in paths) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TouchTarget)
                    .clickable(onClickLabel = stringResource(R.string.track_paths_show)) { onPick(path) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(path.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    if (path.routes.isNotEmpty()) {
                        Text(
                            path.routes.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(Format.distance(path.length), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
