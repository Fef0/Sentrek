package app.sentrek.home

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import app.sentrek.geo.overlay.OverlayTrails
import kotlin.math.hypot
import app.sentrek.planner.profileName
import app.sentrek.planner.WayChoicePanel
import app.sentrek.planner.RouteOptionsSheet
import app.sentrek.geo.plan.Sections
import android.location.Location
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import app.sentrek.record.Following
import androidx.compose.ui.unit.Dp
import app.sentrek.map.SignalLayer
import app.sentrek.map.MapPoints
import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import android.graphics.PointF
import android.view.MotionEvent
import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.sentrek.R
import app.sentrek.feature.maps.R as MapsR
import app.sentrek.geo.overlay.MapKind
import app.sentrek.map.MapExtras
import app.sentrek.maps.TrailsDownload
import app.sentrek.feature.planner.R as PlannerR
import app.sentrek.feature.record.R as RecordR
import app.sentrek.data.PowerMode
import app.sentrek.geo.BoundingBox
import app.sentrek.geo.Geo
import app.sentrek.geo.CoordinateGrid
import app.sentrek.geo.LatLon
import app.sentrek.geo.plan.SectionTotals
import app.sentrek.ui.sectionFlags
import app.sentrek.geo.RegionCell
import app.sentrek.geo.RegionGrid
import app.sentrek.geo.place.Place
import app.sentrek.geo.place.PlaceKind
import app.sentrek.map.LocalNightMap
import app.sentrek.map.SearchPin
import app.sentrek.map.FollowMode
import app.sentrek.map.MapFeatureInfo
import app.sentrek.maps.RegionState
import app.sentrek.map.MapFeatures
import app.sentrek.map.MapLocation
import app.sentrek.map.MapContours
import app.sentrek.map.MapSlopes
import app.sentrek.map.MapHeights
import app.sentrek.map.MapOverlays
import app.sentrek.map.MapSatellite
import app.sentrek.map.MapStyle
import app.sentrek.map.GoToLayer
import app.sentrek.map.ProfileCursorLayer
import app.sentrek.map.StretchLayer
import app.sentrek.map.WayThereLayer
import app.sentrek.record.TrackRepository
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import app.sentrek.map.GridLayer
import app.sentrek.map.PlaceLayers
import app.sentrek.map.MapTrails
import app.sentrek.map.PlanLayers
import app.sentrek.planner.DiscardPlanDialog
import app.sentrek.planner.PlanGestures
import app.sentrek.planner.PlanHandle
import app.sentrek.planner.PlanPanel
import app.sentrek.planner.PlannerViewModel
import app.sentrek.planner.TrailSource
import app.sentrek.map.SentrekMap
import app.sentrek.map.TrackLayers
import app.sentrek.record.DeletePlaceDialog
import app.sentrek.record.FollowConfirmations
import app.sentrek.record.GpsStatus
import app.sentrek.record.LocationRepository
import app.sentrek.ui.Confirmation
import app.sentrek.ui.ConfirmDialog
import app.sentrek.record.PlaceDialog
import app.sentrek.record.PlaceSheet
import app.sentrek.record.SavedTrack
import app.sentrek.record.ShareDialog
import app.sentrek.record.rememberSharing
import app.sentrek.record.TrackDetailsDialog
import app.sentrek.ui.BarItem
import app.sentrek.ui.BottomBar
import app.sentrek.ui.LocalTouch
import app.sentrek.ui.TouchTarget
import app.sentrek.ui.MapButton
import app.sentrek.ui.MapCompass
import app.sentrek.ui.MapCredit
import app.sentrek.ui.ScaleBar
import app.sentrek.ui.safeTopPadding
import app.sentrek.ui.SentrekIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.log10
import kotlin.math.floor
import kotlin.math.pow
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.Flow
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

// Western Alps until "remember last position" lands with DataStore.
val DefaultCamera: CameraPosition = CameraPosition.Builder()
    .target(LatLng(45.9763, 7.6586))
    .zoom(11.0)
    .build()

/** Turned less than this from north, the map snaps back to north when it stops. */
private const val SNAP_NORTH_DEGREES = 5.0

/** "Take me there": a fix this recent will do, or the next one is waited for this long. */
private const val WAY_FIX_FRESH_MS = 120_000L
private const val WAY_FIX_WAIT_MS = 20_000L

/** Room round the way when the map shows it whole: under the panels on top too. */
private const val WAY_PADDING_PX = 160

private const val NORTH_ANIMATION_MS = 300

/** Shorter than this, there is no way back to follow: the start is in sight. */
private const val BACK_TO_START_MIN_M = 50.0

/** Ground distance across one screen pixel at the centre of the map. */
/** [value] to 1%: the scale bar can't show finer than that. */
private fun roughly(value: Double): Double {
    if (value <= 0.0) return value
    val step = 10.0.pow(floor(log10(value)) - 2)
    return Math.round(value / step) * step
}

private fun metersPerPixel(map: MapLibreMap): Double {
    val x = map.width / 2
    val y = map.height / 2
    if (x <= 0f || y <= 0f) return 0.0
    val a = map.projection.fromScreenLocation(PointF(x - SCALE_PROBE_PX / 2, y))
    val b = map.projection.fromScreenLocation(PointF(x + SCALE_PROBE_PX / 2, y))
    return a.distanceTo(b) / SCALE_PROBE_PX
}

private const val SCALE_PROBE_PX = 100f

/** How long without touches before buttons and bar fade out. */
private const val HIDE_CONTROLS_MS = 8_000L

/** How often the line being recorded is drawn again as it grows. */
private const val RECORDING_REDRAW_MS = 5_000L

/** Only browsing the map: the screen's GPS rate this long after it opens, then [BROWSING_GPS_MS]. */
private const val BROWSING_FAST_MS = 120_000L
private const val BROWSING_GPS_MS = 5_000L

/** How often the map tells the app where it is, while it keeps moving. */
private const val CAMERA_REPORT_MS = 2_000L

/** From here in, trails and their details are on the map: the zoom where a missing download shows. */
private const val DETAILS_ZOOM = 12.0

/** How long "hold SOS to open it" stays, while locked. */
private const val SOS_HINT_MS = 3_000L

/** How long "hold the lock to unlock" stays after a touch on a locked screen. */
private const val LOCK_HINT_MS = 2_500L

/** What a location permission request was for, to carry on once granted. */
private enum class AfterPermission { Follow, Record, FollowRoute }

@Composable
fun MapScreen(
    camera: CameraPosition,
    onCameraChange: (CameraPosition) -> Unit,
    onOpenMaps: () -> Unit,
    /** Opens Maps with the area around this point selected. */
    onDownloadArea: (LatLon) -> Unit,
    /** The user's recorded walks, with their stats. */
    onOpenWalks: () -> Unit,
    /** Planned and imported routes, to follow. */
    onOpenRoutes: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenEmergency: () -> Unit,
    onOpenSettings: () -> Unit,
    focus: BoundingBox?,
    onFocusDone: () -> Unit,
    /** +1 / -1 zoom steps from the volume keys (glove mode). */
    zoomKeys: Flow<Int>,
    /** False while another screen covers the map (it stays loaded underneath). */
    visible: Boolean = true,
    /**
     * Shown over the phone's lock screen (only while following): the map to look at, nothing
     * else. [onUnlock] asks to unlock the phone; null where Android can't ask.
     */
    overLockScreen: Boolean = false,
    onUnlock: (() -> Unit)? = null,
    viewModel: HomeViewModel = hiltViewModel(),
    planner: PlannerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val breadcrumbs by viewModel.breadcrumbs.collectAsStateWithLifecycle()
    val followedRoute by viewModel.following.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val followedTrack = followedRoute?.let { f -> allTracks.firstOrNull { it.id == f.trackId } }
    val followedSections by produceState(emptyList<SectionTotals>(), followedTrack) {
        value = followedTrack?.let { viewModel.trackSections(it) }.orEmpty()
    }
    val trailCardExpanded by viewModel.trailCardExpanded.collectAsStateWithLifecycle()
    val followPlacesExpanded by viewModel.followPlacesExpanded.collectAsStateWithLifecycle()
    val followNoteExpanded by viewModel.followNoteExpanded.collectAsStateWithLifecycle()
    val plan by planner.state.collectAsStateWithLifecycle()
    val planBlock by planner.blockedBy.collectAsStateWithLifecycle()
    val planStats by planner.stats.collectAsStateWithLifecycle()
    val planLegs by planner.legs.collectAsStateWithLifecycle()
    val planning by rememberUpdatedState(plan.active)
    // Points while a handle is dragged, before the drop commits them.
    var planPreview by remember { mutableStateOf<List<LatLon>?>(null) }
    var askPlanName by remember { mutableStateOf(false) }
    var askPlanDiscard by remember { mutableStateOf(false) }
    var routeOptionsOpen by remember { mutableStateOf(false) }
    // An action waiting for "are you sure?".
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    val currentOnCameraChange by rememberUpdatedState(onCameraChange)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var pressed by remember { mutableStateOf<MapFeatureInfo?>(null) }
    var hasLocation by remember { mutableStateOf(viewModel.hasLocationPermission()) }
    // Restarted once permission comes: the satellite count needs it.
    val gps by remember(hasLocation) { viewModel.gps() }.collectAsStateWithLifecycle(initialValue = null)
    val gpsTiming = rememberGpsLabelTiming(gps.takeIf { hasLocation })
    // A long press on the location button shows the position: while the finger stays on it,
    // and a few seconds after (time to tap it and copy the coordinates).
    val locationPress = remember { MutableInteractionSource() }
    val locationHeld by locationPress.collectIsPressedAsState()
    var showPosition by remember { mutableStateOf(false) }
    LaunchedEffect(showPosition, locationHeld) {
        if (!showPosition || locationHeld) return@LaunchedEffect
        delay(POSITION_LINGER_MS)
        showPosition = false
    }
    // How the camera follows the user, as MapLibre reports it. Taps on the location button go
    // through Off -> North up -> heading up -> Off, as in Trekarta; panning pauses following,
    // and the next tap resumes the mode it had ([resumeMode]).
    var followMode by remember { mutableStateOf(FollowMode.Off) }
    var resumeMode by remember { mutableStateOf(viewModel.resumeMode) }
    // A mode to apply once the position marker exists (right after a permission grant it doesn't
    // yet). A map built again (battery saver coming on, a theme change) follows as the last one did.
    var followRequest by remember { mutableStateOf(viewModel.followMode.takeIf { it != FollowMode.Off }) }
    val rotationLocked by viewModel.rotationLocked.collectAsStateWithLifecycle()
    // Buttons and bar fade out after a while without touches: more map, and nothing static to
    // burn into OLED screens. A touch brings them back. Not while planning: that needs them.
    var touches by remember { mutableIntStateOf(0) }
    var controlsHidden by remember { mutableStateOf(false) }
    val controlsAlpha by animateFloatAsState(if (controlsHidden) 0f else 1f, label = "controls")
    val autoHideSetting by viewModel.autoHideControls.collectAsStateWithLifecycle()
    val showScaleBar by viewModel.showScaleBar.collectAsStateWithLifecycle()
    val showHudCompass by viewModel.showHudCompass.collectAsStateWithLifecycle()
    val showZoomButtons by viewModel.showZoomButtons.collectAsStateWithLifecycle()
    val slopeTerrain by viewModel.slopeTerrain.collectAsStateWithLifecycle()
    val powerMode by viewModel.powerMode.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val downloadedCells by viewModel.downloadedCells.collectAsStateWithLifecycle()
    val mapKind by viewModel.mapKind.collectAsStateWithLifecycle()
    val regionStates by viewModel.regionStates.collectAsStateWithLifecycle()
    val regionsListed by viewModel.regionsListed.collectAsStateWithLifecycle()
    val downloadStatus by viewModel.downloadStatus.collectAsStateWithLifecycle()
    val downloadOutcome by viewModel.downloadOutcome.collectAsStateWithLifecycle()
    var layersOpen by remember { mutableStateOf(false) }
    var legendOpen by remember { mutableStateOf(false) }
    // A fix comes every second or so: read as it is only where needed (the GoTo panel, the map
    // layers), so it doesn't redraw this whole screen. The rest gets it rounded, and changes
    // only when that does: about 10 m for the way back to signal, about 1 km for the sun.
    val lastFix = viewModel.lastFix.collectAsStateWithLifecycle()
    val nearHere by remember { derivedStateOf { lastFix.value?.let { LatLon(round(it.latitude, 4), round(it.longitude, 4)) } } }
    val sunHere by remember { derivedStateOf { lastFix.value?.let { LatLon(round(it.latitude, 2), round(it.longitude, 2)) } } }
    val autoHide = autoHideSetting && !plan.active
    // Touch lock: everything but the lock button ignores touches; the controls step aside.
    var locked by rememberSaveable { mutableStateOf(false) }
    val sharing = rememberSharing()
    val goTo by viewModel.goTo.collectAsStateWithLifecycle()
    // "Take me there" from search: found here, drawn, followed only if the user says so.
    var wayThere by remember { mutableStateOf<WayThere?>(null) }
    val locationAllowed by rememberUpdatedState(hasLocation)
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        // Taken off at once, so it isn't worked out twice; a newer one replaces one being found.
        viewModel.wayThereAsked.filterNotNull().collectLatest { ask ->
            viewModel.wayThereAsked.value = null
            val target = ask.target
            // The straight line, for a way that must show something (see WayAsk).
            val straight = {
                wayThere = null
                viewModel.goTo(target)
            }
            val noGps = {
                if (ask.straightIfNone) straight() else Toast.makeText(context, R.string.way_no_gps, Toast.LENGTH_LONG).show()
            }
            if (!locationAllowed) return@collectLatest noGps()
            // Location off: no fix will come. Said at once, with the way to switch it on.
            if (!viewModel.isGpsOn()) {
                if (ask.straightIfNone) straight()
                confirm = Confirmation(
                    title = context.getString(R.string.way_location_off_title),
                    text = context.getString(R.string.way_location_off_text),
                    confirmLabel = context.getString(R.string.way_location_off_settings),
                    onConfirm = { openLocationSettings(context) },
                )
                return@collectLatest
            }
            wayThere = WayThere.Finding(target)
            // A fix of the last couple of minutes, or the next one: the map asks for them while it shows.
            val fresh = { fix: Location -> System.currentTimeMillis() - fix.time < WAY_FIX_FRESH_MS }
            val fix = lastFix.value?.takeIf(fresh)
                ?: withTimeoutOrNull(WAY_FIX_WAIT_MS) { snapshotFlow { lastFix.value }.filterNotNull().first(fresh) }
            if (fix == null) {
                wayThere = null
                return@collectLatest noGps()
            }
            val from = LatLon(fix.latitude, fix.longitude)
            val stats = planner.wayTo(from, target.position)
            // Closed meanwhile: it stays closed.
            if (wayThere != WayThere.Finding(target)) return@collectLatest
            if (stats == null && ask.straightIfNone) return@collectLatest straight()
            // One line to the place: the straight one to it goes.
            if (stats != null && goTo?.position == target.position) viewModel.goTo(null)
            wayThere = if (stats != null) {
                WayThere.Found(target, stats)
            } else {
                // Not downloaded where the user is or where they're going: that's why, then.
                WayThere.NotFound(target, notDownloaded = listOf(from, target.position).firstOrNull { RegionGrid.cellAt(it) !in downloadedCells })
            }
            val shown = stats?.dense ?: listOf(from, target.position)
            TrackRepository.bounds(shown)?.let { box ->
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(box.north, box.east, box.south, box.west), WAY_PADDING_PX))
            }
        }
    }
    val lastSignal by viewModel.lastSignal.collectAsStateWithLifecycle()
    val battery by viewModel.battery.collectAsStateWithLifecycle()
    val wet by viewModel.wet.collectAsStateWithLifecycle()
    val sunny by viewModel.sunny.collectAsStateWithLifecycle()
    // The phone's compass while pointing the way: the arrow then points the real way.
    var heading by remember { mutableStateOf<Float?>(null) }
    // The compass strip, whenever the user's position is on the map (not while planning).
    val hudOn by remember { derivedStateOf { showHudCompass && hasLocation && lastFix.value != null && !plan.active } }
    val showAltimeter by viewModel.showAltimeter.collectAsStateWithLifecycle()
    val shownStretch by viewModel.shownStretch.collectAsStateWithLifecycle()
    // How wide the buttons at the top right are: the panels at the top stop short of them.
    var rightColumnWidth by remember { mutableStateOf(0.dp) }
    val localDensity = LocalDensity.current
    // The altimeter, next to the strip, in the same cases (when turned on).
    val altimeterOn by remember { derivedStateOf { showAltimeter && hasLocation && lastFix.value != null && !plan.active } }
    val showLockButton by viewModel.showLockButton.collectAsStateWithLifecycle()
    val sosEnabled by viewModel.sosEnabled.collectAsStateWithLifecycle()
    var libraryOpen by rememberSaveable { mutableStateOf(false) }
    // Bumped by a touch while locked: shows how to unlock for a moment.
    var lockHint by remember { mutableIntStateOf(0) }
    var showLockHint by remember { mutableStateOf(false) }
    LaunchedEffect(lockHint) {
        if (lockHint == 0) return@LaunchedEffect
        showLockHint = true
        delay(LOCK_HINT_MS)
        showLockHint = false
    }
    LaunchedEffect(locked) { if (!locked) showLockHint = false }
    var sosHint by remember { mutableIntStateOf(0) }
    var showSosHint by remember { mutableStateOf(false) }
    LaunchedEffect(sosHint) {
        if (sosHint == 0) return@LaunchedEffect
        showSosHint = true
        kotlinx.coroutines.delay(SOS_HINT_MS)
        showSosHint = false
    }
    // Back would leave the map (or the app) under a wet thumb just the same.
    BackHandler(enabled = locked || overLockScreen) { if (!overLockScreen) lockHint++ }
    LaunchedEffect(autoHide, touches, locked, overLockScreen) {
        controlsHidden = locked || overLockScreen
        if (locked || overLockScreen || !autoHide) return@LaunchedEffect
        delay(HIDE_CONTROLS_MS)
        controlsHidden = true
    }
    var askStop by remember { mutableStateOf(false) }
    val stopAsked by viewModel.stopAsked.collectAsStateWithLifecycle()
    LaunchedEffect(stopAsked) {
        if (!stopAsked) return@LaunchedEffect
        viewModel.stopAsked.value = false
        if (viewModel.recording.value != null) askStop = true
    }
    var askDiscard by remember { mutableStateOf(false) }
    var askName by remember { mutableStateOf(false) }
    var afterPermission by remember { mutableStateOf<AfterPermission?>(null) }
    var routeToFollow by remember { mutableStateOf<SavedTrack?>(null) }
    // A place being created (id "") or edited, and one about to be deleted.
    var placeDraft by remember { mutableStateOf<Place?>(null) }
    var deletingPlace by remember { mutableStateOf<Place?>(null) }
    val unnamedPlace = stringResource(RecordR.string.places_unnamed)
    val haptics = LocalHapticFeedback.current
    val pressRadiusPx = with(LocalDensity.current) { LocalTouch.current.pressRadius.toPx() }
    // "Right under the finger": what a fingertip covers, but never wider than the mode's reach.
    val exactPressPx = with(LocalDensity.current) { minOf(LocalTouch.current.pressRadius, 10.dp).toPx() }
    // Plan handles: the drawn dot plus the mode's reach, never less than a fingertip.
    val handleReach = maxOf(24.dp, LocalTouch.current.pressRadius + 12.dp)
    val handleReachPx = with(LocalDensity.current) { handleReach.toPx() }
    val touchSlopPx = with(LocalDensity.current) { 8.dp.toPx() }
    val currentPlan by rememberUpdatedState(plan)
    val currentLegs by rememberUpdatedState(planLegs)
    val planGestures = remember(handleReachPx) {
        PlanGestures(
            hitPx = handleReachPx,
            slopPx = touchSlopPx,
            onTap = { handle ->
                when (handle) {
                    is PlanHandle.Point -> planner.select(handle.index.takeIf { it != currentPlan.selected })
                    is PlanHandle.Mid -> currentLegs.getOrNull(handle.index)?.let { planner.insert(handle.index, it.middle) }
                }
            },
            onDrag = { handle, at ->
                planPreview = currentPlan.positions.toMutableList().apply {
                    when (handle) {
                        is PlanHandle.Point -> set(handle.index, at)
                        is PlanHandle.Mid -> add(handle.index + 1, at)
                    }
                }
            },
            onDrop = { handle, at ->
                planPreview = null
                if (at != null) {
                    when (handle) {
                        is PlanHandle.Point -> planner.move(handle.index, at)
                        is PlanHandle.Mid -> planner.insert(handle.index, at)
                    }
                }
            },
            // A long press on the start closes the route there: a loop, without aiming.
            onLongPress = { handle ->
                val closed = handle == PlanHandle.Point(0) && planner.closeLoop()
                if (closed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                closed
            },
        )
    }
    // The touch that brings the controls back does nothing else (no pan, no feature sheet).
    var swallowing by remember { mutableStateOf(false) }
    val onMapTouch: (MotionEvent) -> Boolean = { event ->
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // A touch on the map closes the library row, as it would a menu.
            libraryOpen = false
            swallowing = controlsHidden
        }
        val swallow = swallowing
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowing = false
        swallow || planGestures.onTouch(event)
    }
    planGestures.map = map
    planGestures.points = if (plan.active) plan.positions else emptyList()
    planGestures.midpoints = if (plan.active) planLegs.map { it.middle } else emptyList()

    // The user may grant or revoke location in system settings while we're in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasLocation = viewModel.hasLocationPermission() }

    val follow = { if (followMode == FollowMode.Off) followRequest = resumeMode }
    val startRecording = {
        viewModel.startRecording()
        follow()
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocation = viewModel.hasLocationPermission()
        val next = afterPermission
        afterPermission = null
        when {
            !hasLocation -> if (result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
                // Android 12+ lets the user pick "approximate": useless for a hiking track.
                Toast.makeText(context, R.string.location_precise_needed, Toast.LENGTH_LONG).show()
            }
            next == AfterPermission.Record -> startRecording()
            next == AfterPermission.Follow -> follow()
            next == AfterPermission.FollowRoute -> routeToFollow?.let(viewModel::followTrack)
        }
        routeToFollow = null
    }
    val withLocation = { action: AfterPermission, run: () -> Unit ->
        if (hasLocation) {
            run()
        } else {
            afterPermission = action
            val asked = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            // Recording shows a notification; without it Android hides it but records anyway.
            if (action == AfterPermission.Record && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                asked += Manifest.permission.POST_NOTIFICATIONS
            }
            permissions.launch(asked.toTypedArray())
        }
    }
    // Pointing the way needs the position, shown and followed (after the permission, if asked).
    val startGoTo = { target: GoTo ->
        viewModel.goTo(target)
        withLocation(AfterPermission.Follow) { follow() }
    }

    // The bottom bar is drawn over the map, so showing and hiding it never resizes the map.
    // Its last height keeps the buttons above it either way.
    var barHeightPx by remember { mutableIntStateOf(0) }
    val barHeight = with(LocalDensity.current) { barHeightPx.toDp() }

    // For the scale bar and the compass, kept up to date while the map moves.
    var metersPerPx by remember { mutableDoubleStateOf(0.0) }
    var bearing by remember { mutableDoubleStateOf(0.0) }
    var zoom by remember { mutableDoubleStateOf(0.0) }
    // The area in the middle of the map, to tell whether it's downloaded.
    var centreCell by remember { mutableStateOf<RegionCell?>(null) }
    DisposableEffect(map) {
        val m = map ?: return@DisposableEffect onDispose {}
        fun updateCentre() {
            val target = m.cameraPosition.target ?: return
            centreCell = RegionGrid.cellAt(LatLon(target.latitude, target.longitude.coerceIn(-180.0, 180.0)))
        }
        // Rounded: following the user moves the map in small steps, each one ending in "idle",
        // and the exact values, a hair different each time, redrew the whole screen with each.
        val onMove = MapLibreMap.OnCameraMoveListener {
            metersPerPx = roughly(metersPerPixel(m))
            bearing = Math.round(m.cameraPosition.bearing).toDouble()
        }
        val onIdle = MapLibreMap.OnCameraIdleListener {
            metersPerPx = roughly(metersPerPixel(m))
            zoom = Math.round(m.cameraPosition.zoom * 100) / 100.0
            bearing = Math.round(m.cameraPosition.bearing).toDouble()
            updateCentre()
            // Left a few degrees off north: almost certainly meant to be north.
            val exact = m.cameraPosition.bearing
            val off = minOf(exact, 360 - exact)
            if (followMode != FollowMode.Heading && off > 0.0 && off < SNAP_NORTH_DEGREES) {
                m.animateCamera(CameraUpdateFactory.bearingTo(0.0), NORTH_ANIMATION_MS)
            }
        }
        metersPerPx = metersPerPixel(m)
        bearing = m.cameraPosition.bearing
        zoom = m.cameraPosition.zoom
        updateCentre()
        m.addOnCameraMoveListener(onMove)
        m.addOnCameraIdleListener(onIdle)
        onDispose {
            m.removeOnCameraMoveListener(onMove)
            m.removeOnCameraIdleListener(onIdle)
        }
    }

    // Every touch on the screen (map or buttons) restarts the hide timer; nothing is consumed.
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) touches++
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            SentrekMap(
                style = MapStyle.Hiking,
                modifier = Modifier.fillMaxSize(),
                onMapReady = { m, s ->
                    m.cameraPosition = camera
                    // Our own compass (MapCompass) instead, with Trekarta's tap and long press.
                    m.uiSettings.isCompassEnabled = false
                    map = m
                    style = s
                },
                onTouch = onMapTouch,
            )

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .safeTopPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    // Clear of the compass and the map button, with a gap: touching, they
                    // read as one thing and a tap meant for one lands on the other. Measured,
                    // as the buttons' size changes with the touch settings.
                    .padding(end = maxOf(rightColumnWidth - 16.dp, TouchTarget + 8.dp)),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val planRouting by planner.routingLegs.collectAsStateWithLifecycle()
                if (hudOn) HudCompass(heading, lastFix, goTo, Modifier.fillMaxWidth())
                shownStretch?.let { shown ->
                    StretchNote(shown.stretch, onClose = { viewModel.shownStretch.value = null })
                }
                val choices = plan.choices
                if (plan.active && choices != null) {
                    WayChoicePanel(choices, planner::showWay, planner::chooseWay, planner::dismissChoices, Modifier.fillMaxWidth())
                } else if (plan.active) {
                    PlanPanel(planStats, plan.editing?.name, Modifier.fillMaxWidth(), routing = planRouting, onProfilePick = viewModel::pickOnProfile)
                }
                // Where the sun sets for the user: their position, or the map's before a fix.
                val sunPosition = sunHere ?: map?.cameraPosition?.target?.let { LatLon(it.latitude, it.longitude) }
                wayThere?.let { way ->
                    WayTherePanel(
                        way = way,
                        onFollow = follow@{
                            val found = way as? WayThere.Found ?: return@follow
                            val start = {
                                viewModel.followWayThere(found.stats.dense, found.target.name) { ok ->
                                    if (ok) wayThere = null else Toast.makeText(context, R.string.way_follow_failed, Toast.LENGTH_LONG).show()
                                }
                            }
                            val current = followedRoute
                            if (current != null) confirm = FollowConfirmations.switch(context, current.name, found.target.name, start) else start()
                        },
                        onStraightLine = { wayThere = null; startGoTo(way.target) },
                        onClose = { wayThere = null },
                        onDownload = { wayThere = null; onDownloadArea(it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                goTo?.let { target ->
                    GoToPanel(
                        target = target,
                        here = lastFix,
                        heading = heading,
                        mapBearing = bearing,
                        onStop = { viewModel.goTo(null) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (recording != null || followedRoute != null) {
                    TrailCard(
                        recording = recording,
                        following = followedRoute,
                        notes = rememberTrailNotes(
                            battery = battery,
                            arrival = followedRoute?.let { System.currentTimeMillis() + it.remaining.millis },
                            powerMode = powerMode,
                            onStamina = viewModel::setStaminaMode,
                            position = sunPosition,
                            water = followedRoute?.water,
                            wet = wet,
                            sunny = sunny,
                        ),
                        expanded = trailCardExpanded,
                        onExpand = viewModel::setTrailCardExpanded,
                        placesExpanded = followPlacesExpanded,
                        onExpandPlaces = viewModel::setFollowPlacesExpanded,
                        onOpenRoute = {
                            followedRoute?.let {
                                pressed = MapFeatureInfo(name = null, kind = "track", position = LatLng(0.0, 0.0), osmId = null, trackId = it.trackId)
                            }
                        },
                        onStop = { confirm = FollowConfirmations.stop(context, it.name, viewModel::stopFollowing) },
                        routeNote = followedTrack?.note.orEmpty(),
                        routePhotos = followedTrack?.photos.orEmpty(),
                        noteExpanded = followNoteExpanded,
                        onExpandNote = viewModel::setFollowNoteExpanded,
                        onProfilePick = viewModel::pickOnFollowed,
                        sectionFlags = followedRoute?.let { f ->
                            val length = f.profile.lastOrNull()?.first ?: 0.0
                            // Walked the other way: the same spots, measured from the other end; numbers as on the map.
                            sectionFlags(followedSections, f.profile).map { if (f.reversed) length - it else it }
                        }.orEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Top left, under any panel. It stays when the other controls fade out.
                // The height here, small, beside the scale bar: shown with the other controls hidden too.
                if (showScaleBar || altimeterOn) {
                    // The satellite photos are dark: light text, as on the night map.
                    val lightInk = LocalNightMap.current || viewModel.showSatellite.collectAsStateWithLifecycle().value
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (showScaleBar) ScaleBar(metersPerPx, night = lightInk)
                        if (altimeterOn) {
                            val altitude by remember { viewModel.altitude() }.collectAsStateWithLifecycle(initialValue = null)
                            altitude?.let { Altimeter(it, night = lightInk) }
                        }
                    }
                }
                if (slopeTerrain != null && zoom >= MapSlopes.MIN_ZOOM) SlopeLegend()
                // Maps downloading, wherever they were asked for: how far, a tap from Maps.
                // Then, for a moment, how it went.
                DownloadNotes(downloadStatus, downloadOutcome, onOpenMaps)
                // Not downloaded: offline the map has nothing to draw here; online it draws, but
                // without trail difficulty, marked routes, springs and hut details, and nothing
                // else would say so. Only zoomed in to the trails, where those are looked for.
                // A tap opens Maps with this area selected.
                // Not before the downloaded areas are listed, and not for one still downloading:
                // at start, every area looked missing for a moment.
                centreCell?.takeIf { regionsListed && it !in regionStates && (!online || zoom >= DETAILS_ZOOM) }?.let { cell ->
                    val centre = cell.bbox.let { LatLon((it.south + it.north) / 2, (it.west + it.east) / 2) }
                    MapNote(
                        stringResource(if (online) R.string.area_not_downloaded else R.string.offline_area),
                        if (online) SentrekIcons.Download else SentrekIcons.CloudOff,
                        Modifier
                            .heightIn(min = TouchTarget)
                            .clickable(onClickLabel = stringResource(R.string.area_download)) { onDownloadArea(centre) },
                    )
                }
                // A downloaded area without the shown map's own details (pistes, cycle routes):
                // a tap gets them, as for the area itself.
                centreCell?.takeIf { mapKind != MapKind.Hiking && it in downloadedCells && zoom >= DETAILS_ZOOM }?.let { cell ->
                    val extra = regionStates[cell]?.extras?.get(mapKind)
                    val winter = mapKind == MapKind.Winter
                    when {
                        extra == null -> MapNote(
                            stringResource(if (winter) R.string.extra_missing_winter else R.string.extra_missing_cycling),
                            SentrekIcons.Download,
                            Modifier
                                .heightIn(min = TouchTarget)
                                .clickable(enabled = online, onClickLabel = stringResource(R.string.extra_download)) {
                                    viewModel.downloadExtra(cell, mapKind)
                                },
                        )
                        extra == TrailsDownload.Failed -> MapNote(
                            stringResource(if (winter) R.string.extra_failed_winter else R.string.extra_failed_cycling),
                            SentrekIcons.Download,
                            Modifier
                                .heightIn(min = TouchTarget)
                                .clickable(enabled = online) { viewModel.retryExtra(cell) },
                        )
                        // Downloading: the download note above says how far.
                        else -> Unit
                    }
                }
                // No signal: where the last one was, a tap away from "take me there".
                lastSignal?.let { spot ->
                    val signalName = stringResource(R.string.signal_goto_name)
                    if (goTo?.position != spot.position && wayThere?.target?.position != spot.position) {
                        SignalNote(spot, nearHere) {
                            viewModel.wayThereAsked.value = WayAsk(GoTo(signalName, spot.position), straightIfNone = true)
                        }
                    }
                }
            }

            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .onSizeChanged { rightColumnWidth = with(localDensity) { it.width.toDp() } }
                    .safeTopPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MapCompass(
                    bearing = bearing,
                    locked = rotationLocked,
                    onClick = {
                        // Out of heading up too: the map would turn away again at the next fix.
                        if (followMode != FollowMode.Off) {
                            followRequest = FollowMode.North
                        } else {
                            map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), NORTH_ANIMATION_MS)
                        }
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val locked = !rotationLocked
                        viewModel.setRotationLocked(locked)
                        Toast.makeText(context, if (locked) R.string.rotation_locked else R.string.rotation_unlocked, Toast.LENGTH_SHORT).show()
                    },
                    contentDescription = stringResource(R.string.compass_north),
                    longClickLabel = stringResource(if (rotationLocked) R.string.compass_unlock else R.string.compass_lock),
                )
                if (controlsAlpha > 0f) {
                    // Which map is shown, at a glance; the small map in the corner says what the
                    // button is for. Not coloured: that's for things switched on, like following.
                    val (kindIcon, kindName) = when (mapKind) {
                        MapKind.Hiking -> SentrekIcons.Hiking to R.string.map_kind_hiking
                        MapKind.Cycling -> SentrekIcons.Cycling to R.string.map_kind_cycling
                        MapKind.Winter -> SentrekIcons.Skiing to R.string.map_kind_winter
                    }
                    MapButton(
                        icon = kindIcon,
                        contentDescription = stringResource(R.string.map_choose_current, stringResource(kindName)),
                        onClick = { layersOpen = true },
                        modifier = Modifier.alpha(controlsAlpha),
                        badge = SentrekIcons.Map,
                    )
                }

                    // Never forgotten, but small: they change how the whole app behaves. A tap to Settings.
                PowerBadge(powerMode, onOpenSettings)
            }

            // With the controls hidden, GPS trouble must still show.
            if (controlsHidden) {
                GpsIndicator(
                    status = gps.takeIf { hasLocation },
                    timing = gpsTiming,
                    onTurnOn = { openLocationSettings(context) },
                    problemsOnly = true,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = barHeight + 24.dp)
                        .widthIn(max = 240.dp),
                )
            }

            // Map controls stay on the right edge, in the lower half: reachable with the thumb.
            if (controlsAlpha > 0f) Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .alpha(controlsAlpha)
                    .padding(end = 12.dp, bottom = barHeight + 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                // Planning is a mode of its own: a long press on a button says what it does.
                if (plan.active && plan.choiceLeg != null && plan.choices == null) {
                    HintedMapButton(
                        label = stringResource(PlannerR.string.route_other_ways_short),
                        icon = SentrekIcons.AltRoute,
                        contentDescription = stringResource(PlannerR.string.route_other_ways),
                        onClick = planner::findOtherWays,
                    )
                }
                if (plan.active) {
                    HintedMapButton(
                        label = stringResource(PlannerR.string.route_options_short, profileName(plan.options.profile)),
                        icon = SentrekIcons.Tune,
                        contentDescription = stringResource(PlannerR.string.route_options),
                        onClick = { routeOptionsOpen = true },
                    )
                }
                val sectionTarget = plan.sectionTarget
                if (plan.active && sectionTarget != null) {
                    HintedMapButton(
                        label = stringResource(PlannerR.string.plan_section_short),
                        icon = SentrekIcons.Flag,
                        contentDescription = stringResource(PlannerR.string.plan_section),
                        onClick = planner::toggleSection,
                        active = plan.points.getOrNull(sectionTarget)?.sectionEnd == true,
                    )
                }
                if (plan.active && plan.points.size >= 2) {
                    HintedMapButton(
                        label = stringResource(PlannerR.string.plan_reverse_short),
                        icon = SentrekIcons.Reverse,
                        contentDescription = stringResource(PlannerR.string.plan_reverse),
                        onClick = planner::reverse,
                    )
                }
                if (plan.active) {
                    HintedMapButton(
                        label = stringResource(if (plan.followTrails) PlannerR.string.plan_mode_trails else PlannerR.string.plan_mode_straight),
                        icon = SentrekIcons.Tracks,
                        contentDescription = stringResource(PlannerR.string.plan_follow_trails),
                        onClick = planner::toggleTrails,
                        active = plan.followTrails,
                    )
                }
                // Bottom-aligned: a taller label grows upwards and the button stays under the finger.
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showPosition && gps is GpsStatus.Fix) {
                        CoordinatesLabel(viewModel.lastFix, remember { viewModel.barometer() }, Modifier.widthIn(max = 300.dp))
                    } else {
                        GpsIndicator(
                            status = gps.takeIf { hasLocation },
                            timing = gpsTiming,
                            onTurnOn = { openLocationSettings(context) },
                            modifier = Modifier.widthIn(max = 240.dp),
                        )
                    }
                    MapButton(
                        icon = if (followMode == FollowMode.Heading) SentrekIcons.Heading else SentrekIcons.MyLocation,
                        contentDescription = stringResource(
                            when (followMode) {
                                FollowMode.Off -> R.string.my_location
                                FollowMode.North -> R.string.my_location_heading
                                FollowMode.Heading -> R.string.my_location_stop
                            },
                        ),
                        onClick = {
                            showPosition = false
                            when {
                                // Following a position that can't come is pointless: say why (the
                                // reminder itself opens the location settings).
                                hasLocation && gps == GpsStatus.Off -> gpsTiming.remindOff()
                                followMode == FollowMode.Off -> withLocation(AfterPermission.Follow) { follow() }
                                // With rotation locked there is no heading up: straight to off.
                                followMode == FollowMode.North && !rotationLocked -> followRequest = FollowMode.Heading
                                else -> {
                                    resumeMode = FollowMode.North
                                    followRequest = FollowMode.Off
                                    map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), NORTH_ANIMATION_MS)
                                }
                            }
                        },
                        onLongClick = {
                            // Without a fix the GPS label already says why there is no position.
                            if (gps is GpsStatus.Fix) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                showPosition = true
                            }
                        },
                        longClickLabel = stringResource(R.string.my_location_details),
                        interactionSource = locationPress,
                        active = followMode != FollowMode.Off,
                    )
                }
                if (showZoomButtons) {
                    MapButton(
                        icon = SentrekIcons.Plus,
                        contentDescription = stringResource(R.string.zoom_in),
                        onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn()) },
                    )
                    MapButton(
                        icon = SentrekIcons.Minus,
                        contentDescription = stringResource(R.string.zoom_out),
                        onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut()) },
                    )
                }
            }
        }

        // A leg meant to follow paths but drawn straight: no way was found along them. Said
        // over the map, above the bar; with roads avoided, one tap lets the route use them.
        val planBusy by planner.routingLegs.collectAsStateWithLifecycle()
        val unrouted = plan.active && !planBusy && plan.points.size == planLegs.size + 1 &&
            plan.points.drop(1).zip(planLegs).any { (point, leg) -> point.onTrails && !leg.onTrails }
        if (unrouted) {
            NoWayCard(
                avoidRoads = plan.options.avoidRoads,
                onUseRoads = { planner.setOptions(plan.options.copy(avoidRoads = false)) },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = TouchTarget + 24.dp, bottom = barHeight + 12.dp),
            )
        }

        // Bottom left, above the bar, for the first seconds. Clear of the buttons on the right:
        // the credit wraps instead.
        MapCredit(
            Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .padding(start = TouchTarget + 24.dp, end = TouchTarget + 24.dp, bottom = barHeight + 12.dp),
            extra = if (viewModel.showSatellite.collectAsStateWithLifecycle().value) MapSatellite.CREDIT else null,
        )

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { if (it.height > 0) barHeightPx = it.height },
        ) {
            if (plan.active) {
                BottomBar(
                    items = listOf(
                        BarItem(SentrekIcons.Undo, stringResource(PlannerR.string.plan_undo), planner::undo, enabled = plan.canUndo),
                        BarItem(SentrekIcons.Redo, stringResource(PlannerR.string.plan_redo), planner::redo, enabled = plan.canRedo),
                        BarItem(SentrekIcons.Delete, stringResource(PlannerR.string.plan_remove), planner::removePoint, enabled = plan.points.isNotEmpty()),
                        BarItem(SentrekIcons.Close, stringResource(PlannerR.string.plan_close), {
                            // Nothing to lose: an empty plan, or a saved route opened and left as it was.
                            val unchanged = plan.editing != null && !plan.canUndo && !plan.optionsChanged
                            if (plan.points.isEmpty() || unchanged) planner.close() else askPlanDiscard = true
                        }),
                        // Last, at the far right, filled: what the planning is for.
                        BarItem(SentrekIcons.Check, stringResource(PlannerR.string.plan_save), { askPlanName = true }, highlighted = true, enabled = plan.points.size >= 2),
                    ),
                )
            } else AnimatedVisibility(visible = !controlsHidden, enter = fadeIn(), exit = fadeOut()) { Column {
                // Saved: the user's walks, routes and places. Map downloads are under the map
                // button, SOS on the map itself.
                if (libraryOpen) {
                    BottomBar(
                        items = listOf(
                            BarItem(SentrekIcons.Hiking, stringResource(R.string.bar_walks), { libraryOpen = false; onOpenWalks() }),
                            BarItem(SentrekIcons.Tracks, stringResource(R.string.bar_routes), { libraryOpen = false; onOpenRoutes() }),
                            BarItem(SentrekIcons.Place, stringResource(R.string.bar_places), { libraryOpen = false; onOpenPlaces() }),
                        ),
                        edgeToEdge = false,
                    )
                }
                BottomBar(
                items = listOf(
                    BarItem(SentrekIcons.Library, stringResource(R.string.bar_library), { libraryOpen = !libraryOpen }, highlighted = libraryOpen),
                    // While recording, planning can't start anyway: its place goes to pausing,
                    // one tap away and on its own, not inside the Stop dialog.
                    if (recording != null) {
                        val paused = recording?.isPaused == true
                        BarItem(
                            if (paused) SentrekIcons.Record else SentrekIcons.Pause,
                            stringResource(if (paused) R.string.bar_resume else R.string.bar_pause),
                            { libraryOpen = false; if (paused) viewModel.resumeRecording() else viewModel.pauseRecording() },
                            highlighted = paused,
                        )
                    } else {
                        BarItem(SentrekIcons.Plan, stringResource(R.string.bar_plan), {
                            libraryOpen = false
                            val block = planBlock
                            if (block != null) Toast.makeText(context, block.message, Toast.LENGTH_LONG).show() else planner.start()
                        }, dimmed = planBlock != null)
                    },
                    if (recording != null) {
                        BarItem(SentrekIcons.Stop, stringResource(R.string.bar_stop), { askStop = true }, highlighted = recording?.isPaused != true)
                    } else {
                        BarItem(SentrekIcons.Record, stringResource(R.string.bar_record), {
                            // A bumped button mustn't fill the phone with a track nobody meant to record.
                            confirm = Confirmation(
                                title = context.getString(R.string.record_confirm_title),
                                // Texts cost money: said every time, before they start.
                                text = listOfNotNull(
                                    context.getString(R.string.record_confirm_text),
                                    breadcrumbs?.let { (to, minutes) -> context.getString(R.string.record_confirm_breadcrumbs, to, minutes) },
                                ).joinToString("\n\n"),
                                warning = breadcrumbs?.let { context.getString(R.string.settings_breadcrumbs_cost_warning) },
                                confirmLabel = context.getString(R.string.record_confirm),
                                onConfirm = { withLocation(AfterPermission.Record) { startRecording() } },
                            )
                        })
                    },
                    BarItem(SentrekIcons.Search, stringResource(R.string.search_open), { libraryOpen = false; onOpenSearch() }),
                    BarItem(Icons.Filled.Settings, stringResource(R.string.bar_settings), { libraryOpen = false; onOpenSettings() }),
                ),
            ) } }
        }

        if (locked && !overLockScreen) TouchShield(onTouch = { lockHint++ })
        if (overLockScreen) {
            TouchShield(onTouch = {})
            OverLockScreenNote(
                onUnlock = onUnlock,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(horizontal = 12.dp, vertical = 24.dp),
            )
        }
        // Bottom left, where the thumb rests, opposite the map buttons. Shown while locked
        // whatever the setting says: there must always be a way out.
        // SOS above it, red on every map; also while locked, then with a long press.
        val lockShown = locked || (showLockButton && controlsAlpha > 0f)
        val sosShown = sosEnabled && (locked || controlsAlpha > 0f)
        if (!plan.active && !overLockScreen && (lockShown || sosShown)) Column(
            Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .padding(start = 12.dp, end = TouchTarget + 24.dp, bottom = barHeight + 24.dp)
                .alpha(if (locked) 1f else controlsAlpha),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (sosShown) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SosButton(locked = locked, onOpen = onOpenEmergency, onShortPress = { sosHint++ })
                    if (showSosHint) MapNote(stringResource(R.string.sos_locked_hint), SentrekIcons.Lock)
                }
            }
            if (lockShown) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockButton(
                        locked = locked,
                        onLock = { locked = true },
                        onUnlock = { locked = false },
                        onShortPress = { lockHint++ },
                    )
                    if (showLockHint) MapNote(stringResource(R.string.lock_hint), SentrekIcons.Lock)
                }
            }
        }
    }

    DisposableEffect(map) {
        val m = map ?: return@DisposableEffect onDispose {}
        // At most every couple of seconds: following the user, the camera "stops" after each
        // small step, and each report recomposed the whole app. The latest one always goes.
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var pending = false
        val report = Runnable {
            pending = false
            currentOnCameraChange(m.cameraPosition)
        }
        var reportedAt = 0L
        val onIdle = MapLibreMap.OnCameraIdleListener {
            if (pending) return@OnCameraIdleListener
            val wait = CAMERA_REPORT_MS - (android.os.SystemClock.uptimeMillis() - reportedAt)
            if (wait <= 0) {
                reportedAt = android.os.SystemClock.uptimeMillis()
                report.run()
            } else {
                pending = true
                handler.postDelayed({ reportedAt = android.os.SystemClock.uptimeMillis(); report.run() }, wait)
            }
        }
        m.addOnCameraIdleListener(onIdle)
        onDispose {
            m.removeOnCameraIdleListener(onIdle)
            handler.removeCallbacksAndMessages(null)
            if (pending) report.run()
        }
    }

    DisposableEffect(map) {
        val m = map ?: return@DisposableEffect onDispose {}
        val onLongPress = MapLibreMap.OnMapLongClickListener { pressedAt ->
            // While planning, a long press closes the path there, or opens a closed spot again.
            if (planning) {
                val screen = m.projection.toScreenLocation(pressedAt)
                val avoided = planner.state.value.options.avoided
                val near = avoided.indices.minByOrNull { i ->
                    val p = m.projection.toScreenLocation(LatLng(avoided[i].lat, avoided[i].lon))
                    hypot(p.x - screen.x, p.y - screen.y)
                }?.takeIf { i ->
                    val p = m.projection.toScreenLocation(LatLng(avoided[i].lat, avoided[i].lon))
                    hypot(p.x - screen.x, p.y - screen.y) <= pressRadiusPx * 2
                }
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                val at = pressedAt.wrap()
                confirm = if (near != null) {
                    Confirmation(
                        title = context.getString(PlannerR.string.route_allow_title),
                        text = context.getString(PlannerR.string.route_allow_text),
                        confirmLabel = context.getString(PlannerR.string.route_allow_confirm),
                    ) { planner.allow(near) }
                } else {
                    Confirmation(
                        title = context.getString(PlannerR.string.route_avoid_title),
                        text = context.getString(PlannerR.string.route_avoid_text),
                        confirmLabel = context.getString(PlannerR.string.route_avoid_confirm),
                    ) { planner.avoid(LatLon(at.latitude, at.longitude)) }
                }
                return@OnMapLongClickListener true
            }
            val latLng = pressedAt.wrap()
            val info = MapFeatures.at(m, m.projection.toScreenLocation(pressedAt), latLng, pressRadiusPx, exactPressPx)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.searchPin.value = null
            // Nothing there: the spot itself, to go to, save as a place or ask the weather of.
            pressed = (info ?: MapFeatureInfo(name = null, kind = SPOT, position = latLng, osmId = null))
                .copy(protectedAreas = MapFeatures.protectedAreas(m, latLng))
            true
        }
        m.addOnMapLongClickListener(onLongPress)
        val onClick = MapLibreMap.OnMapClickListener { at ->
            if (!planning) return@OnMapClickListener false
            val p = at.wrap()
            planner.add(LatLon(p.latitude, p.longitude))
            true
        }
        m.addOnMapClickListener(onClick)
        onDispose {
            m.removeOnMapLongClickListener(onLongPress)
            m.removeOnMapClickListener(onClick)
        }
    }

    // Position on the map while it's on screen; the GPS is off otherwise (unless recording or
    // following, at the tracking service's slower rate). Covered by another screen, the arrow
    // goes too, and with it the compass and the redraws.
    val markerPower = when (powerMode) {
        PowerMode.Normal -> MapLocation.Power.Normal
        PowerMode.Saver -> MapLocation.Power.Saver
        PowerMode.Stamina -> MapLocation.Power.Minimal
    }
    val gpsMs by viewModel.screenGpsMs.collectAsStateWithLifecycle()
    // Only looking at the map (not following the position, a route or recording): after a
    // while the dot doesn't need a fix every second.
    val browsing = followMode == FollowMode.Off && recording == null && followedRoute == null
    LaunchedEffect(map, style, hasLocation, visible, markerPower, gpsMs, browsing) {
        val m = map ?: return@LaunchedEffect
        val s = style ?: return@LaunchedEffect
        if (!hasLocation) return@LaunchedEffect
        if (!visible) return@LaunchedEffect MapLocation.hide(m)
        MapLocation.activate(context, m, s, markerPower)
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (browsing) {
                withTimeoutOrNull(BROWSING_FAST_MS) { viewModel.locations(gpsMs).collect { MapLocation.update(m, it) } }
                viewModel.locations(maxOf(gpsMs, BROWSING_GPS_MS)).collect { MapLocation.update(m, it) }
            } else {
                viewModel.locations(gpsMs).collect { MapLocation.update(m, it) }
            }
        }
    }

    LaunchedEffect(map, style, hasLocation, followRequest) {
        val m = map ?: return@LaunchedEffect
        val s = style ?: return@LaunchedEffect
        val mode = followRequest ?: return@LaunchedEffect
        if (!hasLocation) return@LaunchedEffect
        MapLocation.activate(context, m, s, markerPower)
        MapLocation.follow(m, mode)
        followRequest = null
    }

    DisposableEffect(map, style, hasLocation) {
        val m = map
        if (m == null || style == null || !hasLocation) return@DisposableEffect onDispose {}
        val stop = MapLocation.observeFollow(m) { mode ->
            // Stopped by a gesture, not by the button: the next tap picks up where it was.
            if (mode == FollowMode.Off && followMode != FollowMode.Off && followRequest != FollowMode.Off) {
                resumeMode = followMode
                viewModel.resumeMode = followMode
            }
            followMode = mode
            viewModel.followMode = mode
        }
        onDispose { stop() }
    }

    // Locked: north up, no turning with two fingers, and no heading-up mode. Heading up turns
    // the map itself, so two fingers can't turn it there either.
    LaunchedEffect(map, rotationLocked, followMode) {
        val m = map ?: return@LaunchedEffect
        m.uiSettings.isRotateGesturesEnabled = !rotationLocked && followMode != FollowMode.Heading
        if (!rotationLocked) return@LaunchedEffect
        if (followMode == FollowMode.Heading) followRequest = FollowMode.North
        if (m.cameraPosition.bearing != 0.0) m.animateCamera(CameraUpdateFactory.bearingTo(0.0), NORTH_ANIMATION_MS)
    }

    LaunchedEffect(map, zoomKeys) {
        val m = map ?: return@LaunchedEffect
        zoomKeys.collect { step ->
            m.animateCamera(if (step > 0) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut())
        }
    }

    LaunchedEffect(map, focus) {
        val m = map ?: return@LaunchedEffect
        val box = focus ?: return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(box.north, box.east, box.south, box.west), 120))
        onFocusDone()
    }

    if (layersOpen) {
        val showDifficulty by viewModel.showDifficulty.collectAsStateWithLifecycle()
        val contours by viewModel.showContoursSetting.collectAsStateWithLifecycle()
        val hillshade by viewModel.showHillshadeSetting.collectAsStateWithLifecycle()
        val slopes by viewModel.showSlopesSetting.collectAsStateWithLifecycle()
        val points by viewModel.showMapPoints.collectAsStateWithLifecycle()
        val grid by viewModel.coordinateGrid.collectAsStateWithLifecycle()
        MapLayersSheet(
            kind = mapKind,
            onKind = viewModel::setMapKind,
            satellite = viewModel.showSatellite.collectAsStateWithLifecycle().value,
            onSatellite = viewModel::setShowSatellite,
            layers = MapLayers(showDifficulty, contours, hillshade, slopes, points, grid),
            onDifficulty = viewModel::setShowDifficulty,
            onContours = viewModel::setShowContours,
            onHillshade = viewModel::setShowHillshade,
            onSlopes = viewModel::setShowSlopes,
            onPoints = viewModel::setShowMapPoints,
            onGrid = viewModel::setCoordinateGrid,
            onDownloadMaps = { layersOpen = false; onOpenMaps() },
            onLegend = { layersOpen = false; legendOpen = true },
            onDismiss = { layersOpen = false },
        )
    }

    if (legendOpen) {
        val showDifficulty by viewModel.showDifficulty.collectAsStateWithLifecycle()
        MapLegendSheet(
            kind = mapKind,
            night = LocalNightMap.current,
            showDifficulty = showDifficulty,
            zoom = zoom,
            elevationUnit = viewModel.units.collectAsStateWithLifecycle().value.elevation,
            onDismiss = { legendOpen = false },
        )
    }

    pressed?.let { info ->
        PressedSheet(
            info = info,
            map = map,
            followedRoute = followedRoute,
            viewModel = viewModel,
            planner = planner,
            onClose = { pressed = null },
            onPlaceDraft = { placeDraft = it },
            onShare = sharing::share,
            onDeletePlace = { deletingPlace = it },
            takeMeThere = { viewModel.wayThereAsked.value = WayAsk(it) },
            followRoute = { track ->
                routeToFollow = track
                withLocation(AfterPermission.FollowRoute) { viewModel.followTrack(track); routeToFollow = null }
            },
            onConfirm = { confirm = it },
            downloaded = RegionGrid.cellAt(LatLon(info.position.latitude, info.position.longitude)) in downloadedCells,
            onDownloadArea = { pressed = null; onDownloadArea(LatLon(info.position.latitude, info.position.longitude)) },
        )
    }

    placeDraft?.let { draft ->
        val isNew = draft.id.isEmpty()
        PlaceDialog(
            title = stringResource(if (isNew) RecordR.string.places_new else RecordR.string.places_edit),
            initial = draft,
            onSave = {
                if (isNew) viewModel.addPlace(it) else viewModel.updatePlace(it)
                placeDraft = null
            },
            onDismiss = { placeDraft = null },
        )
    }
    deletingPlace?.let { place ->
        DeletePlaceDialog(place, onDelete = { viewModel.deletePlace(place); deletingPlace = null }, onDismiss = { deletingPlace = null })
    }

    val current = recording
    if (askStop && current != null) {
        RecordingDialog(
            paused = current.isPaused,
            onPauseResume = {
                askStop = false
                if (current.isPaused) viewModel.resumeRecording() else viewModel.pauseRecording()
            },
            onSave = { askStop = false; askName = true },
            onDiscard = { askStop = false; askDiscard = true },
            onDismiss = { askStop = false },
            onBackToStart = {
                askStop = false
                val name = context.getString(R.string.record_way_back, viewModel.defaultTrackName(current))
                val back = {
                    viewModel.backToStart(name) { ok ->
                        Toast.makeText(context, if (ok) R.string.record_back_started else R.string.record_back_nothing, Toast.LENGTH_SHORT).show()
                    }
                }
                // It takes the place of the route being followed: ask, as for any other switch.
                val followed = followedRoute
                if (followed != null) confirm = FollowConfirmations.switch(context, followed.name, name, back) else back()
            }.takeIf { current.distance >= BACK_TO_START_MIN_M },
        )
    }
    if (askName && current != null) {
        TrackDetailsDialog(
            title = stringResource(R.string.record_save),
            confirmLabel = stringResource(R.string.record_save_confirm),
            initialName = viewModel.defaultTrackName(current),
            initialNote = "",
            initialPhotos = emptyList(),
            onConfirm = { name, note, photos ->
                askName = false
                viewModel.saveRecording(name, note, photos) { saved ->
                    if (saved != null) Toast.makeText(context, context.getString(R.string.record_saved, saved.name), Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { askName = false },
        )
    }
    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.record_discard_title)) },
            text = { Text(stringResource(R.string.record_discard_text)) },
            confirmButton = {
                Button(
                    onClick = { askDiscard = false; viewModel.discardRecording() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.record_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.record_continue)) }
            },
        )
    }

    MapLayerEffects(viewModel, planner, map, style, planPreview, handleReach, goTo, lastFix, visible)
    LaunchedEffect(style, wayThere) {
        val s = style ?: return@LaunchedEffect
        WayThereLayer.sync(s, (wayThere as? WayThere.Found)?.stats?.dense.orEmpty())
    }
    LaunchedEffect(style, shownStretch) {
        val s = style ?: return@LaunchedEffect
        StretchLayer.sync(s, shownStretch?.points.orEmpty())
    }
    LaunchedEffect(map, shownStretch) {
        val m = map ?: return@LaunchedEffect
        val box = shownStretch?.points?.let(TrackRepository::bounds) ?: return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(box.north, box.east, box.south, box.west), WAY_PADDING_PX))
    }
    val profileCursor by viewModel.profileCursor.collectAsStateWithLifecycle()
    LaunchedEffect(style, profileCursor) {
        val s = style ?: return@LaunchedEffect
        ProfileCursorLayer.sync(s, profileCursor)
    }

    if (askPlanName) {
        val edited = remember { planner.editedTrack() }
        TrackDetailsDialog(
            title = stringResource(PlannerR.string.plan_save_title),
            confirmLabel = stringResource(PlannerR.string.plan_save),
            initialName = planner.defaultName(),
            initialNote = edited?.note.orEmpty(),
            initialPhotos = edited?.photos.orEmpty(),
            onConfirm = { name, note, photos ->
                askPlanName = false
                planner.save(name, note, photos) { saved ->
                    Toast.makeText(context, context.getString(PlannerR.string.plan_saved, saved.name), Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { askPlanName = false },
        )
    }
    confirm?.let { ConfirmDialog(it) { confirm = null } }
    ShareDialog(sharing)

    MapReminders(viewModel)

    // Other ways found: the map shows them all.
    val foundWays = plan.choices?.ways
    LaunchedEffect(foundWays) {
        val m = map ?: return@LaunchedEffect
        val all = foundWays?.flatMap { it.leg.points }?.takeIf { it.size >= 2 } ?: return@LaunchedEffect
        val bounds = LatLngBounds.from(all.maxOf { it.lat }, all.maxOf { it.lon }, all.minOf { it.lat }, all.minOf { it.lon })
        // The panel is over the top of the map and the buttons on the right: room for them.
        val d = context.resources.displayMetrics.density
        m.animateCamera(
            CameraUpdateFactory.newLatLngBounds(bounds, (24 * d).toInt(), (WAYS_TOP_DP * d).toInt(), (WAYS_RIGHT_DP * d).toInt(), (120 * d).toInt()),
        )
    }

    if (routeOptionsOpen && plan.active) {
        RouteOptionsSheet(plan.options, planner::setOptions) { routeOptionsOpen = false }
    }

    if (askPlanDiscard) {
        DiscardPlanDialog(
            onDiscard = { askPlanDiscard = false; planner.discard() },
            onDismiss = { askPlanDiscard = false },
        )
    }

    DisposableEffect(map, goTo != null || hudOn, visible, hasLocation) {
        val m = map
        if (m == null || (goTo == null && !hudOn) || !visible) return@DisposableEffect onDispose { heading = null }
        val stop = MapLocation.observeHeading(m) { heading = it }
        onDispose {
            stop()
            heading = null
        }
    }


}

/** What a long press found: a saved place, a track, or a map feature, each with its sheet. */
@Composable
private fun PressedSheet(
    info: MapFeatureInfo,
    map: MapLibreMap?,
    followedRoute: Following?,
    viewModel: HomeViewModel,
    planner: PlannerViewModel,
    onClose: () -> Unit,
    onPlaceDraft: (Place) -> Unit,
    onShare: (Place) -> Unit,
    onDeletePlace: (Place) -> Unit,
    /** The way along the paths to a place, as from search (see WayThere). */
    takeMeThere: (GoTo) -> Unit,
    followRoute: (SavedTrack) -> Unit,
    onConfirm: (Confirmation) -> Unit,
    downloaded: Boolean,
    onDownloadArea: () -> Unit,
) {
    val context = LocalContext.current
    val unnamedPlace = stringResource(RecordR.string.places_unnamed)
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val track = info.trackId?.takeIf { info.kind == "track" }?.let { id -> allTracks.firstOrNull { it.id == id } }
    var editingDetails by remember { mutableStateOf(false) }
    val place = info.placeId?.let(viewModel::place)
    if (place != null) {
        val here = map?.let(MapLocation::lastLocation)
        PlaceSheet(
            place = place,
            distance = here?.let { Geo.distance(LatLon(it.latitude, it.longitude), place.position) },
            onEdit = { onClose(); onPlaceDraft(place) },
            onShare = { onClose(); onShare(place) },
            onDelete = { onClose(); onDeletePlace(place) },
            onDismiss = { onClose() },
            onGoTo = { onClose(); takeMeThere(GoTo(place.name, place.position)) },
            loadWeather = { viewModel.weatherAt(place.position) },
        )
    } else if (track == null) {
        FeatureSheet(
            info,
            onSaveAsPlace = {
                onClose()
                val p = info.position
                onPlaceDraft(Place(
                    id = "",
                    name = info.name ?: info.kind?.takeIf { it != SPOT }?.let { kindName(context, it) } ?: unnamedPlace,
                    kind = PlaceKind.guess(info.kind),
                    position = LatLon(p.latitude, p.longitude, info.tags["ele"]?.toDoubleOrNull()),
                ))
            },
            onGoTo = {
                onClose()
                val p = info.position
                val name = info.name ?: info.kind?.takeIf { it != SPOT }?.let { kindName(context, it) } ?: unnamedPlace
                takeMeThere(GoTo(name, LatLon(p.latitude, p.longitude, info.tags["ele"]?.toDoubleOrNull())))
            },
            onDismiss = { onClose() },
            loadWeather = {
                val p = info.position
                viewModel.weatherAt(LatLon(p.latitude, p.longitude, info.tags["ele"]?.toDoubleOrNull()))
            },
            downloaded = downloaded,
            onDownload = onDownloadArea,
        )
    } else {
        TrackSheet(
            track = track,
            isFollowed = followedRoute?.trackId == track.id,
            onFollow = {
                onClose()
                val start = { followRoute(track) }
                val current = followedRoute
                if (current != null) onConfirm(FollowConfirmations.switch(context, current.name, track.name, start)) else start()
            },
            onStopFollowing = {
                onClose()
                onConfirm(FollowConfirmations.stop(context, track.name, viewModel::stopFollowing))
            },
            onReverse = { onClose(); viewModel.reverseRoute() },
            onColor = { viewModel.setTrackColor(track, it) },
            onHide = {
                onClose()
                if (followedRoute?.trackId == track.id) {
                    onConfirm(FollowConfirmations.hideFollowed(context, track.name) {
                        viewModel.stopFollowing()
                        viewModel.hideTrack(track.id)
                    })
                } else {
                    viewModel.hideTrack(track.id)
                }
            },
            onEdit = if (track.imported) {
                {
                    onClose()
                    planner.editRoute(track) { opened ->
                        val why = planner.blockedBy.value?.message ?: PlannerR.string.plan_busy
                        if (!opened) Toast.makeText(context, why, Toast.LENGTH_LONG).show()
                    }
                }
            } else {
                null
            },
            onDetails = { editingDetails = true },
            onDismiss = { onClose() },
            loadProfile = viewModel::trackProfile,
            loadWeather = { viewModel.trackWeather(track) },
            loadSections = viewModel::trackSections,
            loadLine = viewModel::trackLine,
            onProfilePick = viewModel::pickOnProfile,
            loadPaths = viewModel::trackPaths,
            onShowStretch = { stretch, points ->
                viewModel.shownStretch.value = HomeViewModel.ShownStretch(stretch, points)
                onClose()
            },
        )
        if (editingDetails) {
            TrackDetailsDialog(
                title = stringResource(RecordR.string.tracks_details),
                confirmLabel = stringResource(RecordR.string.places_save),
                initialName = track.name,
                initialNote = track.note,
                initialPhotos = track.photos,
                onConfirm = { name, note, photos -> viewModel.editTrack(track, name, note, photos); editingDetails = false },
                onDismiss = { editingDetails = false },
            )
        }
    }
}

/**
 * The map's own layers kept in step with the app: overlays, contours and slopes, the plan,
 * places, tracks, the recording, the last signal and the way to a place. Apart from the
 * screen's layout, which keeps each part small enough for Android to optimise.
 */
@Composable
private fun MapLayerEffects(
    viewModel: HomeViewModel,
    planner: PlannerViewModel,
    map: MapLibreMap?,
    style: Style?,
    planPreview: List<LatLon>?,
    handleReach: Dp,
    goTo: GoTo?,
    /** The last fix known. */
    lastFix: State<Location?>,
    /** False under another screen: the recording isn't drawn until the map shows again. */
    visible: Boolean,
) {
    val context = LocalContext.current
    val overlays by viewModel.overlays.collectAsStateWithLifecycle()
    val overlaysVersion by viewModel.overlaysVersion.collectAsStateWithLifecycle()
    val showDifficulty by viewModel.showDifficulty.collectAsStateWithLifecycle()
    val rasters by viewModel.rasters.collectAsStateWithLifecycle()
    val slopeTerrain by viewModel.slopeTerrain.collectAsStateWithLifecycle()
    val powerMode by viewModel.powerMode.collectAsStateWithLifecycle()
    val plan by planner.state.collectAsStateWithLifecycle()
    val planLegs by planner.legs.collectAsStateWithLifecycle()
    val lastSignal by viewModel.lastSignal.collectAsStateWithLifecycle()
    val places by viewModel.places.collectAsStateWithLifecycle()
    val shownTracks by viewModel.shownTracks.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()

    val showMapPoints by viewModel.showMapPoints.collectAsStateWithLifecycle()
    val mapKind by viewModel.mapKind.collectAsStateWithLifecycle()
    val extraFiles by viewModel.extraFiles.collectAsStateWithLifecycle()
    val night = LocalNightMap.current
    LaunchedEffect(style, rasters, overlays, overlaysVersion, showDifficulty, showMapPoints, mapKind, extraFiles, night) {
        style?.let {
            MapOverlays.sync(it, rasters, overlays, showDifficulty, mapKind, night)
            // After the overlays, so pistes are drawn over the trails.
            MapExtras.sync(it, mapKind, extraFiles.first, night)
            // After the overlays: their point layers are made anew there.
            MapPoints.show(it, showMapPoints)
        }
    }

    // The coordinate grid: made for the area on screen, again when the map moves past it.
    val grid by viewModel.coordinateGrid.collectAsStateWithLifecycle()
    val showSatellite by viewModel.showSatellite.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    DisposableEffect(map, style, grid, night, showSatellite) {
        val m = map
        val s = style
        if (m == null || s == null) return@DisposableEffect onDispose {}
        // Numbers below the scale bar and the map button, and clear of the screen's left edge.
        val sync = { GridLayer.sync(s, m, grid, night || showSatellite, topPx = GRID_NUMBERS_TOP_DP * density, leftPx = GRID_NUMBERS_LEFT_DP * density) }
        sync()
        if (grid == CoordinateGrid.Kind.Off) return@DisposableEffect onDispose {}
        val onIdle = MapLibreMap.OnCameraIdleListener { if (s.isFullyLoaded) sync() }
        m.addOnCameraIdleListener(onIdle)
        onDispose { m.removeOnCameraIdleListener(onIdle) }
    }

    val contourTerrain by viewModel.contourTerrain.collectAsStateWithLifecycle()
    val elevationUnit = viewModel.units.collectAsStateWithLifecycle().value.elevation
    val nightMap = LocalNightMap.current
    val terrainRetries by viewModel.terrainRetries.collectAsStateWithLifecycle()
    LaunchedEffect(style, showSatellite) {
        style?.let { MapSatellite.sync(it, showSatellite, nightMap) }
    }
    LaunchedEffect(style, contourTerrain, elevationUnit, terrainRetries, showSatellite) {
        style?.let { MapContours.sync(it, contourTerrain, elevationUnit, nightMap, showSatellite) }
    }
    LaunchedEffect(style, slopeTerrain, terrainRetries) {
        style?.let { MapSlopes.sync(it, slopeTerrain, nightMap) }
    }
    LaunchedEffect(style, elevationUnit) {
        style?.let { MapHeights.apply(it, elevationUnit) }
    }
    val showHillshade by viewModel.showHillshade.collectAsStateWithLifecycle()
    LaunchedEffect(style, showHillshade, showSatellite) {
        // The photos have their own shadows.
        style?.let { MapContours.showRelief(it, showHillshade && !showSatellite) }
    }

    val showTrackArrows by viewModel.showTrackArrows.collectAsStateWithLifecycle()
    LaunchedEffect(style, plan, planLegs, planPreview, showTrackArrows) {
        val s = style ?: return@LaunchedEffect
        if (!plan.active) {
            PlanLayers.clear(s)
            return@LaunchedEffect
        }
        val choices = plan.choices?.takeIf { it.ways.isNotEmpty() }
        PlanLayers.syncExtras(s, choices?.ways.orEmpty().map { it.leg.points }, choices?.shown, plan.options.avoided)
        // While dragging, legs that changed are straight until the finger lifts.
        val preview = planPreview
        if (preview != null) {
            PlanLayers.sync(s, preview, preview.zipWithNext { a, b -> planner.knownLeg(a, b, onTrails = true) }, plan.selected, Sections.ends(plan.points), showTrackArrows)
        } else {
            // While choosing, the way looked at is drawn as its leg.
            val legs = choices?.let { c ->
                planLegs.mapIndexed { i, leg -> if (i == c.leg) c.ways.getOrNull(c.shown)?.leg ?: leg else leg }
            } ?: planLegs
            PlanLayers.sync(s, plan.positions, legs, plan.selected, Sections.ends(plan.points), showTrackArrows)
        }
    }

    // Paths to follow come from the map's own tiles, around what is on screen.
    LaunchedEffect(map, style) {
        val m = map ?: return@LaunchedEffect
        val s = style ?: return@LaunchedEffect
        planner.trails = object : TrailSource {
            override suspend fun lines(box: BoundingBox) = MapTrails.lines(s, box)

            override suspend fun areaLines(box: BoundingBox) = withContext(Dispatchers.IO) {
                val files = viewModel.overlays.value
                RegionGrid.cellsIn(box).mapNotNull { files[it.id] }.flatMap { file ->
                    runCatching { file.reader().use { OverlayTrails.read(it, box) } }.getOrDefault(emptyList())
                }
            }

            // MapLibre's "pixels" here are density-independent: the same unit as dp.
            override fun snapRadiusM() =
                m.projection.getMetersPerPixelAtLatitude(m.cameraPosition.target?.latitude ?: 0.0) * handleReach.value
        }
    }

    LaunchedEffect(style, lastSignal) {
        val s = style ?: return@LaunchedEffect
        SignalLayer.sync(context, s, lastSignal?.position)
    }
    val here = lastFix.value?.let { LatLon(it.latitude, it.longitude) }
    LaunchedEffect(style, goTo, here) {
        val s = style ?: return@LaunchedEffect
        GoToLayer.sync(s, here?.takeIf { goTo != null }, goTo?.position)
    }

    val searchPin by viewModel.searchPin.collectAsStateWithLifecycle()
    LaunchedEffect(style, searchPin) {
        style?.let { SearchPin.sync(it, searchPin) }
    }

    LaunchedEffect(style, places) {
        style?.let { PlaceLayers.sync(context, it, places) }
    }

    // A route open in the planner is drawn by the planner: its saved line would show twice.
    val editedId = plan.editing?.id?.takeIf { plan.active }
    LaunchedEffect(style, shownTracks, editedId, showTrackArrows) {
        style?.let {
            val shown = shownTracks.filter { t -> t.id != editedId }
            TrackLayers.syncShown(it, shown, context.getString(R.string.track_start), context.getString(R.string.track_end), showTrackArrows)
        }
    }
    // A few seconds apart is plenty at walking pace, and the newest state is always the one
    // drawn. Not while another screen covers the map: it catches up when shown.
    LaunchedEffect(style, visible) {
        val s = style ?: return@LaunchedEffect
        if (!visible) return@LaunchedEffect
        snapshotFlow { recording?.segments.orEmpty() }.conflate().collect {
            TrackLayers.syncRecording(s, it)
            delay(RECORDING_REDRAW_MS)
        }
    }
}

/** Downloaded maps that failed to update, or are old: said once in a while, never mid-hike. */
@Composable
private fun MapReminders(viewModel: HomeViewModel) {
    val context = LocalContext.current
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val oldMaps by viewModel.oldMaps.collectAsStateWithLifecycle()
    val failingMaps by viewModel.failingMaps.collectAsStateWithLifecycle()
    // "Update" on mobile data the user hasn't allowed: asked once more, as on the Maps screen.
    var askMobile by remember { mutableStateOf(false) }
    val update = {
        if (!viewModel.updateOldMaps()) Toast.makeText(context, R.string.map_reminder_offline, Toast.LENGTH_LONG).show()
    }
    if (askMobile) {
        val confirmation = Confirmation(
            title = stringResource(MapsR.string.mobile_data_title),
            text = stringResource(MapsR.string.mobile_data_text),
            confirmLabel = stringResource(MapsR.string.mobile_data_download),
            onConfirm = update,
        )
        ConfirmDialog(confirmation) { askMobile = false }
        return
    }
    // Not mid-hike: only when nothing is being recorded. Failures first.
    if (failingMaps.isNotEmpty() && recording == null) {
        AlertDialog(
            onDismissRequest = viewModel::failingMapsSeen,
            title = { Text(stringResource(R.string.map_update_failed_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.map_update_failed_text, failingMaps.size, failingMaps.size, RegionState.FAILURES_TO_WARN,
                    ),
                )
            },
            confirmButton = {
                Button(onClick = viewModel::failingMapsSeen, modifier = Modifier.heightIn(min = TouchTarget)) {
                    Text(stringResource(R.string.map_update_failed_ok))
                }
            },
        )
    } else if (oldMaps.isNotEmpty() && recording == null) {
        AlertDialog(
            onDismissRequest = viewModel::snoozeMapReminder,
            title = { Text(stringResource(R.string.map_reminder_title)) },
            text = { Text(stringResource(R.string.map_reminder_text)) },
            confirmButton = {
                Button(
                    onClick = { if (viewModel.onMobileData()) askMobile = true else update() },
                    modifier = Modifier.heightIn(min = TouchTarget),
                ) { Text(stringResource(R.string.map_reminder_update)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::snoozeMapReminder, modifier = Modifier.heightIn(min = TouchTarget)) {
                    Text(stringResource(R.string.map_reminder_later))
                }
            },
        )
    }
}

/** [value] rounded to [decimals] places. */
private fun round(value: Double, decimals: Int): Double {
    val f = 10.0.pow(decimals)
    return kotlin.math.round(value * f) / f
}

/** Where the coordinate grid's numbers go: this far down the screen, and in from its left. */
private const val GRID_NUMBERS_TOP_DP = 130f
private const val GRID_NUMBERS_LEFT_DP = 28f

/** Room above the other ways when the map fits them: the list of ways covers the top. */
private const val WAYS_TOP_DP = 300

/** ...and right of them: the planner's buttons are there. */
private const val WAYS_RIGHT_DP = 110

/** No way along the paths between two points of the plan; [onUseRoads] when roads are avoided. */
@Composable
private fun NoWayCard(avoidRoads: Boolean, onUseRoads: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (avoidRoads) PlannerR.string.plan_no_way_roads else PlannerR.string.plan_no_way),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (avoidRoads) {
                Button(onClick = onUseRoads, modifier = Modifier.heightIn(min = TouchTarget)) {
                    Text(stringResource(PlannerR.string.plan_use_roads))
                }
            }
        }
    }
}
