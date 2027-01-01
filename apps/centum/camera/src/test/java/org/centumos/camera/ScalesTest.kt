package org.centumos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScalesTest {
    private val second = 1_000_000_000L

    @Test fun shutterTimesReadLikeOnACamera() {
        assertEquals("1/60", Scales.shutterName(second / 60))
        assertEquals("1/60", Scales.shutterName(16_666_000))
        assertEquals("1/8000", Scales.shutterName(125_000))
        assertEquals("0.5″", Scales.shutterName(second / 2))
        assertEquals("2″", Scales.shutterName(2 * second))
    }

    @Test fun scalesStayWithinTheSensor() {
        val iso = Scales.iso(100, 1600)
        assertEquals(100, iso.first())
        assertEquals(1600, iso.last())
        assertEquals(iso.sorted(), iso)
        assertEquals(listOf(77), Scales.iso(77, 77))
        assertTrue(Scales.shutter(100_000, second / 2).all { it in 100_000..second / 2 })
        assertEquals(listOf(5L), Scales.shutter(5, 5))
        assertEquals(0f, Scales.focus(10f).first())
        assertEquals(10f, Scales.focus(10f).last())
    }

    @Test fun nearestStepComparesTimesByRatio() {
        val times = Scales.shutter(100_000, second)
        assertEquals(second / 60, times[Scales.nearest(times, second / 61, byRatio = true)])
        assertEquals(1, Scales.nearest(listOf(1f, 2f, 3f), 2.2f))
    }

    @Test fun whiteFollowsTheKnownLamps() {
        val (ax, ay) = Scales.white(2856)
        assertEquals(0.4476, ax, 0.003)
        assertEquals(0.4074, ay, 0.003)
        val (dx, dy) = Scales.white(6504)
        assertEquals(0.3135, dx, 0.003)
        assertEquals(0.3236, dy, 0.003)
    }

    @Test fun warmLightNeedsMoreBlue() {
        val eye = doubleArrayOf(3.2406, -1.5372, -0.4986, -0.9689, 1.8758, 0.0415, 0.0557, -0.2040, 1.0570)
        val warm = Scales.gains(2800, eye)
        val cold = Scales.gains(7500, eye)
        assertTrue(warm[2] > warm[0])
        assertTrue(cold[0] > cold[2])
        assertTrue((warm + cold).all { it in 1f..8f })
    }

    @Test fun aTouchFindsTheSamePlaceOnTheSensor() {
        // The back camera lies on its side: the top of the picture is the left end of the sensor.
        assertEquals(0f to 0.5f, Scales.toSensor(0.5f, 0f, 90, false))
        assertEquals(0.5f to 1f, Scales.toSensor(0f, 0.5f, 90, false))
        // The front camera lies on the other side and shows a mirror.
        assertEquals(1f to 0.5f, Scales.toSensor(0.5f, 0f, 270, true))
        assertEquals(0.5f to 1f, Scales.toSensor(0f, 0.5f, 270, true))
        assertEquals(0.2f to 0.7f, Scales.toSensor(0.2f, 0.7f, 0, false))
    }
}
