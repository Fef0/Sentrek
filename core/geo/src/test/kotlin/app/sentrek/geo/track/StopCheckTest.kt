package app.sentrek.geo.track

import app.sentrek.geo.Geo
import app.sentrek.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StopCheckTest {
    private val start = LatLon(46.0, 11.0)
    private fun at(metres: Double) = Geo.destination(start, 90.0, metres)

    @Test
    fun `says once when a walk comes back to the start`() {
        val check = StopCheck()
        assertNull(check.check(start, at(10.0), 10.0, 1.2, 0))
        assertNull(check.check(start, at(800.0), 800.0, 1.2, 1_000))
        assertEquals(StopCheck.Reason.BackAtStart, check.check(start, at(20.0), 1_600.0, 1.2, 2_000))
        assertNull(check.check(start, at(5.0), 1_620.0, 1.2, 3_000))
    }

    @Test
    fun `a short stroll back to the start says nothing`() {
        val check = StopCheck()
        check.check(start, at(300.0), 300.0, 1.2, 0)
        assertNull(check.check(start, at(10.0), 600.0, 1.2, 1_000))
    }

    @Test
    fun `says once after three minutes at car speed`() {
        val check = StopCheck()
        assertNull(check.check(start, at(5_000.0), 5_000.0, 15.0, 0))
        assertNull(check.check(start, at(6_000.0), 6_000.0, 15.0, 120_000))
        assertEquals(StopCheck.Reason.Driving, check.check(start, at(7_000.0), 7_000.0, 15.0, 180_000))
        assertNull(check.check(start, at(8_000.0), 8_000.0, 15.0, 400_000))
    }

    @Test
    fun `slowing down starts the count again`() {
        val check = StopCheck()
        check.check(start, at(5_000.0), 5_000.0, 15.0, 0)
        check.check(start, at(5_100.0), 5_100.0, 1.0, 100_000)
        assertNull(check.check(start, at(6_000.0), 6_000.0, 15.0, 200_000))
        assertNull(check.check(start, at(7_000.0), 7_000.0, 15.0, 300_000))
    }
}
