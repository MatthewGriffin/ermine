package chat.stoat.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours

class UpdateTimingTest {
    private val now = 100.hours.inWholeMilliseconds
    private fun ago(hours: Double) = (now - (hours * 3_600_000).toLong()).toString()

    @Test
    fun waitsForThePeriodToPass() {
        assertTrue(isWithin(1.hours, ago(0.0), now))
        assertTrue(isWithin(1.hours, ago(0.9), now))
        assertFalse(isWithin(1.hours, ago(1.0), now))
    }

    @Test
    fun neverWaitsForMissingOrFutureTimes() {
        assertFalse(isWithin(1.hours, null, now))
        assertFalse(isWithin(1.hours, "x", now))
        assertFalse(isWithin(1.hours, ago(-5.0), now))
    }
}
