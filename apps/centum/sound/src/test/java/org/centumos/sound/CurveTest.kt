package org.centumos.sound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CurveTest {
    private val flat = List(10) { 0f }

    @Test fun theCurveGoesThroughThePoints() {
        val gains = listOf(3f, -2f, 0f, 5f, 5f, -12f, 12f, 1f, 0f, -4f)
        Curve.BANDS.forEachIndexed { i, hz -> assertEquals(gains[i], Curve.at(gains, hz.toFloat()), 0.01f) }
        // Between the points it stays between their values.
        for (i in 0 until Curve.FINE) assertTrue(Curve.at(gains, Curve.centre(i)) in -12.01f..12.01f)
        assertEquals(3f, Curve.at(gains, 20f), 0.01f)
        assertEquals(-4f, Curve.at(gains, 20000f), 0.01f)
    }

    @Test fun narrowBandsCoverWhatEarsHear() {
        assertEquals(20000f, Curve.edge(Curve.FINE - 1), 1f)
        assertTrue((1 until Curve.FINE).all { Curve.edge(it) > Curve.edge(it - 1) })
        assertTrue((0 until Curve.FINE).all { Curve.centre(it) < Curve.edge(it) })
    }

    @Test fun peaksMakeTheWholeQuieter() {
        assertEquals(0f, Curve.quieter(Curve.whole(Profile())), 0f)
        val loud = Curve.whole(Profile(gains = flat.toMutableList().also { it[2] = 8f }))
        assertTrue(Curve.quieter(loud) in -8f..-6.5f)
        assertEquals(0f, Curve.quieter(Curve.whole(Profile(gains = List(10) { -6f }))), 0f)
    }

    @Test fun readsGraphicFiles() {
        val curve = Curve.parse("GraphicEQ: 20 -1.0; 100 -1.0; 1000 5.0; 10000 -1.0; 20000 -1.0")!!
        val peak = curve.indices.maxBy { curve[it] }
        assertTrue(Curve.centre(peak) in 850f..1150f)
        assertEquals(0f, curve.average().toFloat(), 0.01f)
        assertNull(Curve.parse("GraphicEQ: 20 1"))
        assertNull(Curve.parse("GraphicEQ: what; is this"))
        assertNull(Curve.parse("a letter to my grandmother"))
    }

    @Test fun readsParametricFiles() {
        val text = """
            Preamp: -6.2 dB
            Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.41
            Filter 2: ON LSC Fc 105 Hz Gain -4.0 dB Q 0.70
            Filter 3: ON HSC Fc 10000 Hz Gain 3.0 dB Q 0.70
        """.trimIndent()
        val curve = Curve.parse(text)!!
        fun at(hz: Float) = curve[(0 until Curve.FINE).minBy { abs(Curve.centre(it) - hz) }]
        assertEquals(6f, at(1000f) - at(300f), 1.2f)
        assertEquals(-4f, at(25f) - at(300f), 0.9f)
        assertEquals(3f, at(19000f) - at(4000f), 1.2f)
        assertNull(Curve.parse("Filter 1: ON PK Fc 1000 Hz Gain 600 dB Q 1"))
    }

    @Test fun profilesSurviveSaving() {
        val profile = Profile(listOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f, 10f), List(Curve.FINE) { it / 10f }, "HD 600", -0.5f, 6, true)
        val back = Profile.of(JSONObject(profile.json().toString()))!!
        assertEquals(profile.copy(correction = null), back.copy(correction = null))
        back.correction!!.zip(profile.correction!!).forEach { (a, b) -> assertEquals(b, a, 0.001f) }
    }

    @Test fun brokenProfilesAreRefused() {
        assertNull(Profile.of(JSONObject("{}")))
        assertNull(Profile.of(JSONObject("""{"gains":[1,2]}""")))
        assertNull(Profile.of(JSONObject("""{"gains":["a","b","c","d","e","f","g","h","i","j"]}""")))
        assertEquals(12f, Profile.of(JSONObject("""{"gains":[90,0,0,0,0,0,0,0,0,0],"boost":99}"""))!!.gains[0], 0f)
        assertEquals(12, Profile.of(JSONObject("""{"gains":[0,0,0,0,0,0,0,0,0,0],"boost":99}"""))!!.boost)
    }

    @Test fun balanceOnlyTakesAway() {
        assertEquals(0f, Tuner.side(0f), 0f)
        assertEquals(0f, Tuner.side(1f), 0f)
        assertEquals(-6f, Tuner.side(-0.5f), 0.1f)
        assertTrue(Tuner.side(-1f) <= -59f)
    }
}
