package com.kaagaz.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanMetricsTest {
    @Test
    fun preservesBothEndpointsOfTheSupportedBatteryScale() {
        assertEquals(0, batteryPercentage(0))
        assertEquals(56, batteryPercentage(56))
        assertEquals(100, batteryPercentage(100))
    }

    @Test
    fun hidesUnsupportedAndOutOfRangeBatteryValues() {
        for (reading in listOf(Int.MIN_VALUE, -1, 101, Int.MAX_VALUE)) {
            assertNull(batteryPercentage(reading))
        }
    }
}
