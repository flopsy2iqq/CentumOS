package org.centumos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {
    private val ms = 1_000_000L
    private val isos = 100..6400
    private val times = 100_000L..1000 * ms

    private fun light(plan: Plan) = plan.iso.toDouble() * plan.time * plan.minGain

    @Test fun daylightKeepsTheWholeBrightness() {
        val plan = Plan.clean(100, 2 * ms, isos, times)
        assertEquals(100, plan.iso)
        assertEquals(4, plan.frames)
        assertTrue(plan.time < 2 * ms)
        assertEquals(100.0 * 2 * ms, light(plan), 0.02 * 200 * ms)
    }

    @Test fun lampsKeepTheirExposureTime() {
        val plan = Plan.clean(800, 20 * ms, isos, times)
        assertEquals(20 * ms, plan.time)
        assertEquals(800.0 * 20 * ms, light(plan), 0.01 * 16000 * ms)
        assertTrue(plan.frames in 5..Stacks.MOST)
    }

    @Test fun nightHoldsWholeWavesOfTheLamps() {
        val plan = Plan.night(6400, 66 * ms, isos, times)
        assertEquals(100 * ms, plan.time)
        assertTrue(plan.iso <= 3200)
        assertTrue(plan.maxGain > plan.minGain)
        assertTrue(plan.frames <= Stacks.MOST)
    }

    @Test fun aSensorWithShortTimesStaysWithinThem() {
        val plan = Plan.night(6400, 33 * ms, isos, 100_000L..50 * ms)
        assertEquals(50 * ms, plan.time)
    }

    private object Stacks { const val MOST = 15 }
}
