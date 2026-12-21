package app.sentrek.record

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** The phone's pressure sensor, where there is one. Listened to only while collected. */
@Singleton
class BarometerRepository @Inject constructor(@ApplicationContext context: Context) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_PRESSURE)

    val available: Boolean get() = sensor != null

    /** Air pressure in hPa, about once a second, averaged over a few readings against jitter. */
    fun pressures(): Flow<Double> {
        val s = sensor ?: return emptyFlow()
        val m = manager ?: return emptyFlow()
        return callbackFlow {
            var smoothed = Double.NaN
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val p = event.values.firstOrNull()?.toDouble() ?: return
                    smoothed = if (smoothed.isNaN()) p else smoothed + (p - smoothed) * SMOOTHING
                    trySend(smoothed)
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            m.registerListener(listener, s, PERIOD_US)
            awaitClose { m.unregisterListener(listener) }
        }
    }

    /**
     * One reading, then the sensor goes off again: for a value paced by something else (each
     * GPS fix), not a stream. Null without the sensor, or when it doesn't answer in time.
     */
    suspend fun readOnce(): Double? {
        val s = sensor ?: return null
        val m = manager ?: return null
        return withTimeoutOrNull(READ_TIMEOUT_MS) {
            callbackFlow {
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        event.values.firstOrNull()?.toDouble()?.let { trySend(it) }
                    }

                    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
                }
                m.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL)
                awaitClose { m.unregisterListener(listener) }
            }.first()
        }
    }

    private companion object {
        const val READ_TIMEOUT_MS = 2_000L
        const val PERIOD_US = 1_000_000
        const val SMOOTHING = 0.3
    }
}
