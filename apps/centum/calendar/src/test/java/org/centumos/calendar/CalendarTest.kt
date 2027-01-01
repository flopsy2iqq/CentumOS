package org.centumos.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class CalendarTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private val day = LocalDate.of(2027, 1, 6)

    private fun event(title: String, from: String, to: String, on: LocalDate = day, until: LocalDate = on) =
        Event(1, on.atTime(LocalTime.parse(from)).atZone(zone).toInstant().toEpochMilli(), until.atTime(LocalTime.parse(to)).atZone(zone).toInstant().toEpochMilli(), title)

    private fun whole(title: String, from: LocalDate, days: Long = 1) =
        Event(2, from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), from.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), title, allDay = true)

    @Test fun months() {
        val page = Grid.month(YearMonth.of(2027, 2), DayOfWeek.MONDAY)
        assertEquals(42, page.size)
        assertEquals(LocalDate.of(2027, 2, 1), page[0])
        assertEquals(LocalDate.of(2027, 1, 31), Grid.month(YearMonth.of(2027, 2), DayOfWeek.SUNDAY)[0])
        assertEquals(LocalDate.of(2027, 1, 4), Grid.week(day, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2027, 1, 3), Grid.week(day, DayOfWeek.SUNDAY))
    }

    @Test fun wholeDaysHaveNoZone() {
        val one = whole("Birthday", day)
        for (place in listOf("America/Los_Angeles", "Europe/Kyiv", "Pacific/Auckland")) {
            assertEquals(day, one.first(ZoneId.of(place)))
            assertEquals(day, one.last(ZoneId.of(place)))
        }
        // Until midnight is still the same day.
        assertEquals(day, event("Party", "20:00", "00:00", until = day.plusDays(1)).last(zone))
    }

    @Test fun longEventsAreOneBar() {
        val bars = Grid.lanes(listOf(event("Lunch", "12:00", "13:00"), whole("Trip", day.minusDays(4), 7), event("Late", "18:00", "19:00"), whole("Next week", day.plusDays(9))), LocalDate.of(2027, 1, 4), 7, zone)
        assertEquals(listOf("Trip", "Lunch", "Late"), bars.map { it.event.title })
        assertEquals(listOf(0, 1, 2), bars.map { it.lane })
        assertEquals(0 to 4, bars[0].from to bars[0].to)
    }

    @Test fun overlappingEventsShareTheWidth() {
        val boxes = Grid.boxes(listOf(event("A", "09:00", "11:00"), event("B", "10:00", "12:00"), event("C", "11:00", "11:30"), event("D", "14:00", "14:05")), day, zone).associateBy { it.event.title }
        assertEquals(listOf(0, 1, 0), listOf("A", "B", "C").map { boxes.getValue(it).column })
        assertEquals(listOf(2, 2, 2, 1), listOf("A", "B", "C", "D").map { boxes.getValue(it).columns })
        assertEquals(25, boxes.getValue("D").let { it.to - it.from })
        // Over midnight: each day gets its part.
        val night = event("Night", "22:00", "06:00", until = day.plusDays(1))
        assertEquals(22 * 60 to 24 * 60, Grid.boxes(listOf(night), day, zone)[0].let { it.from to it.to })
        assertEquals(0 to 6 * 60, Grid.boxes(listOf(night), day.plusDays(1), zone)[0].let { it.from to it.to })
    }

    @Test fun rules() {
        assertEquals(Often.NEVER, Often.of(null, day))
        assertEquals(Often.WEEK, Often.of("FREQ=WEEKLY;WKST=MO;BYDAY=WE", day))
        assertEquals(Often.OTHER, Often.of("FREQ=WEEKLY;BYDAY=MO,WE", day))
        assertEquals(Often.WORK, Often.of(Often.WORK.rule + ";UNTIL=20270301T215959Z", day))
        assertEquals(Often.YEAR, Often.of("FREQ=YEARLY;BYMONTH=1;BYMONTHDAY=6", day))
        for (one in Often.entries - Often.OTHER) assertEquals(one, Often.of(one.rule, day))
        val rule = Often.ending("FREQ=DAILY;COUNT=5", LocalDate.of(2027, 3, 1), false, zone)
        assertEquals("FREQ=DAILY;UNTIL=20270301T215959Z", rule)
        assertEquals(LocalDate.of(2027, 3, 1), Often.until(rule))
        assertEquals("FREQ=DAILY", Often.ending(rule, null, false, zone))
        assertEquals("FREQ=DAILY;UNTIL=20270301", Often.ending(rule, LocalDate.of(2027, 3, 1), true, zone))
    }

    // Wednesday, 6 January 2027, ten past ten
    private val now = ZonedDateTime.of(2027, 1, 6, 10, 10, 0, 0, ZoneId.of("Europe/Kyiv"))
    private fun said(text: String) = Words.read(text, now).let { listOf(it.title, it.day.toString().drop(5), it.from?.toString().orEmpty(), it.to?.toString().orEmpty(), it.rule).joinToString("|") }

    @Test fun english() {
        assertEquals("Dentist|01-07|15:30||", said("dentist tomorrow at 15:30"))
        assertEquals("Call mum|01-06|18:00||", said("Call mum at 6pm"))
        assertEquals("Call mum|01-06|18:00||", said("Call mum 6 pm"))
        assertEquals("Meeting with Bob|01-08|10:00|12:00|", said("Meeting with Bob on Friday from 10 to 12"))
        assertEquals("Party|01-30|||", said("Party January 30"))
        assertEquals("Tea|01-06|12:10||", said("Tea in 2 hours"))
        assertEquals("Holiday in Rome|01-20|||", said("Holiday in Rome in 2 weeks"))
        assertEquals("Swimming|01-12|19:00||FREQ=WEEKLY;BYDAY=TU", said("every tuesday swimming 19:00"))
        // The time is over today.
        assertEquals("Gym|01-07|07:00||", said("gym 7:00"))
    }

    @Test fun russian() {
        assertEquals("Врач|01-07|15:30||", said("Врач завтра в 15:30"))
        assertEquals("Бассейн|01-06|19:00|20:30|FREQ=WEEKLY;BYDAY=WE", said("каждую среду бассейн с 19 до 20:30"))
        assertEquals("Встреча с Олей|01-08|11:00||", said("встреча с Олей в пятницу в 11"))
        assertEquals("День рождения мамы|02-14|||", said("День рождения мамы 14 февраля"))
        assertEquals("Отпуск|01-05|||", said("отпуск 05.01"))
        assertEquals("Таблетки|01-06|||FREQ=DAILY", said("таблетки каждый день"))
        assertEquals("Ужин|01-06|19:00||", said("ужин в 7 вечера"))
        assertEquals("Позвонить|01-06|11:10||", said("позвонить через час"))
        assertEquals("Английский|01-11|18:00||FREQ=WEEKLY;BYDAY=MO", said("английский по понедельникам в 18"))
        assertEquals("Созвон|01-08|10:00|11:00|", said("созвон послезавтра 10-11"))
        // Things that only look like a time or a day.
        assertEquals("Купить 2 литра молока|01-06|||", said("Купить 2 литра молока"))
        assertEquals("Поехать в Киев|01-06|||", said("поехать в Киев"))
        assertEquals("|01-07|||", said("завтра"))
    }

    @Test fun theYearOfADay() {
        assertEquals(2028, Words.read("отпуск 5 января", now).day.year)
        assertEquals(2027, Words.read("отпуск 7 января", now).day.year)
        assertEquals(LocalDate.of(2029, 5, 12), Words.read("свадьба 12.05.2029", now).day)
        assertTrue(Words.read("x завтра", now).named)
        assertFalse(Words.read("x в 15", now).named)
    }

    @Test fun theEndLiesBehindTheStart() {
        val late = Words.read("кино с 23 до 1", now)
        assertEquals(2, late.end(zone).hour - late.begin(zone).hour + 24)
        assertTrue(late.end(zone) > late.begin(zone))
        assertEquals(1, Words.read("x в 15", now).let { it.end(zone).hour - it.begin(zone).hour })
    }

    @Test fun anyTextIsUnderstoodSomehow() {
        val parts = listOf("в", "at", "through", "с", "до", "12", "99:99", "31.02", "-", "10-", "через", "каждый", "in", "5", "пт", "мая", "февраля 31", "every", ",", "pm", "год")
        val random = kotlin.random.Random(3)
        repeat(3000) { Words.read(List(random.nextInt(7)) { parts.random(random) }.joinToString(" "), now).let { it.end(zone) >= it.begin(zone) || error("$it") } }
    }
}
