package app.sentrek.emergency

import androidx.compose.ui.res.painterResource
import app.sentrek.geo.route.RoutePlace
import app.sentrek.record.routePlaceLabel
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import app.sentrek.geo.Geo
import kotlinx.coroutines.flow.map
import app.sentrek.record.SignalWatch
import app.sentrek.record.SmsSender
import dagger.hilt.android.qualifiers.ApplicationContext
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.sentrek.R
import app.sentrek.data.DEFAULT_EMERGENCY_NUMBER
import app.sentrek.data.SettingsRepository
import app.sentrek.geo.GridRefs
import app.sentrek.geo.LatLon
import app.sentrek.geo.units.CoordinateFormat
import app.sentrek.geo.units.UnitFormat
import app.sentrek.record.LocationRepository
import app.sentrek.ui.ConfirmDialog
import app.sentrek.ui.Confirmation
import app.sentrek.ui.Format
import app.sentrek.ui.MapButton
import app.sentrek.ui.SentrekIcons
import app.sentrek.ui.TouchTarget
import app.sentrek.ui.EmergencyColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class EmergencyViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val location: LocationRepository,
    settings: SettingsRepository,
    signal: SignalWatch,
    private val nearHuts: NearHuts,
) : ViewModel() {
    /** The huts nearest on foot: null until asked, empty list when there are none. */
    sealed interface Huts {
        data object Finding : Huts
        data class Found(val huts: List<NearHut>) : Huts
    }

    private val _huts = MutableStateFlow<Huts?>(null)
    val huts: StateFlow<Huts?> = _huts

    fun closeHuts() {
        finding?.cancel()
        _huts.value = null
    }

    private var finding: kotlinx.coroutines.Job? = null

    fun findHuts(here: LatLon) {
        if (_huts.value == Huts.Finding) return
        _huts.value = Huts.Finding
        finding = viewModelScope.launch {
            _huts.value = Huts.Found(runCatching { nearHuts.around(here) }.getOrDefault(emptyList()))
        }
    }

    private val permissionChecks = MutableStateFlow(0)

    /** Every second while the screen is open, whatever the power mode: this is when it matters. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val fix: StateFlow<Location?> = permissionChecks
        .flatMapLatest { if (location.hasPermission()) location.locations(FIX_MS) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val smsButton: StateFlow<Boolean> =
        settings.emergencySms.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val number: StateFlow<String> =
        settings.emergencyNumber.stateIn(viewModelScope, SharingStarted.Eagerly, DEFAULT_EMERGENCY_NUMBER)

    val smsTo: StateFlow<String> =
        settings.emergencySmsTo.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** As in the phone's contacts; empty for a number typed in before contacts could be picked. */
    val contactName: StateFlow<String> =
        settings.emergencyContactName.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** The last place with a phone signal, while there is none here. */
    val lastSignal: StateFlow<SignalWatch.Spot?> = signal.state
        .map { s -> s?.last?.takeIf { !s.hasSignal } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun hasPermission() = location.hasPermission()

    /** The SOS text sent by the app: null until tried. */
    private val _sent = MutableStateFlow<SmsResult?>(null)
    val sent: StateFlow<SmsResult?> = _sent

    /** Sends [text] to [to] straight away, without the messaging app. */
    fun send(to: String, text: String) {
        if (_sent.value is SmsResult.Sending) return
        if (SmsSender.airplaneMode(context)) {
            _sent.value = SmsResult.Airplane
            return
        }
        _sent.value = SmsResult.Sending
        SmsSender.send(context, to, text) { ok ->
            _sent.value = if (ok) SmsResult.Sent(System.currentTimeMillis()) else SmsResult.Failed
        }
    }

    fun onPermissionChanged() {
        permissionChecks.value++
    }

    private companion object {
        const val FIX_MS = 1_000L
    }
}

sealed interface SmsResult {
    data object Sending : SmsResult
    data class Sent(val at: Long) : SmsResult
    /** Mostly no signal: nothing left the phone. */
    data object Failed : SmsResult
    /** Airplane mode on: not even tried. */
    data object Airplane : SmsResult
}

/**
 * Where am I, for someone else: big coordinates in every format a rescue service may ask for,
 * and ways to pass them on that need no data connection (a call, an SMS).
 */
@Composable
fun EmergencyScreen(
    onBack: () -> Unit,
    /** Shows the way to a place on the map: the last one with signal. */
    onGoTo: (name: String, position: LatLon) -> Unit,
    viewModel: EmergencyViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val fix by viewModel.fix.collectAsStateWithLifecycle()
    val smsButton by viewModel.smsButton.collectAsStateWithLifecycle()
    val number by viewModel.number.collectAsStateWithLifecycle()
    val smsTo by viewModel.smsTo.collectAsStateWithLifecycle()
    val contactName by viewModel.contactName.collectAsStateWithLifecycle()
    val lastSignal by viewModel.lastSignal.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onPermissionChanged()
    }
    val wide = Modifier.fillMaxWidth().heightIn(min = TouchTarget)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MapButton(SentrekIcons.Back, stringResource(R.string.emergency_back), onBack, Modifier.padding(vertical = 12.dp))
                Text(stringResource(R.string.emergency_title), style = MaterialTheme.typography.headlineMedium)
            }

            // First, and without data: 112 unless the user chose another number in Settings.
            Button(
                onClick = { dial(context, number) },
                // The strongest thing on the screen, on every theme.
                colors = ButtonDefaults.buttonColors(containerColor = EmergencyColors.container, contentColor = EmergencyColors.content),
                modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget * 1.4f),
            ) { Text(stringResource(R.string.emergency_call, number), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }

            // Shelter on foot: a list of its own, the nearest first.
            fix?.let { f ->
                Button(
                    onClick = { viewModel.findHuts(LatLon(f.latitude, f.longitude)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget * 1.2f),
                ) {
                    Icon(painterResource(app.sentrek.core.map.R.drawable.poi_alpine_hut), contentDescription = null, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.emergency_huts), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            val huts by viewModel.huts.collectAsStateWithLifecycle()
            huts?.let { shown ->
                HutsSheet(
                    huts = shown,
                    onGoTo = { name, position -> viewModel.closeHuts(); onGoTo(name, position) },
                    onDismiss = viewModel::closeHuts,
                )
            }

            // No signal: the call above may not get out. Where it last did.
            lastSignal?.let { spot ->
                val here = fix?.let { LatLon(it.latitude, it.longitude) }
                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(spot.time))
                Text(
                    if (here != null) {
                        stringResource(
                            R.string.emergency_last_signal,
                            Format.distance(Geo.distance(here, spot.position)),
                            Format.bearing(Geo.bearing(here, spot.position)),
                            time,
                        )
                    } else {
                        stringResource(R.string.emergency_last_signal_time, time)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val name = stringResource(R.string.signal_goto_name)
                OutlinedButton(onClick = { onGoTo(name, spot.position) }, modifier = wide) {
                    Text(stringResource(R.string.signal_goto))
                }
            }

            val here = fix
            when {
                !viewModel.hasPermission() -> {
                    Text(stringResource(R.string.emergency_no_permission), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                        modifier = wide,
                    ) { Text(stringResource(R.string.emergency_allow)) }
                }
                here == null -> Text(stringResource(R.string.emergency_waiting), style = MaterialTheme.typography.titleMedium)
                else -> {
                    val position = LatLon(here.latitude, here.longitude, LocationRepository.altitude(here))
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Big(stringResource(R.string.emergency_coordinates), decimal(position))
                            Fact(stringResource(R.string.emergency_dms), UnitFormat.coordinates(position.lat, position.lon, CoordinateFormat.DegreesMinutesSeconds))
                            GridRefs.utm(position)?.let { Fact(stringResource(R.string.emergency_utm), it) }
                            Fact(stringResource(R.string.emergency_plus_code), GridRefs.plusCode(position))
                            position.ele?.let { Fact(stringResource(R.string.emergency_altitude), Format.elevation(it)) }
                            if (here.hasAccuracy()) {
                                Fact(stringResource(R.string.emergency_accuracy), "± " + Format.shortDistance(here.accuracy.toDouble()))
                            }
                            Fact(stringResource(R.string.emergency_time), DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(here.time)))
                        }
                    }
                    val message = message(context, position, here)
                    if (smsButton) SmsButton(viewModel, smsTo, contactName.ifBlank { smsTo }, message, wide)
                    OutlinedButton(onClick = { share(context, message) }, modifier = wide) { Text(stringResource(R.string.emergency_share)) }
                    CopyButton(message, wide)
                }
            }
            Text(stringResource(R.string.emergency_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}

/**
 * With a contact set, the app sends the text itself after one "are you sure": no messaging app
 * to go through with cold hands. Without one, or if it can't, the messaging app opens with it.
 */
@Composable
private fun SmsButton(viewModel: EmergencyViewModel, to: String, name: String, message: String, modifier: Modifier) {
    val context = LocalContext.current
    val sent by viewModel.sent.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(message)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.send(to, latest) else sms(context, to, latest)
    }
    Button(
        onClick = { if (to.isEmpty()) sms(context, to, message) else confirming = true },
        enabled = sent != SmsResult.Sending,
        modifier = modifier,
    ) {
        Text(if (to.isEmpty()) stringResource(R.string.emergency_sms) else stringResource(R.string.emergency_sms_to, name))
    }
    when (val s = sent) {
        null -> Unit
        SmsResult.Sending -> Text(stringResource(R.string.emergency_sms_sending), style = MaterialTheme.typography.titleMedium)
        is SmsResult.Sent -> Text(
            stringResource(R.string.emergency_sms_sent, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.at))),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        SmsResult.Airplane ->
            Text(stringResource(R.string.emergency_sms_airplane), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        SmsResult.Failed -> {
            Text(stringResource(R.string.emergency_sms_failed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { sms(context, to, message) }, modifier = modifier) {
                Text(stringResource(R.string.emergency_sms_open))
            }
        }
    }
    if (confirming) {
        ConfirmDialog(
            Confirmation(
                title = stringResource(R.string.emergency_sms_confirm_title, name),
                text = message,
                confirmLabel = stringResource(R.string.emergency_sms_confirm),
                onConfirm = {
                    if (SmsSender.hasPermission(context)) viewModel.send(to, latest) else permission.launch(Manifest.permission.SEND_SMS)
                },
            ),
        ) { confirming = false }
    }
}

@Composable
private fun Big(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
    }
}

private fun decimal(p: LatLon) = String.format(Locale.ROOT, "%.5f, %.5f", p.lat, p.lon)

/** Everything a rescuer needs, readable without any app. */
private fun message(context: Context, p: LatLon, fix: Location): String {
    val lat = String.format(Locale.ROOT, "%.5f", p.lat)
    val lon = String.format(Locale.ROOT, "%.5f", p.lon)
    return listOfNotNull(
        context.getString(R.string.emergency_message_position, decimal(p)),
        fix.accuracy.takeIf { fix.hasAccuracy() }?.let { "± " + Format.shortDistance(it.toDouble()) },
        p.ele?.let { context.getString(R.string.emergency_message_altitude, Format.elevation(it)) },
        GridRefs.utm(p)?.let { "UTM $it" },
        "Plus Code ${GridRefs.plusCode(p)}",
        "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=16/$lat/$lon",
        context.getString(R.string.emergency_message_time, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(fix.time))),
    ).joinToString("\n")
}

/** Opens the dialer with the number typed in: the user still presses call, and no permission is needed. */
private fun dial(context: Context, number: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))) }
        .onFailure { Toast.makeText(context, R.string.emergency_no_app, Toast.LENGTH_LONG).show() }
}

/** An SMS with the position written in: works with no data, only a phone signal. */
private fun sms(context: Context, to: String, text: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(to))).putExtra("sms_body", text)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.emergency_no_app, Toast.LENGTH_LONG).show()
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.emergency_title)))
}

/**
 * Copies [text], and says so on the button itself for a moment ("Copied" with a tick): the
 * system's own notice is small, easy to miss in a hurry, and some phones don't show one.
 */
@Composable
private fun CopyButton(text: String, modifier: Modifier) {
    val context = LocalContext.current
    var copies by remember { mutableIntStateOf(0) }
    LaunchedEffect(copies) {
        if (copies > 0) {
            delay(COPIED_MS)
            copies = 0
        }
    }
    val copied = copies > 0
    OutlinedButton(
        onClick = {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(text, text))
            copies++
        },
        modifier = modifier,
    ) {
        if (copied) {
            Icon(SentrekIcons.Check, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(if (copied) R.string.gps_copied else R.string.emergency_copy))
    }
}

/** How long the copy button says "Copied". */
private const val COPIED_MS = 2_500L

/**
 * The huts and shelters nearest on foot, in a sheet of its own: "finding" for the few seconds
 * it takes, then each with the walk there along the paths, its climb and time. A tap shows
 * the way on the map, ready to follow.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HutsSheet(
    huts: EmergencyViewModel.Huts,
    onGoTo: (name: String, position: LatLon) -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.emergency_huts_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            when (huts) {
                EmergencyViewModel.Huts.Finding -> Row(
                    Modifier.padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.emergency_huts_finding), style = MaterialTheme.typography.bodyLarge)
                }
                is EmergencyViewModel.Huts.Found -> {
                    if (huts.huts.isEmpty()) {
                        Text(stringResource(R.string.emergency_huts_none), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 16.dp))
                    }
                    for (hut in huts.huts) {
                        val name = hut.name ?: stringResource(routePlaceLabel(RoutePlace.Kind.Osm(hut.kind)))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = TouchTarget)
                                .clickable(onClickLabel = stringResource(R.string.feature_go_to)) { onGoTo(name, hut.position) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // As on the map.
                            app.sentrek.home.PlaceBadge(RoutePlace.Kind.Osm(hut.kind), 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                val walk = hut.walk
                                Text(
                                    if (walk != null) {
                                        stringResource(R.string.emergency_huts_walk, Format.distance(walk), Format.elevation(hut.ascent), Format.estimate(hut.millis))
                                    } else {
                                        stringResource(R.string.emergency_huts_no_way, Format.distance(hut.straight))
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(SentrekIcons.ChevronRight, contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}
