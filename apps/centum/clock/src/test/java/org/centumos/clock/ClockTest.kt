package org.centumos.clock

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import kotlin.math.abs

class ClockTest {
    private fun time(text: String) = ZonedDateTime.parse("$text[Europe/Berlin]")
    private val friday = time("2027-01-01T12:00:00+01:00")

    @Test fun onceRingsTodayOrTomorrow() {
        assertEquals(time("2027-01-01T12:01:00+01:00"), Alarm(1, 12, 1).next(friday))
        // The same minute is over already.
        assertEquals(time("2027-01-02T12:00:00+01:00"), Alarm(1, 12, 0).next(friday))
        assertNull(Alarm(1, 12, 1, on = false).next(friday))
    }

    @Test fun daysOfTheWeek() {
        assertEquals(time("2027-01-04T07:00:00+01:00"), Alarm(1, 7, 0, days = 31).next(friday))
        assertEquals(time("2027-01-08T07:00:00+01:00"), Alarm(1, 7, 0, days = 1 shl 4).next(friday))
        assertEquals(time("2027-01-01T13:00:00+01:00"), Alarm(1, 13, 0, days = 1 shl 4).next(friday))
    }

    @Test fun skippingLeavesOutExactlyOne() {
        val alarm = Alarm(1, 7, 0, days = 127)
        val first = alarm.planned(friday)
        val skipped = alarm.copy(skip = first.toInstant().toEpochMilli())
        assertEquals(first.plusDays(1), skipped.next(friday))
        assertEquals(first.plusDays(2), skipped.next(first.plusDays(1)))
        // The only day of a week, skipped, comes back a week later.
        val weekly = Alarm(1, 13, 0, days = 1 shl 4)
        assertEquals(time("2027-01-08T13:00:00+01:00"), weekly.copy(skip = weekly.planned(friday).toInstant().toEpochMilli()).next(friday))
    }

    @Test fun aPauseComesFirstEvenWhenTheAlarmIsOff() {
        val later = friday.plusMinutes(9)
        assertEquals(later.toInstant(), Alarm(1, 7, 0, on = false, later = later.toInstant().toEpochMilli()).next(friday)!!.toInstant())
    }

    @Test fun theNightWhenTheClocksChange() {
        // 2:30 does not exist in this night, and the alarm rings all the same.
        assertEquals(time("2027-03-28T03:30:00+02:00").toInstant(), Alarm(1, 2, 30).next(time("2027-03-28T01:00:00+01:00"))!!.toInstant())
        // Seven stays seven.
        assertEquals(time("2027-03-28T07:00:00+02:00"), Alarm(1, 7, 0).next(time("2027-03-27T22:00:00+01:00")))
        // 2:30 comes twice in the autumn, and the alarm rings once.
        val autumn = Alarm(1, 2, 30, days = 127)
        val first = autumn.next(time("2027-10-31T01:00:00+02:00"))!!
        assertEquals(time("2027-11-01T02:30:00+01:00"), autumn.next(first))
    }

    @Test fun whatIsLeft() {
        assertEquals(Triple(0, 7, 30), Alarm.until(friday, friday.plusHours(7).plusMinutes(30)))
        assertEquals(Triple(0, 0, 1), Alarm.until(friday, friday.plusSeconds(5)))
        assertEquals(Triple(2, 1, 0), Alarm.until(friday, friday.plusDays(2).plusHours(1)))
    }

    @Test fun nothingIsLostInTheStore() {
        val alarm = Alarm(3, 6, 45, 31, true, "Работа", "content://a", 60, false, 5, true, 7, 8, 2)
        assertEquals(alarm, Alarm.of(JSONObject(alarm.json().toString())))
        val timer = Timer(4, 60_000, "Чай", 5, 6)
        assertEquals(timer, Timer.of(JSONObject(timer.json().toString())))
    }

    @Test fun laps() {
        assertEquals(listOf(1000L, 500L, 2000L), Laps.split(listOf(1000, 1500, 3500)))
        assertEquals("1:01:01", ClockActivity.length(3_661_000))
        assertEquals("0:09", ClockActivity.length(9_999))
    }

    @Test fun melodiesAreLoudAndHaveNoSeam() {
        for (melody in listOf(Tone.morning(), Tone.done())) {
            assertTrue(melody.maxOf { abs(it.toInt()) } in 29_000..32_000)
            // The jump from the last to the first sample is no larger than a usual step plus the start of a strike.
            assertTrue(abs(melody.last() - melody.first()) < 2500)
        }
        assertEquals(1f, Rise.volume(1f), 0.001f)
        assertEquals(0.02f, Rise.volume(0f), 0.001f)
    }
}
