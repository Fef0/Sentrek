package app.sentrek.geo.track

import app.sentrek.geo.Geo
import app.sentrek.geo.LatLon

/**
 * Tells when a recording was probably forgotten: the walk came back to where it started, or
 * the phone has been moving at car speed for a while. Each says so once per recording.
 */
class StopCheck {
    enum class Reason { BackAtStart, Driving }

    private var leftStart = false
    private var startSaid = false
    private var fastSince: Long? = null
    private var drivingSaid = false

    /**
     * A fix [here] at [time] (ms), [walked] metres into the recording that began at [start];
     * [speed] in m/s, null when the GPS doesn't give one.
     */
    fun check(start: LatLon?, here: LatLon, walked: Double, speed: Double?, time: Long): Reason? {
        if (speed != null) {
            when {
                speed >= CAR_SPEED -> if (fastSince == null) fastSince = time
                speed < WALK_SPEED -> fastSince = null
            }
        }
        val since = fastSince
        if (!drivingSaid && since != null && time - since >= DRIVING_MS) {
            drivingSaid = true
            return Reason.Driving
        }
        if (start == null) return null
        val away = Geo.distance(start, here)
        if (away > LEFT_M) leftStart = true
        if (!startSaid && leftStart && walked >= MIN_WALK_M && away <= BACK_M) {
            startSaid = true
            return Reason.BackAtStart
        }
        return null
    }

    companion object {
        /** Further than this from the start, the walk has really left it. */
        const val LEFT_M = 200.0

        /** This close to the start again counts as back. */
        const val BACK_M = 50.0

        /** A short stroll back to the car park isn't a finished walk. */
        const val MIN_WALK_M = 1_000.0

        /** About 25 km/h: faster than anyone walks or runs downhill for long. */
        const val CAR_SPEED = 7.0

        /** About 15 km/h: below it, the fast stretch is over (a bend, a stop). */
        const val WALK_SPEED = 4.0

        const val DRIVING_MS = 3 * 60_000L
    }
}
