package com.kypopete.portcall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityTest {
    private val quality = Quality()
    private fun readings(count: Int, kbps: Double, loss: Double = 0.0, struggling: Boolean = false) =
        repeat(count) { quality.reading(kbps, loss, struggling) }

    @Test fun oneBadMomentChangesNothing() {
        readings(1, 100.0); readings(1, 3000.0); readings(1, 100.0)
        assertEquals(0, quality.step)
    }

    @Test fun shrinksQuicklyAndGrowsBackSlowly() {
        readings(2, 300.0)
        assertEquals(2, quality.step)
        assertTrue(quality.weak)
        readings(3, 3000.0)
        assertEquals(2, quality.step)
        readings(5, 3000.0)
        assertEquals(0, quality.step)
    }

    @Test fun lossCountsEvenWithRoom() {
        readings(2, 3000.0, loss = 0.2)
        assertEquals(1, quality.step)
    }

    @Test fun doesNotGoBackToASizeThePortalCantManage() {
        readings(2, 3000.0, struggling = true)
        readings(20, 3000.0)
        assertEquals(1, quality.step)
        assertFalse(quality.weak)
    }

    @Test fun stopsAtTheSmallest() {
        readings(30, 10.0)
        assertEquals(Quality.STEPS.lastIndex, quality.step)
    }

    /** Each size must be able to earn the next one up, or the picture would stay small for good. */
    @Test fun everyStepCanGrow() {
        for (i in 1..Quality.STEPS.lastIndex) assertTrue(Quality.STEPS[i].kbps * 1.4 > Quality.STEPS[i - 1].up)
    }
}
