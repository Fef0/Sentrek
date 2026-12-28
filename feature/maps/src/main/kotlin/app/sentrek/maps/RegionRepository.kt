package app.sentrek.maps

import app.sentrek.geo.overlay.LabelledLine
import app.sentrek.geo.overlay.LabelledLineSource
import app.sentrek.geo.overlay.OverlayLineSource
import app.sentrek.geo.overlay.PathsAlong
import app.sentrek.geo.overlay.OverlayLines
import app.sentrek.geo.LatLon
import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.sentrek.geo.BoundingBox
import app.sentrek.geo.DownloadSize
import app.sentrek.geo.RegionCell
import app.sentrek.geo.RegionGrid
import app.sentrek.geo.overlay.MapKind
import app.sentrek.geo.overlay.OverlayPoi
import app.sentrek.geo.overlay.NamedLine
import app.sentrek.geo.overlay.NamedLineSource
import app.sentrek.geo.overlay.NamedLines
import app.sentrek.geo.overlay.OverlayPoiSource
import app.sentrek.geo.overlay.OverlayPois
import app.sentrek.map.MapEngine
import app.sentrek.map.MapSatellite
import app.sentrek.map.MapStyle
import app.sentrek.map.MapTiles
import app.sentrek.map.SatelliteCoverage
import app.sentrek.map.SatelliteDetail
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

sealed interface MapDownload {
    data object Queued : MapDownload
    /** [bytes] downloaded so far. */
    data class Downloading(val fraction: Float, val bytes: Long = 0) : MapDownload
    data class Ready(val bytes: Long) : MapDownload
}

/**
 * The trail details of an area (difficulty, huts, springs…), fetched one area at a time:
 * [Waiting] for another area's turn, [Downloading] now, [Retrying] after a busy server.
 */
enum class TrailsDownload {
    Missing, Waiting, Downloading, Retrying, Ready, Failed;

    val inProgress: Boolean get() = this == Waiting || this == Downloading || this == Retrying
}

/**
 * [updatedAt]: when the map was last downloaded (epoch ms), once it's there.
 * [failedUpdates]: updates in a row that didn't make it (map or trails), until one does.
 * [extras]: the other maps asked for in this area ([MapKind.extras]), and their details.
 * [satellite]: its satellite photos, null when not asked for; [satelliteFraction] of them are in.
 * [satelliteDetail]: how sharp, where there is a choice (Italy).
 */
data class RegionState(
    val cell: RegionCell,
    val map: MapDownload,
    val trails: TrailsDownload,
    val updatedAt: Long? = null,
    val failedUpdates: Int = 0,
    val extras: Map<MapKind, TrailsDownload> = emptyMap(),
    val satellite: TrailsDownload? = null,
    val satelliteDetail: SatelliteDetail? = null,
    val satelliteFraction: Float = 0f,
    val satelliteBytes: Long = 0,
) {
    /** The hiking details, then each extra map's. */
    val details: List<TrailsDownload> get() = listOf(trails) + extras.values

    /** The map and its details are on the phone; the photos may still be missing. */
    val mapComplete: Boolean get() = map is MapDownload.Ready && details.all { it == TrailsDownload.Ready }

    /** The photos of [detail] aren't the ones this area has, or is getting. */
    fun photosDiffer(detail: SatelliteDetail?): Boolean =
        if (satellite == null || detail == null) (satellite == null) != (detail == null) else satelliteDetail != null && satelliteDetail != detail

    /** Getting the photos of [detail] means a download: none here yet, or less sharp ones. */
    fun photosToDownload(detail: SatelliteDetail?): Boolean =
        detail != null && (satellite == null || satelliteDetail.let { it != null && it < detail })

    /** Everything asked for is on the phone. */
    val complete: Boolean get() = mapComplete && (satellite == null || satellite == TrailsDownload.Ready)

    /** What the area takes on the phone, photos included. */
    val bytes: Long get() = ((map as? MapDownload.Ready)?.bytes ?: 0L) + satelliteBytes

    /** Worth telling the user: the area keeps its old map, but may need a better connection. */
    val updateFailing: Boolean get() = failedUpdates >= FAILURES_TO_WARN

    /** Paths, huts and springs change: worth downloading again after [after] ms. */
    fun isOld(now: Long, after: Long = OLD_AFTER_MS): Boolean =
        map is MapDownload.Ready && updatedAt != null && now - updatedAt > after

    companion object {
        /** When the user is reminded. */
        const val OLD_AFTER_MS = 180L * 24 * 60 * 60 * 1000

        /** When automatic updates download an area again: OpenFreeMap and Overpass are shared. */
        const val AUTO_UPDATE_AFTER_MS = 30L * 24 * 60 * 60 * 1000

        const val FAILURES_TO_WARN = 3
    }
}

/**
 * Downloaded map areas. Each grid cell is one MapLibre offline region (vector tiles z0–14,
 * terrain z0–12, fonts) plus one trail-difficulty overlay file.
 *
 * Map regions download one at a time: OpenFreeMap's terms cap each download at 3,000 tiles
 * and 4 parallel requests. Trail overlays are also fetched one at a time (Overpass policy).
 * Satellite photos, where asked for, are a second small region per cell, so they can be added
 * and taken away without touching the map; these too download one at a time.
 * All MapLibre calls happen on the main thread, as the SDK requires.
 */
@Singleton
class RegionRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trailSource: TrailOverlaySource,
    private val connectivity: Connectivity,
) : OverlayPoiSource, OverlayLineSource, NamedLineSource, LabelledLineSource {
    /** Not before [MapEngine.ready]: it opens the stored maps. */
    private val offline by lazy { OfflineManager.getInstance(context) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val trailsDir = File(context.filesDir, "trails").apply {
        mkdirs()
        // Older formats are refetched: restore() treats a missing file as "to download".
        listFiles { f -> !f.name.endsWith(OVERLAY_SUFFIX) && !f.name.endsWith(EXTRA_SUFFIX) }?.forEach { it.delete() }
    }
    private val trailsLock = Mutex()

    /** One file per downloaded area, holding when its map was downloaded. */
    private val datesDir = File(context.filesDir, "regions").apply { mkdirs() }

    /** Areas being updated in this session whose outcome isn't counted yet. */
    private val updating = HashSet<RegionCell>()

    /** Areas in [queue], or [active], for an update of the map they have rather than a first download. */
    private val refreshing = HashSet<RegionCell>()
    private val areaUpdate = AreaUpdate(context, connectivity)
    private var refreshJob: Job? = null

    private val regions = HashMap<RegionCell, OfflineRegion>()
    private val queue = ArrayDeque<RegionCell>()
    private var active: RegionCell? = null

    /** The same, for the satellite photos. */
    private val satelliteRegions = HashMap<RegionCell, OfflineRegion>()

    /** The photos an area had, kept until those of another detail ([satelliteRegions]) are all in. */
    private val satelliteBefore = HashMap<RegionCell, OfflineRegion>()
    private val satelliteQueue = ArrayDeque<RegionCell>()
    private var satelliteActive: RegionCell? = null
    private var satelliteWatchdog: Job? = null

    private val _state = MutableStateFlow<Map<RegionCell, RegionState>>(emptyMap())
    val state: StateFlow<Map<RegionCell, RegionState>> = _state.asStateFlow()

    /**
     * The downloaded areas are known: MapLibre lists them a moment after the app starts, while
     * the map is already drawing. Until then no area can be said to be missing.
     */
    private val _listed = MutableStateFlow(false)
    val listed: StateFlow<Boolean> = _listed.asStateFlow()

    /**
     * The areas downloading together: each one pending joins, and the lot is over once none
     * is. An area only being checked at startup doesn't join: it isn't being downloaded.
     */
    private val batch = LinkedHashSet<RegionCell>()
    private val checking = HashSet<RegionCell>()

    private val _status = MutableStateFlow<DownloadStatus?>(null)
    /** What is downloading now, for every screen and the notification; null when nothing is. */
    val status: StateFlow<DownloadStatus?> = _status.asStateFlow()

    private val _outcome = MutableStateFlow<Pair<Long, DownloadOutcome>?>(null)
    /** How the last batch ended, and when: shown for a moment on the map. Null before any. */
    val outcome: StateFlow<Pair<Long, DownloadOutcome>?> = _outcome.asStateFlow()

    // Before init: its collector runs at once (Main.immediate) and reads these.
    /** Areas of this batch that couldn't get everything asked for: removed, or left as they were. */
    private val failedInBatch = HashSet<RegionCell>()

    /** True while [stop] runs: its steps aren't a batch ending. */
    private var stopping = false

    /** Trail details (or pistes, cycle routes) being fetched or waiting their turn, by area. */
    private val detailJobs = HashMap<Pair<RegionCell, MapKind>, Job>()

    /** The map each area had before its update: what it goes back to if the update is stopped. */
    private val bytesBefore = HashMap<RegionCell, Long>()

    private var watchdog: Job? = null

    init {
        scope.launch {
            combine(_state, connectivity.online) { all, online -> all to online }.collect { (all, online) -> refresh(all, online) }
        }
        // Back online: what failed for the connection is tried again by itself, and the map
        // being downloaded is nudged (MapLibre can take long to notice the network is back).
        scope.launch {
            connectivity.online.drop(1).filter { it }.collect {
                val failed = _state.value.values.filter { TrailsDownload.Failed in it.details || it.satellite == TrailsDownload.Failed }.map(RegionState::cell)
                if (failed.isNotEmpty()) retryTrails(failed)
                active?.takeIf { it !in refreshing }?.let { regions[it] }?.let(::restart)
                satelliteActive?.let { satelliteRegions[it] }?.let(::restart)
                if (_state.value.values.any { it.isPending }) ensureService()
            }
        }
        scope.launch {
            MapEngine.ready.first { it }
            offline.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) = restore(offlineRegions.orEmpty())
                override fun onError(error: String) {
                    Log.e(TAG, "Cannot list offline regions: $error")
                    _listed.value = true
                }
            })
        }
    }

    /** The batch and its [status], from the areas' states; its [outcome] once it's over. */
    private fun refresh(all: Map<RegionCell, RegionState>, online: Boolean) {
        if (stopping) return
        val wasEmpty = batch.isEmpty()
        for ((cell, state) in all) if (state.isPending && cell !in checking) batch += cell
        if (wasEmpty && batch.isNotEmpty()) DownloadNotifications.clearFinished(context)
        batch.retainAll(all.keys) // Deleted meanwhile.
        val states = batch.mapNotNull { all[it] }
        // An area removed for failing is still part of the batch for its count.
        val status = downloadStatus(states, online, failed = failedInBatch.count { it !in all })
        if (status == null && (states.isNotEmpty() || failedInBatch.isNotEmpty())) {
            val outcome = DownloadOutcome(done = states.count { it.cell !in failedInBatch }, failed = failedInBatch.size)
            _outcome.value = System.currentTimeMillis() to outcome
            DownloadNotifications.finished(context, outcome)
        }
        if (status == null) {
            batch.clear()
            failedInBatch.clear()
        }
        _status.value = status
    }

    /** Not complete yet since it was asked for: it's on the phone whole, or not at all. */
    private fun isNew(cell: RegionCell) = newFile(cell).exists()

    private fun newFile(cell: RegionCell) = File(datesDir, cell.id + ".new")

    /** A new area that couldn't get all it needs: removed, map and all, and counted as failed. */
    private fun discard(cell: RegionCell) {
        Log.w(TAG, "Area ${cell.id} incomplete, removed")
        failedInBatch += cell
        delete(listOf(cell))
    }

    private fun dropExtra(cell: RegionCell, kind: MapKind) {
        extraFile(cell, kind).delete()
        _state.update { all -> all[cell]?.let { all + (cell to it.copy(extras = it.extras - kind)) } ?: all }
        writeKinds(wantedFile(cell), _state.value[cell]?.extras?.keys.orEmpty())
    }

    /**
     * Stops everything downloading. Areas not on the phone yet are removed: half an area is no
     * use offline. Areas being updated keep the map and details they had (the map's tiles are
     * all still there), and pistes, cycle routes or photos being added are dropped; photos changing
     * detail go back to those they were. Nothing of it
     * starts again by itself, not even at the next start.
     */
    fun stop() {
        stopping = true
        try {
            val pending = _state.value.values.filter { it.isPending }
            val (new, old) = pending.partition { isNew(it.cell) }
            for (state in pending) {
                for (kind in MapKind.entries) detailJobs.remove(state.cell to kind)?.cancel()
            }
            delete(new.map(RegionState::cell))
            for (state in old) {
                val cell = state.cell
                updating -= cell
                if (state.map !is MapDownload.Ready) {
                    queue.remove(cell)
                    if (cell in refreshing) {
                        endRefresh(cell)
                    } else {
                        if (active == cell) {
                            regions[cell]?.let {
                                it.setObserver(null)
                                it.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            }
                            watchdog?.cancel()
                            active = null
                        }
                        runCatching { stoppedFile(cell).writeText("") }
                    }
                    updateMap(cell, MapDownload.Ready(bytesBefore.remove(cell) ?: 0L))
                }
                if (state.trails.inProgress) {
                    updateTrails(cell, if (trailFile(cell).exists()) TrailsDownload.Ready else TrailsDownload.Failed)
                }
                if (state.satellite?.inProgress == true) stopSatellite(cell)
                for ((kind, s) in state.extras) {
                    if (!s.inProgress) continue
                    if (extraFile(cell, kind).exists()) updateExtra(cell, kind, TrailsDownload.Ready) else dropExtra(cell, kind)
                }
            }
        } finally {
            stopping = false
        }
        // The lot is over, and not because it finished: no "downloaded".
        batch.clear()
        failedInBatch.clear()
        _status.value = null
        pump()
    }

    fun trailFile(cell: RegionCell): File = File(trailsDir, cell.id + OVERLAY_SUFFIX)

    /** [kind]'s details for [cell]: pistes, cycle routes. */
    fun extraFile(cell: RegionCell, kind: MapKind): File = File(trailsDir, "${cell.id}.${kind.key}$EXTRA_SUFFIX")

    /** The extra maps last picked for a download, offered again for the next one. */
    var lastExtras: Set<MapKind>
        get() = readKinds(lastExtrasFile)
        set(value) = writeKinds(lastExtrasFile, value)
    private val lastExtrasFile = File(context.filesDir, "regions-extras")

    /** Whether the last download took the satellite photos too, offered again for the next one. */
    var lastSatellite: Boolean
        get() = lastSatelliteFile.exists()
        set(value) {
            runCatching { if (value) lastSatelliteFile.writeText("") else lastSatelliteFile.delete() }
        }
    private val lastSatelliteFile = File(context.filesDir, "regions-satellite")

    /** The detail last picked for the photos. */
    var lastSatelliteDetail: SatelliteDetail
        get() = runCatching { SatelliteDetail.valueOf(lastDetailFile.readText()) }.getOrDefault(SatelliteDetail.Medium)
        set(value) {
            runCatching { lastDetailFile.writeText(value.name) }
        }
    private val lastDetailFile = File(context.filesDir, "regions-satellite-detail")

    /** Hiking points of the downloaded areas in [box], e.g. for the places along a route. */
    override suspend fun pois(box: BoundingBox): List<OverlayPoi> = withContext(Dispatchers.IO) {
        // From the files themselves: at startup (a route followed when the app was closed)
        // the regions may not be listed yet.
        val files = trailsDir.listFiles { f -> f.name.endsWith(OVERLAY_SUFFIX) }.orEmpty()
        files.filter { f -> RegionCell.parse(f.name.removeSuffix(OVERLAY_SUFFIX))?.bbox?.intersects(box) == true }
            .flatMap { file ->
                runCatching { file.bufferedReader().use { OverlayPois.read(it, box) } }
                    .onFailure { Log.w(TAG, "Cannot read points of ${file.name}", it) }
                    .getOrDefault(emptyList())
            }
    }

    /** Trail lines of the downloaded areas in [box]: the path network, for the turns on a route. */
    override suspend fun lines(box: BoundingBox): List<List<LatLon>> = withContext(Dispatchers.IO) {
        val files = trailsDir.listFiles { f -> f.name.endsWith(OVERLAY_SUFFIX) }.orEmpty()
        files.filter { f -> RegionCell.parse(f.name.removeSuffix(OVERLAY_SUFFIX))?.bbox?.intersects(box) == true }
            .flatMap { file ->
                runCatching { file.bufferedReader().use { OverlayLines.read(it, box) } }
                    .onFailure { Log.w(TAG, "Cannot read lines of ${file.name}", it) }
                    .getOrDefault(emptyList())
            }
    }

    /** The waymarked routes and via ferratas of the downloaded areas in [box], with their lines. */
    override suspend fun labelledLines(box: BoundingBox): List<LabelledLine> = withContext(Dispatchers.IO) {
        val files = trailsDir.listFiles { f -> f.name.endsWith(OVERLAY_SUFFIX) }.orEmpty()
        files.filter { f -> RegionCell.parse(f.name.removeSuffix(OVERLAY_SUFFIX))?.bbox?.intersects(box) == true }
            .flatMap { file ->
                runCatching { file.bufferedReader().use { PathsAlong.readOverlay(it, box) } }
                    .onFailure { Log.w(TAG, "Cannot read routes of ${file.name}", it) }
                    .getOrDefault(emptyList())
            }
    }

    /** The via ferratas and waymarked routes of the downloaded areas, for search; a route over several areas in one piece. */
    override suspend fun namedLines(): List<NamedLine> = withContext(Dispatchers.IO) {
        val files = trailsDir.listFiles { f -> f.name.endsWith(OVERLAY_SUFFIX) }.orEmpty()
        NamedLines.merge(
            files.flatMap { file ->
                runCatching { file.bufferedReader().use { NamedLines.read(it) } }
                    .onFailure { Log.w(TAG, "Cannot read names of ${file.name}", it) }
                    .getOrDefault(emptyList())
            },
        )
    }

    /** Downloads [cells]: the map, the hiking details, those of [extras], and the photos of [satellite] detail, if any. */
    fun download(cells: Collection<RegionCell>, extras: Set<MapKind> = emptySet(), satellite: SatelliteDetail? = null) {
        for (cell in cells) {
            if (cell in regions || cell in _state.value) {
                addExtras(cell, extras)
                // Sharper photos are added, never taken away.
                if (_state.value[cell]?.photosToDownload(satellite) == true) setSatellite(cell, satellite)
                continue
            }
            writeKinds(wantedFile(cell), extras)
            runCatching { newFile(cell).writeText("") }
            put(RegionState(cell, MapDownload.Queued, trailsStateOnDisk(cell), failedUpdates = failures(cell), extras = extrasOnDisk(cell)))
            val definition = OfflineTilePyramidRegionDefinition(
                MapStyle.Hiking.offlineUrl,
                cell.bbox.let { LatLngBounds.from(it.north, it.east, it.south, it.west) },
                0.0,
                RegionGrid.MAX_DOWNLOAD_ZOOM.toDouble(),
                context.resources.displayMetrics.density,
            )
            offline.createOfflineRegion(definition, cell.id.toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    regions[cell] = offlineRegion
                    queue.addLast(cell)
                    pump()
                }

                override fun onError(error: String) {
                    Log.e(TAG, "Cannot create region ${cell.id}: $error")
                    remove(cell)
                }
            })
            if (!trailFile(cell).exists()) fetchTrails(cell)
            for (kind in extras) if (!extraFile(cell, kind).exists()) fetchExtra(cell, kind)
            setSatellite(cell, satellite)
        }
        ensureService()
    }

    /**
     * The extra maps of [cells], already downloaded, become [extras], with the photos of
     * [satellite] detail or none: what is missing is downloaded, the rest deleted.
     */
    fun setExtras(cells: Collection<RegionCell>, extras: Set<MapKind>, satellite: SatelliteDetail?) {
        for (cell in cells) {
            val state = _state.value[cell] ?: continue
            for (kind in state.extras.keys - extras) {
                extraFile(cell, kind).delete()
                _state.update { all -> all[cell]?.let { all + (cell to it.copy(extras = it.extras - kind)) } ?: all }
            }
            writeKinds(wantedFile(cell), extras)
            addExtras(cell, extras)
            setSatellite(cell, satellite)
        }
        ensureService()
    }

    private fun addExtras(cell: RegionCell, extras: Set<MapKind>) {
        val state = _state.value[cell] ?: return
        val missing = extras - state.extras.keys
        if (missing.isEmpty()) return
        writeKinds(wantedFile(cell), state.extras.keys + missing)
        for (kind in missing) fetchExtra(cell, kind)
    }

    /**
     * Brings [cells] up to date: today's map and trails. Nothing is lost if it fails: both stay
     * as they are until the new ones are all in ([AreaUpdate]).
     *
     * What is already current isn't downloaded again: one small request tells which version
     * of the map OpenFreeMap serves, and the details (trails, pistes…) are kept when less than
     * a week old or when nothing in them changed since (see [detailsCurrent]). [onUpToDate]
     * when that's every area.
     */
    fun update(cells: Collection<RegionCell>, onUpToDate: () -> Unit = {}) {
        val ready = cells.filter { _state.value[it]?.map is MapDownload.Ready && it in regions }
        if (ready.isEmpty()) return
        scope.launch {
            val current = tileVersion()
            val now = System.currentTimeMillis()
            countsFailed = false
            var upToDate = 0
            for (cell in ready) {
                val state = _state.value[cell] ?: continue
                val mapCurrent = current != null && current == savedVersion(cell)
                val trailsCurrent = state.trails == TrailsDownload.Ready && detailsCurrent(cell, MapKind.Hiking, trailFile(cell), now)
                val oldExtras = state.extras.filter { (kind, s) ->
                    s != TrailsDownload.Ready || !detailsCurrent(cell, kind, extraFile(cell, kind), now)
                }.keys
                if (mapCurrent && trailsCurrent && oldExtras.isEmpty()) {
                    // Checked today: counts as updated, for the reminders and automatic updates.
                    updateMap(cell, state.map, stamp(cell))
                    if (state.failedUpdates > 0) forgetFailedUpdates(listOf(cell))
                    upToDate++
                    continue
                }
                updating += cell
                if (!mapCurrent) {
                    (state.map as? MapDownload.Ready)?.let { bytesBefore[cell] = it.bytes }
                    refresh(cell)
                }
                if (!trailsCurrent) fetchTrails(cell)
                for (kind in oldExtras) fetchExtra(cell, kind)
            }
            if (upToDate == ready.size) onUpToDate() else ensureService()
        }
    }

    /**
     * [kind]'s details of [cell] ([file]) are still what OpenStreetMap has: downloaded less than
     * a week ago, or nothing added or edited since (one small question to the server). Past
     * [FULL_REFRESH_MS] they're downloaded again anyway, for what was deleted.
     */
    private suspend fun detailsCurrent(cell: RegionCell, kind: MapKind, file: File, now: Long): Boolean {
        val downloaded = file.lastModified()
        if (now - downloaded < TRAILS_FRESH_MS) return true
        if (now - downloaded >= FULL_REFRESH_MS) return false
        // The servers didn't answer a moment ago: downloading, as before, rather than waiting on each.
        if (countsFailed) return false
        val checked = checkedFile(cell, kind)
        val since = maxOf(downloaded, checked.lastModified()) - CHANGES_SLACK_MS
        val changes = runCatching { trailSource.changes(cell.bbox, kind, since) }.getOrNull()
        if (changes == null) countsFailed = true
        if (changes != 0L) return false
        runCatching { checked.writeText(now.toString()) }
        return true
    }

    /** A change count failed in this update: the others aren't asked. */
    private var countsFailed = false

    /** When [kind]'s details of [cell] were last found unchanged (its time). */
    private fun checkedFile(cell: RegionCell, kind: MapKind) = File(datesDir, "${cell.id}.${kind.name.lowercase()}.checked")

    fun delete(cells: Collection<RegionCell>) {
        for (cell in cells) {
            for (kind in MapKind.entries) checkedFile(cell, kind).delete()
            queue.remove(cell)
            dropSatellite(cell)
            trailFile(cell).delete()
            for (kind in MapKind.extras) extraFile(cell, kind).delete()
            wantedFile(cell).delete()
            dateFile(cell).delete()
            failuresFile(cell).delete()
            versionFile(cell).delete()
            stoppedFile(cell).delete()
            newFile(cell).delete()
            for (kind in MapKind.entries) detailJobs.remove(cell to kind)?.cancel()
            bytesBefore -= cell
            updating -= cell
            endRefresh(cell)
            val region = regions.remove(cell)
            if (active == cell) {
                region?.setDownloadState(OfflineRegion.STATE_INACTIVE)
                active = null
            }
            remove(cell)
            region?.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                // MapLibre keeps a deleted region's tiles as browsing cache (up to 50 MB), so
                // deleting freed nothing and downloading the area again "finished" instantly.
                override fun onDelete() = offline.clearAmbientCache(null)
                override fun onError(error: String) {
                    Log.e(TAG, "Cannot delete region ${cell.id}: $error")
                }
            })
        }
        pump()
    }

    /** The user has been told: the count starts over. */
    fun forgetFailedUpdates(cells: Collection<RegionCell>) {
        for (cell in cells) {
            failuresFile(cell).delete()
            _state.update { all -> all[cell]?.let { all + (cell to it.copy(failedUpdates = 0)) } ?: all }
        }
    }

    /**
     * About how many bytes downloading [cells] takes, map and trail details, learning the
     * size of a tile from the areas already downloaded; plus the photos of [satellite], in [detail]:
     * only the levels missing, for an area with less sharp ones.
     */
    fun estimatedBytes(cells: Collection<RegionCell>, satellite: Collection<RegionCell>, detail: SatelliteDetail): Long {
        val photoTiles = satellite.sumOf { cell ->
            val had = _state.value[cell]?.takeIf { it.satellite != null }?.satelliteDetail
            cell.tileCount(0, SatelliteCoverage.offlineZoom(cell.bbox, detail)) - (had?.let { cell.tileCount(0, it.zoom) } ?: 0L)
        }
        val photos = (photoTiles.coerceAtLeast(0) * DownloadSize.SATELLITE_BYTES_PER_TILE).toLong()
        val known = _state.value.values.mapNotNull { s -> (s.map as? MapDownload.Ready)?.bytes?.takeIf { it > 0 }?.let { it to s.cell.tileCount() } }
        return DownloadSize.estimate(
            newTiles = cells.sumOf { it.tileCount() },
            areas = cells.size,
            knownBytes = known.sumOf { it.first },
            knownTiles = known.sumOf { it.second },
        ) + photos
    }

    /** Space left for downloads. */
    fun freeBytes(): Long = context.filesDir.usableSpace

    fun retryTrails(cells: Collection<RegionCell>) {
        for (cell in cells) {
            val state = _state.value[cell] ?: continue
            if (state.trails == TrailsDownload.Failed) fetchTrails(cell)
            for ((kind, s) in state.extras) if (s == TrailsDownload.Failed) fetchExtra(cell, kind)
            if (state.satellite == TrailsDownload.Failed) fetchSatellite(cell)
        }
    }

    private fun restore(saved: Array<out OfflineRegion>) {
        val (photos, maps) = saved.partition { String(it.metadata).startsWith(SATELLITE_PREFIX) }
        for (region in maps) {
            val cell = RegionCell.parse(String(region.metadata))
            if (cell == null) {
                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = Unit
                    override fun onError(error: String) = Unit
                })
                continue
            }
            regions[cell] = region
            checking += cell
            put(RegionState(cell, MapDownload.Queued, trailsStateOnDisk(cell), failedUpdates = failures(cell), extras = extrasOnDisk(cell)))
            if (!trailFile(cell).exists()) fetchTrails(cell)
            // Asked for, not there yet (the app was closed while they downloaded).
            val missing = readKinds(wantedFile(cell)).filter { !extraFile(cell, it).exists() }
            missing.forEach { fetchExtra(cell, it) }
            if (!trailFile(cell).exists() || missing.isNotEmpty()) ensureService()
            region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    checking -= cell
                    // An update stopped by the user: the tiles it had are all there.
                    val stopped = status != null && stoppedFile(cell).exists()
                    if (status?.isComplete == true || stopped) {
                        // Areas from before dates were kept count from now.
                        val date = downloadedAt(cell) ?: stamp(cell)
                        updateMap(cell, MapDownload.Ready(status!!.completedResourceSize), date)
                        if (refreshFile(cell).exists()) {
                            // The app was closed during an update: it carries on from there.
                            updating += cell
                            bytesBefore[cell] = status.completedResourceSize
                            refresh(cell)
                            ensureService()
                        } else {
                            settleUpdate(cell)
                        }
                    } else {
                        if (downloadedAt(cell) == null) runCatching { newFile(cell).writeText("") }
                        // Interrupted last time (app killed): resume.
                        queue.addLast(cell)
                        pump()
                        ensureService()
                    }
                }

                override fun onError(error: String?) {
                    Log.e(TAG, "Status of ${cell.id}: $error")
                    // Not known: downloaded again, which costs only what is missing.
                    checking -= cell
                    queue.addLast(cell)
                    pump()
                    ensureService()
                }
            })
        }
        photos.groupBy { String(it.metadata) }.values.forEach(::restoreSatellite)
        _listed.value = true
    }

    /** Starts the next queued region when none is downloading. */
    private fun pump() {
        if (active != null) return
        val cell = queue.removeFirstOrNull() ?: return
        val region = regions[cell] ?: return pump()
        active = cell
        if (cell in refreshing) return startRefresh(cell, region)
        // The version MapLibre is about to download, for the next update to compare with.
        val version = scope.async { tileVersion() }
        var lastProgress = SystemClock.elapsedRealtime()
        var lastCount = -1L
        // A slow or flaky connection can leave MapLibre waiting on requests that will never
        // answer: with no tile in a while, though online, the download is started again.
        // Nothing is lost, the tiles in are kept.
        watchdog?.cancel()
        val watchdog: Job = scope.launch {
            while (isActive) {
                delay(STALL_CHECK_MS)
                if (active != cell) break
                if (!connectivity.online.value) {
                    lastProgress = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - lastProgress > STALL_MS) {
                    Log.w(TAG, "Region ${cell.id} stalled, restarting")
                    restart(region)
                    lastProgress = SystemClock.elapsedRealtime()
                }
            }
        }
        this.watchdog = watchdog
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            private var shownPercent = -1

            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (active != cell) return
                if (status.completedResourceCount != lastCount) {
                    lastCount = status.completedResourceCount
                    lastProgress = SystemClock.elapsedRealtime()
                }
                if (status.isComplete) {
                    watchdog.cancel()
                    stoppedFile(cell).delete()
                    bytesBefore -= cell
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    region.setObserver(null)
                    scope.launch { version.await()?.let { saveVersion(cell, it) } }
                    updateMap(cell, MapDownload.Ready(status.completedResourceSize), stamp(cell))
                    settleUpdate(cell)
                    active = null
                    pump()
                } else {
                    // Called for every tile: the screens only hear of each whole percent.
                    val required = status.requiredResourceCount.coerceAtLeast(1)
                    val percent = (status.completedResourceCount * 100 / required).toInt()
                    if (percent == shownPercent) return
                    shownPercent = percent
                    updateMap(cell, MapDownload.Downloading(status.completedResourceCount.toFloat() / required, status.completedResourceSize))
                }
            }

            // MapLibre retries failed requests by itself; for an update, one counts as a
            // failure unless the download still completes (settleUpdate starts the count over).
            override fun onError(error: OfflineRegionError) {
                Log.w(TAG, "Region ${cell.id}: ${error.reason} ${error.message}")
                failUpdate(cell)
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                Log.e(TAG, "Region ${cell.id} needs more than $limit tiles")
            }
        })
        updateMap(cell, MapDownload.Downloading(0f))
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    /** Queues an update of the map [cell] has. */
    private fun refresh(cell: RegionCell) {
        if (!refreshing.add(cell)) return
        runCatching { refreshFile(cell).writeText("") }
        updateMap(cell, MapDownload.Queued)
        queue.addLast(cell)
        pump()
    }

    private fun startRefresh(cell: RegionCell, region: OfflineRegion) {
        updateMap(cell, MapDownload.Downloading(0f))
        refreshJob = scope.launch {
            val before = bytesBefore[cell] ?: 0L
            try {
                connectivity.online.first { it }
                val version = tileVersion()
                    ?: run { delay(VERSION_RETRY_MS); tileVersion() }
                    ?: throw IOException("Cannot tell the map version")
                var shownPercent = -1
                val prepared = areaUpdate.prepare(cell, region.id, version) { fraction, bytes ->
                    val percent = (fraction * 100).toInt()
                    if (percent != shownPercent) {
                        shownPercent = percent
                        withContext(Dispatchers.Main.immediate) { updateMap(cell, MapDownload.Downloading(fraction, bytes)) }
                    }
                }
                if (prepared.changed > 0) merge(prepared.file)
                val size = sizeOf(region) ?: before
                Log.i(TAG, "Region ${cell.id} updated, ${prepared.changed} tiles")
                saveVersion(cell, version)
                endRefresh(cell, cancel = false)
                bytesBefore -= cell
                updateMap(cell, MapDownload.Ready(size), stamp(cell))
                settleUpdate(cell)
            } catch (e: CancellationException) {
                throw e // Stopped or deleted: stop() and delete() have seen to it.
            } catch (e: Exception) {
                Log.w(TAG, "Region ${cell.id} not updated", e)
                endRefresh(cell, cancel = false)
                bytesBefore -= cell
                updateMap(cell, MapDownload.Ready(before))
                failedInBatch += cell
                failUpdate(cell)
            }
            pump()
        }
    }

    /** [cell]'s update is over or given up; the map it has stays. */
    private fun endRefresh(cell: RegionCell, cancel: Boolean = true) {
        refreshFile(cell).delete()
        if (!refreshing.remove(cell)) return
        if (active == cell) {
            if (cancel) refreshJob?.cancel()
            refreshJob = null
            active = null
        }
        areaUpdate.discard(cell)
    }

    /** MapLibre takes the prepared tiles in one transaction: all of them, or none. */
    private suspend fun merge(file: File) = suspendCancellableCoroutine { done ->
        offline.mergeOfflineRegions(file.path, object : OfflineManager.MergeOfflineRegionsCallback {
            override fun onMerge(offlineRegions: Array<OfflineRegion>?) = done.resume(Unit)
            override fun onError(error: String) = done.resumeWithException(IOException("Cannot merge: $error"))
        })
    }

    private suspend fun sizeOf(region: OfflineRegion): Long? = suspendCancellableCoroutine { done ->
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) = done.resume(status?.completedResourceSize)
            override fun onError(error: String?) = done.resume(null)
        })
    }

    /** Marks an update under way, to carry on with if the app is closed. */
    private fun refreshFile(cell: RegionCell) = File(datesDir, cell.id + ".refresh")

    /** Starts [region]'s download again, from where it got to. */
    private fun restart(region: OfflineRegion) {
        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    private fun updateSatellite(cell: RegionCell, change: (RegionState) -> RegionState) =
        _state.update { all -> all[cell]?.let { all + (cell to change(it)) } ?: all }

    /**
     * [cell] gets the photos of [detail], or none. Photos of another detail are a region of
     * their own: the tiles both have aren't downloaded again, and the old photos go once the
     * new ones are all in.
     */
    private fun setSatellite(cell: RegionCell, detail: SatelliteDetail?) {
        val state = _state.value[cell] ?: return
        if (!state.photosDiffer(detail)) return
        if (detail == null) return dropSatellite(cell)
        if (state.satellite != null) {
            val before = satelliteBefore[cell]
            if (before != null && detailOf(cell, before) == detail) return stopSatellite(cell)
            releaseSatellite(cell)
            satelliteRegions.remove(cell)?.let {
                if (state.satellite == TrailsDownload.Ready) satelliteBefore[cell] = it else deleteRegion(it)
            }
        }
        updateSatellite(cell) {
            it.copy(satelliteDetail = detail.takeIf { SatelliteCoverage.inItaly(cell.bbox) }, satelliteFraction = 0f)
        }
        fetchSatellite(cell)
    }

    /** The detail [region]'s photos of [cell] were downloaded in; null where there's no choice. */
    private fun detailOf(cell: RegionCell, region: OfflineRegion): SatelliteDetail? =
        if (SatelliteCoverage.inItaly(cell.bbox)) SatelliteDetail.ofZoom(region.definition.maxZoom.roundToInt() + 1) else null

    /** Photos still downloading are given up: back to those [cell] had before, if any. */
    private fun stopSatellite(cell: RegionCell) {
        val before = satelliteBefore.remove(cell) ?: return dropSatellite(cell)
        releaseSatellite(cell)
        satelliteRegions.remove(cell)?.let(::deleteRegion)
        satelliteRegions[cell] = before
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Ready, satelliteDetail = detailOf(cell, before), satelliteFraction = 0f) }
        before.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (status == null || satelliteRegions[cell] != before) return
                updateSatellite(cell) { it.copy(satelliteBytes = status.completedResourceSize) }
            }

            override fun onError(error: String?) = Unit
        })
        pumpSatellite()
    }

    /** All of [cell]'s photos are in: those it had in another detail go. */
    private fun settleSatellite(cell: RegionCell, bytes: Long) {
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Ready, satelliteBytes = bytes) }
        satelliteBefore.remove(cell)?.let(::deleteRegion)
    }

    /** Queues [cell]'s photos, made a region first if they have none. */
    private fun fetchSatellite(cell: RegionCell) {
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Waiting) }
        if (cell in satelliteRegions) {
            satelliteQueue.addLast(cell)
            pumpSatellite()
            return
        }
        val detail = _state.value[cell]?.satelliteDetail
        val definition = OfflineTilePyramidRegionDefinition(
            MapSatellite.OFFLINE_STYLE,
            cell.bbox.let { LatLngBounds.from(it.north, it.east, it.south, it.west) },
            0.0,
            // MapLibre's levels are for 512 px tiles: these, of 256, are one deeper.
            SatelliteCoverage.offlineZoom(cell.bbox, detail ?: SatelliteDetail.Medium) - 1.0,
            context.resources.displayMetrics.density,
        )
        offline.createOfflineRegion(definition, (SATELLITE_PREFIX + cell.id).toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                // Deleted, no longer wanted, or wanted in another detail meanwhile.
                val state = _state.value[cell]
                if (state?.satellite == null || state.satelliteDetail != detail || cell in satelliteRegions) return deleteRegion(offlineRegion)
                satelliteRegions[cell] = offlineRegion
                satelliteQueue.addLast(cell)
                pumpSatellite()
            }

            override fun onError(error: String) {
                Log.e(TAG, "Cannot create photos of ${cell.id}: $error")
                failSatellite(cell)
            }
        })
    }

    /**
     * One area's photos found at start: ready, or carried on from where they were. Two of them
     * when the app was closed while their detail changed: the newer is the one wanted.
     */
    private fun restoreSatellite(found: List<OfflineRegion>) {
        val region = found.maxBy { it.id }
        val cell = RegionCell.parse(String(region.metadata).removePrefix(SATELLITE_PREFIX))
        if (cell == null || cell !in _state.value) return found.forEach(::deleteRegion)
        satelliteRegions[cell] = region
        val older = (found - region).sortedByDescending { it.id }
        older.firstOrNull()?.let { satelliteBefore[cell] = it }
        older.drop(1).forEach(::deleteRegion)
        // Not in progress until checked: nothing may be left to download.
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Missing, satelliteDetail = detailOf(cell, region)) }
        fun carryOn() {
            // Deleted, or changed, while it was checked.
            if (satelliteRegions[cell] != region) return
            fetchSatellite(cell)
            ensureService()
        }
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (status?.isComplete != true) return carryOn()
                if (satelliteRegions[cell] != region) return
                settleSatellite(cell, status.completedResourceSize)
            }

            override fun onError(error: String?) {
                Log.e(TAG, "Status of photos of ${cell.id}: $error")
                carryOn()
            }
        })
    }

    /** Starts the next queued photos when none are downloading. */
    private fun pumpSatellite() {
        if (satelliteActive != null) return
        val cell = satelliteQueue.removeFirstOrNull() ?: return
        val region = satelliteRegions[cell] ?: return pumpSatellite()
        satelliteActive = cell
        var lastProgress = SystemClock.elapsedRealtime()
        var lastCount = -1L
        var stalls = 0
        // As for the map: started again when nothing comes in. After a few times it's left
        // there with a Retry, so a server that is down doesn't keep the phone awake.
        satelliteWatchdog?.cancel()
        satelliteWatchdog = scope.launch {
            while (isActive) {
                delay(STALL_CHECK_MS)
                if (satelliteActive != cell) break
                if (!connectivity.online.value) {
                    lastProgress = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - lastProgress > STALL_MS) {
                    if (++stalls >= SATELLITE_STALLS) {
                        failSatellite(cell)
                        break
                    }
                    Log.w(TAG, "Photos of ${cell.id} stalled, restarting")
                    restart(region)
                    lastProgress = SystemClock.elapsedRealtime()
                }
            }
        }
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            private var shownPercent = -1

            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (satelliteActive != cell) return
                if (status.completedResourceCount > lastCount) {
                    // The first count is what was there already, not something coming in.
                    if (lastCount >= 0) stalls = 0
                    lastCount = status.completedResourceCount
                    lastProgress = SystemClock.elapsedRealtime()
                }
                if (status.isComplete) {
                    releaseSatellite(cell)
                    settleSatellite(cell, status.completedResourceSize)
                    pumpSatellite()
                    return
                }
                val required = status.requiredResourceCount.coerceAtLeast(1)
                val percent = (status.completedResourceCount * 100 / required).toInt()
                if (percent == shownPercent) return
                shownPercent = percent
                updateSatellite(cell) {
                    it.copy(
                        satellite = TrailsDownload.Downloading,
                        satelliteFraction = status.completedResourceCount.toFloat() / required,
                        satelliteBytes = status.completedResourceSize,
                    )
                }
            }

            // MapLibre asks again by itself, waiting longer each time.
            override fun onError(error: OfflineRegionError) {
                Log.w(TAG, "Photos of ${cell.id}: ${error.reason} ${error.message}")
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                Log.e(TAG, "Photos of ${cell.id} need more than $limit tiles")
            }
        })
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Downloading) }
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    /** [cell]'s photos are no longer waiting or downloading, if they were. */
    private fun releaseSatellite(cell: RegionCell) {
        satelliteQueue.remove(cell)
        if (satelliteActive != cell) return
        satelliteWatchdog?.cancel()
        satelliteRegions[cell]?.let {
            it.setObserver(null)
            it.setDownloadState(OfflineRegion.STATE_INACTIVE)
        }
        satelliteActive = null
    }

    /** The area stays, without its photos: they can be tried again, from where they were. */
    private fun failSatellite(cell: RegionCell) {
        releaseSatellite(cell)
        failedInBatch += cell
        updateSatellite(cell) { it.copy(satellite = TrailsDownload.Failed) }
        pumpSatellite()
    }

    /** Takes [cell]'s photos away; the map stays. */
    private fun dropSatellite(cell: RegionCell) {
        if (_state.value[cell]?.satellite == null) return
        releaseSatellite(cell)
        updateSatellite(cell) { it.copy(satellite = null, satelliteDetail = null, satelliteFraction = 0f, satelliteBytes = 0) }
        satelliteRegions.remove(cell)?.let(::deleteRegion)
        satelliteBefore.remove(cell)?.let(::deleteRegion)
        pumpSatellite()
    }

    private fun deleteRegion(region: OfflineRegion) {
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = offline.clearAmbientCache(null) // As in delete().
            override fun onError(error: String) {
                Log.e(TAG, "Cannot delete photos: $error")
            }
        })
    }

    private fun fetchTrails(cell: RegionCell) {
        updateTrails(cell, TrailsDownload.Waiting)
        detailJobs[cell to MapKind.Hiking] = scope.launch {
            trailsLock.withLock {
                if (cell !in _state.value) return@withLock
                updateTrails(cell, TrailsDownload.Downloading)
                val result = runCatching {
                    trailSource.fetch(cell.bbox, trailFile(cell)) { busy ->
                        updateTrails(cell, if (busy) TrailsDownload.Retrying else TrailsDownload.Downloading)
                    }
                }
                result.exceptionOrNull()?.let {
                    if (it is CancellationException) throw it // Stopped: stop() says what's left.
                    Log.w(TAG, "Trails for ${cell.id} failed", it)
                }
                if (cell !in _state.value) {
                    trailFile(cell).delete() // Area deleted while downloading.
                } else if (result.isSuccess) {
                    updateTrails(cell, TrailsDownload.Ready)
                    settleUpdate(cell)
                } else if (isNew(cell)) {
                    discard(cell)
                } else {
                    // An update: the details it had are still there, untouched.
                    updateTrails(cell, if (trailFile(cell).exists()) TrailsDownload.Ready else TrailsDownload.Failed)
                    failUpdate(cell)
                }
            }
        }
    }

    /** As [fetchTrails], for [kind]'s details: the same queue, one area at a time. */
    private fun fetchExtra(cell: RegionCell, kind: MapKind) {
        updateExtra(cell, kind, TrailsDownload.Waiting)
        detailJobs[cell to kind] = scope.launch {
            trailsLock.withLock {
                // Deleted, or no longer wanted, while waiting.
                if (_state.value[cell]?.extras?.containsKey(kind) != true) return@withLock
                updateExtra(cell, kind, TrailsDownload.Downloading)
                val file = extraFile(cell, kind)
                val result = runCatching {
                    trailSource.fetch(cell.bbox, file, kind) { busy ->
                        updateExtra(cell, kind, if (busy) TrailsDownload.Retrying else TrailsDownload.Downloading)
                    }
                }
                result.exceptionOrNull()?.let {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "${kind.key} for ${cell.id} failed", it)
                }
                if (_state.value[cell]?.extras?.containsKey(kind) != true) {
                    file.delete()
                } else if (result.isSuccess) {
                    updateExtra(cell, kind, TrailsDownload.Ready)
                    settleUpdate(cell)
                } else if (isNew(cell)) {
                    discard(cell)
                } else if (file.exists()) {
                    updateExtra(cell, kind, TrailsDownload.Ready) // An update: the old ones stay.
                    failUpdate(cell)
                } else {
                    // Added to an area already whole: it stays as it was.
                    failedInBatch += cell
                    dropExtra(cell, kind)
                    failUpdate(cell)
                }
            }
        }
    }

    /**
     * Called only right after user actions or app launch: Android forbids starting a
     * foreground service from the background. The service stops itself when idle.
     */
    private fun ensureService() {
        runCatching { DownloadService.start(context) }
            .onFailure { Log.w(TAG, "Cannot start download service", it) }
    }

    private fun trailsStateOnDisk(cell: RegionCell) =
        if (trailFile(cell).exists()) TrailsDownload.Ready else TrailsDownload.Missing

    private fun extrasOnDisk(cell: RegionCell): Map<MapKind, TrailsDownload> =
        readKinds(wantedFile(cell)).associateWith { if (extraFile(cell, it).exists()) TrailsDownload.Ready else TrailsDownload.Missing }

    /** The extra maps asked for in [cell], by key, one line. */
    private fun wantedFile(cell: RegionCell) = File(datesDir, cell.id + ".maps")

    private fun readKinds(file: File): Set<MapKind> =
        runCatching { file.readText() }.getOrDefault("").split(',').mapNotNull { MapKind.fromKey(it.trim()) }
            .filter { it in MapKind.extras }.toSet()

    private fun writeKinds(file: File, kinds: Set<MapKind>) {
        runCatching {
            if (kinds.isEmpty()) file.delete() else file.writeText(MapKind.extras.filter { it in kinds }.joinToString(",") { it.key })
        }.onFailure { Log.w(TAG, "Cannot save ${file.name}", it) }
    }

    private fun updateExtra(cell: RegionCell, kind: MapKind, download: TrailsDownload) =
        _state.update { all -> all[cell]?.let { all + (cell to it.copy(extras = it.extras + (kind to download))) } ?: all }

    private fun put(state: RegionState) = _state.update { it + (state.cell to state) }

    private fun remove(cell: RegionCell) = _state.update { it - cell }

    private fun updateMap(cell: RegionCell, map: MapDownload, updatedAt: Long? = null) =
        _state.update { all -> all[cell]?.let { all + (cell to it.copy(map = map, updatedAt = updatedAt ?: it.updatedAt)) } ?: all }

    private fun dateFile(cell: RegionCell) = File(datesDir, cell.id)

    private fun downloadedAt(cell: RegionCell): Long? =
        runCatching { dateFile(cell).readText().trim().toLong() }.getOrNull()

    /** Records that [cell]'s map was downloaded now, and returns when that is. */
    private fun stamp(cell: RegionCell): Long {
        val now = System.currentTimeMillis()
        runCatching { dateFile(cell).writeText(now.toString()) }.onFailure { Log.w(TAG, "Cannot date ${cell.id}", it) }
        return now
    }

    /** The map version [cell] was downloaded at: OpenFreeMap's tile address, which names it. */
    private fun versionFile(cell: RegionCell) = File(datesDir, cell.id + ".tiles")

    private fun savedVersion(cell: RegionCell): String? =
        runCatching { versionFile(cell).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun saveVersion(cell: RegionCell, version: String) {
        runCatching { versionFile(cell).writeText(version) }.onFailure { Log.w(TAG, "Cannot save version of ${cell.id}", it) }
    }

    /**
     * The map version served now (about 20 KB to ask): its tile address changes with each new
     * build of the map. Null when it can't be told (no network).
     */
    private suspend fun tileVersion(): String? = withContext(Dispatchers.IO) { MapTiles.currentAddress() }

    private fun failuresFile(cell: RegionCell) = File(datesDir, cell.id + ".failed")

    /** Marks an update the user stopped: the area keeps the map it had, and isn't resumed. */
    private fun stoppedFile(cell: RegionCell) = File(datesDir, cell.id + ".stopped")

    private fun failures(cell: RegionCell): Int =
        runCatching { failuresFile(cell).readText().trim().toInt() }.getOrDefault(0)

    /** Counts a failed update of [cell], once per attempt. */
    private fun failUpdate(cell: RegionCell) {
        if (!updating.remove(cell)) return
        val count = failures(cell) + 1
        runCatching { failuresFile(cell).writeText(count.toString()) }
        _state.update { all -> all[cell]?.let { all + (cell to it.copy(failedUpdates = count)) } ?: all }
    }

    /** Map and trails both new: whatever failed before is over. */
    private fun settleUpdate(cell: RegionCell) {
        val state = _state.value[cell] ?: return
        // The photos aside: an area is kept without them.
        if (!state.mapComplete) return
        newFile(cell).delete() // Whole at last: from now on it's kept whatever happens.
        updating -= cell
        if (state.failedUpdates > 0 || failuresFile(cell).exists()) forgetFailedUpdates(listOf(cell))
    }

    private fun updateTrails(cell: RegionCell, trails: TrailsDownload) =
        _state.update { all -> all[cell]?.let { all + (cell to it.copy(trails = trails)) } ?: all }

    private companion object {
        const val TAG = "RegionRepository"

        /** Bump when the overlay file format changes (v2: points, v3: huts, v4: all hiking points, v5: all tags, v6: all paths and tracks, v9: waymarked routes, v10: route details). */
        const val OVERLAY_SUFFIX = ".v10.geojson"

        /** The same, for the extra maps' files ("<cell>.ski.x2.geojson"; x2: no empty tags). */
        const val EXTRA_SUFFIX = ".x2.geojson"

        /** Trail details younger than this aren't fetched again: Overpass is shared. */
        const val TRAILS_FRESH_MS = 7L * 24 * 60 * 60 * 1000

        /** Details this old are downloaded again whatever changed: deletions aren't counted as changes. */
        const val FULL_REFRESH_MS = 90L * 24 * 60 * 60 * 1000

        /** Overpass's data can be a few minutes behind OpenStreetMap: ask from a little earlier. */
        const val CHANGES_SLACK_MS = 60L * 60 * 1000

        /** The connection may be just back: the server is asked a second time. */
        const val VERSION_RETRY_MS = 5_000L

        /** No tile for this long, though online: the map download is started again. */
        const val STALL_MS = 90_000L
        const val STALL_CHECK_MS = 15_000L

        /** The photos are given up on (with a Retry) after this many stalls in a row. */
        const val SATELLITE_STALLS = 4

        /** Marks the region of a cell's photos: "sat:c270_383". */
        const val SATELLITE_PREFIX = "sat:"
    }
}
