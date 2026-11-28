package io.github.nghorbani.ledbadge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceFactsTest {
    @Test
    fun scrollRatesComeFromTheStopwatchRuns() {
        // 241 columns pass in 46 s at speed 1 and in 12.49 s at speed 5
        assertEquals(241 / 46.0, DeviceFacts.scrollColumnsPerSecond(1).value, 0.05)
        assertEquals(241 / 12.49, DeviceFacts.scrollColumnsPerSecond(5).value, 0.05)
        assertTrue(DeviceFacts.scrollColumnsPerSecond(3).measured)
        assertFalse(DeviceFacts.scrollColumnsPerSecond(4).measured)
        assertFalse(DeviceFacts.scrollColumnsPerSecond(8).measured)
    }

    @Test
    fun ratesRiseWithTheSpeed() {
        for (speed in 2..8) {
            assertTrue(DeviceFacts.scrollColumnsPerSecond(speed).value > DeviceFacts.scrollColumnsPerSecond(speed - 1).value)
            assertTrue(DeviceFacts.framesPerSecond(speed).value > DeviceFacts.framesPerSecond(speed - 1).value)
        }
    }

    @Test
    fun animationTimingIsApproximateUntilTimed() {
        assertTrue((1..8).none { DeviceFacts.framesPerSecond(it).measured })
    }
}
