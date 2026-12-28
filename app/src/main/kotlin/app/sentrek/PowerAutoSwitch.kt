package app.sentrek

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.sentrek.data.AutoPower
import app.sentrek.data.PowerMode
import app.sentrek.data.SettingsRepository
import app.sentrek.record.FollowRepository
import app.sentrek.record.RecordingRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns battery saver, then stamina mode, on by itself as the battery runs down (Settings >
 * Advanced has the levels), and says so in a notification. Plugged in, a mode the app turned on
 * goes off, back to the one chosen by hand; unplugged with the battery still low, it comes on
 * again. A mode turned off by hand stays off until the phone is plugged in. Battery saver also
 * follows the phone's own: on with it, and off with it when that's why it came on. Only while the app is in use (a screen open, a recording or a route
 * followed): closed, the process may linger a while, but the battery isn't watched any more.
 */
@Singleton
class PowerAutoSwitch @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    // Lazy: made after the map engine they need is ready.
    private val recorder: Lazy<RecordingRepository>,
    private val follow: Lazy<FollowRepository>,
) {
    private data class Battery(val percent: Int, val pluggedIn: Boolean, val phoneSaver: Boolean)

    /** Screens started: 0 with the app closed or in the background. */
    private val shown = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(Screens())
        scope.launch {
            val inUse = combine(
                shown.map { it > 0 },
                recorder.get().state.map { it != null },
                follow.get().state.map { it != null },
            ) { open, recording, following -> open || recording || following }.distinctUntilChanged()
            inUse.flatMapLatest { on ->
                if (on) combine(battery(), settings.autoPower) { battery, _ -> battery } else emptyFlow()
                // The settings as they are now: the ones waiting in the flow may be older than
                // what the last check changed.
            }.collect { check(it, settings.autoPower.first()) }
        }
    }

    private inner class Screens : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = shown.update { it + 1 }
        override fun onActivityStopped(activity: Activity) = shown.update { (it - 1).coerceAtLeast(0) }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private suspend fun check(battery: Battery, auto: AutoPower) {
        val mode = auto.mode
        if (auto.turnedOn != null && (battery.pluggedIn || chargedSince(battery, auto))) {
            settings.endAutoMode()
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            return
        }
        if (!auto.enabled) return
        // The phone's battery saver: on its changes only, so a choice made by hand stands.
        // Plugged in it counts as off, like most phones do by themselves.
        val phoneSaver = battery.phoneSaver && !battery.pluggedIn
        if (phoneSaver != auto.phoneSaverSeen) {
            settings.setPhoneSaverSeen(phoneSaver)
            when {
                phoneSaver && mode == PowerMode.Normal -> {
                    settings.startAutoMode(PowerMode.Saver, byPhone = true)
                    notify(R.string.auto_saver_title, context.getString(R.string.auto_saver_phone_text))
                }
                !phoneSaver && auto.saverByPhone -> {
                    settings.endAutoMode()
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
                }
            }
            return
        }
        val staminaLow = auto.staminaAt > 0 && !battery.pluggedIn && battery.percent <= auto.staminaAt
        val saverLow = auto.saverAt > 0 && !battery.pluggedIn && battery.percent <= auto.saverAt
        // Armed again once above the level (or plugged in), so the next time down counts.
        if (!staminaLow && !auto.staminaArmed) settings.setAutoArmed(stamina = true, armed = true)
        if (!saverLow && !auto.saverArmed) settings.setAutoArmed(stamina = false, armed = true)

        if (staminaLow && auto.staminaArmed) {
            settings.setAutoArmed(stamina = true, armed = false)
            if (mode != PowerMode.Stamina) {
                settings.startAutoMode(PowerMode.Stamina)
                notify(R.string.auto_stamina_title, context.getString(R.string.auto_stamina_text, battery.percent))
            }
        } else if (saverLow && auto.saverArmed) {
            settings.setAutoArmed(stamina = false, armed = false)
            // Stamina mode already does more.
            if (mode == PowerMode.Normal) {
                settings.startAutoMode(PowerMode.Saver)
                notify(R.string.auto_saver_title, context.getString(R.string.auto_saver_text, battery.percent))
            }
        }
    }

    /** Charged while the app was closed: unplugged now, but above the level the mode came on at. */
    private fun chargedSince(battery: Battery, auto: AutoPower): Boolean = when (auto.turnedOn) {
        PowerMode.Stamina -> battery.percent > auto.staminaAt + SLACK_PERCENT
        PowerMode.Saver -> !auto.saverByPhone && battery.percent > auto.saverAt + SLACK_PERCENT
        else -> false
    }

    /** The battery level, whether it's plugged in and the phone's battery saver, as they change. */
    private fun battery(): Flow<Battery> = callbackFlow {
        val power = context.getSystemService(PowerManager::class.java)
        var last: Intent? = null
        fun send() {
            last?.let(::read)?.let { trySend(it.copy(phoneSaver = power?.isPowerSaveMode == true)) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) last = intent
                send()
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) }
        // Sticky: the current battery state comes back at once.
        last = ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        send()
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    private fun read(intent: Intent): Battery? {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        // Not the charging status: phones that stop at 80% are plugged in but not charging.
        val pluggedIn = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return Battery(level * 100 / scale, pluggedIn, phoneSaver = false)
    }

    private fun notify(title: Int, text: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.auto_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_battery)
            .setContentTitle(context.getString(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private companion object {
        const val CHANNEL_ID = "power"

        /** One at a time: stamina mode replaces the battery saver notice. */
        const val NOTIFICATION_ID = 3

        /** Battery readings wobble by a point: this much above the level counts as charged. */
        const val SLACK_PERCENT = 2
    }
}
