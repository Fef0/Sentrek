package app.sentrek.record

import android.content.Context
import android.location.Location
import app.sentrek.feature.record.R
import app.sentrek.geo.LatLon
import app.sentrek.geo.track.StopCheck
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A recording probably forgotten (see StopCheck): a buzz and a notification. Tapping it opens
 * the app asking whether to stop.
 */
@Singleton
class StopReminder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recording: RecordingRepository,
) {
    private var check = StopCheck()
    private var checking: Long? = null

    /** Every fix from [TrackingService], while the reminder is on. */
    fun onLocation(location: Location) {
        val now = recording.state.value ?: return
        if (now.isPaused) return
        // A new recording starts from scratch.
        if (checking != now.startTime) {
            checking = now.startTime
            check = StopCheck()
        }
        val here = runCatching { LatLon(location.latitude, location.longitude) }.getOrNull() ?: return
        val start = now.segments.firstOrNull()?.firstOrNull()
        val speed = if (location.hasSpeed()) location.speed.toDouble() else null
        val reason = check.check(start, here, now.distance, speed, location.time) ?: return
        val text = when (reason) {
            StopCheck.Reason.BackAtStart -> R.string.stop_reminder_start
            StopCheck.Reason.Driving -> R.string.stop_reminder_driving
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.putExtra(EXTRA_ASK_STOP, true)
        TrailAlerts.ring(context, NOTIFICATION_ID, context.getString(R.string.stop_reminder_title), context.getString(text), PATTERN, open)
    }

    companion object {
        /** On the intent that opens the app: ask whether to stop the recording. */
        const val EXTRA_ASK_STOP = "app.sentrek.ASK_STOP"
        private const val NOTIFICATION_ID = 11
        private val PATTERN = longArrayOf(0, 300, 200, 300)
    }
}
