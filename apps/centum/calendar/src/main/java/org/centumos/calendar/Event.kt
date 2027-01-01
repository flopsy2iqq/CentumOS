package org.centumos.calendar

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** One appearance of an event. An event that repeats has many of them with the same [id]. */
data class Event(
    val id: Long, val begin: Long, val end: Long, val title: String, val place: String = "", val color: Int = 0, val allDay: Boolean = false,
    val calendar: Long = 0, val repeats: Boolean = false, val declined: Boolean = false, val writable: Boolean = true,
) {
    /** Whole days have no time zone: a birthday is the same day everywhere. */
    private fun zone(own: ZoneId) = if (allDay) ZoneOffset.UTC else own

    fun first(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(zone(zone)).toLocalDate()

    /** An event that ends at midnight does not reach into the next day. */
    fun last(zone: ZoneId): LocalDate = Instant.ofEpochMilli(maxOf(begin, end - 1)).atZone(zone(zone)).toLocalDate()

    fun on(day: LocalDate, zone: ZoneId) = day >= first(zone) && day <= last(zone)
}

object Grid {
    /** Six weeks, so that the page never jumps. */
    fun month(month: YearMonth, start: DayOfWeek): List<LocalDate> {
        val first = week(month.atDay(1), start)
        return List(42) { first.plusDays(it.toLong()) }
    }

    fun week(day: LocalDate, start: DayOfWeek): LocalDate = day.minusDays(((day.dayOfWeek.value - start.value + 7) % 7).toLong())

    data class Bar(val event: Event, val from: Int, val to: Int, val lane: Int)

    /** Puts the events of [count] days from [start] into lanes, so that a long one is a single bar. */
    fun lanes(events: List<Event>, start: LocalDate, count: Int, zone: ZoneId): List<Bar> {
        val taken = ArrayList<BooleanArray>()
        return events.map { Triple(it, it.first(zone), it.last(zone)) }
            .filter { (_, a, b) -> b >= start && a < start.plusDays(count.toLong()) }
            .sortedWith(compareBy<Triple<Event, LocalDate, LocalDate>> { it.second }.thenByDescending { ChronoUnit.DAYS.between(it.second, it.third) }.thenByDescending { it.first.allDay }.thenBy { it.first.begin }.thenBy { it.first.title })
            .map { (event, a, b) ->
                val from = ChronoUnit.DAYS.between(start, a).toInt().coerceAtLeast(0)
                val to = ChronoUnit.DAYS.between(start, b).toInt().coerceAtMost(count - 1)
                var lane = taken.indexOfFirst { row -> (from..to).none { row[it] } }
                if (lane < 0) { lane = taken.size; taken += BooleanArray(count) }
                for (i in from..to) taken[lane][i] = true
                Bar(event, from, to, lane)
            }
    }

    data class Box(val event: Event, /** In minutes of the day. */ val from: Int, val to: Int, val column: Int, val columns: Int)

    /** Events of one day that overlap stand side by side, and only those share the width. */
    fun boxes(events: List<Event>, day: LocalDate, zone: ZoneId): List<Box> {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        fun minute(time: Long) = ((time - start) / 60_000).toInt().coerceIn(0, 24 * 60)
        val sorted = events.filter { !it.allDay && it.on(day, zone) }.map { Triple(it, minute(it.begin), minute(it.end)) }
            // A short event still needs room for its name.
            .map { (event, a, b) -> Triple(event, minOf(a, 24 * 60 - 25), maxOf(b, minOf(a, 24 * 60 - 25) + 25)) }
            .sortedWith(compareBy({ it.second }, { -it.third }))
        val out = ArrayList<Box>()
        var group = ArrayList<Box>()
        var ends = ArrayList<Int>()
        fun close() {
            out += group.map { it.copy(columns = ends.size) }
            group = ArrayList()
            ends = ArrayList()
        }
        for ((event, a, b) in sorted) {
            if (group.isNotEmpty() && ends.all { it <= a }) close()
            var column = ends.indexOfFirst { it <= a }
            if (column < 0) { column = ends.size; ends += b } else ends[column] = b
            group += Box(event, a, b, column, 0)
        }
        close()
        return out
    }
}

/** How often an event comes back. Everything else that a calendar of the network may say is kept as it is. */
enum class Often(val rule: String) {
    NEVER(""), DAY("FREQ=DAILY"), WORK("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"), WEEK("FREQ=WEEKLY"), TWO_WEEKS("FREQ=WEEKLY;INTERVAL=2"), MONTH("FREQ=MONTHLY"), YEAR("FREQ=YEARLY"), OTHER("?");

    companion object {
        private val names = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
        fun day(day: DayOfWeek) = names[day.value - 1]

        private fun parts(rule: String) = rule.removePrefix("RRULE:").split(';').filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=').uppercase() }

        fun of(rule: String?, start: LocalDate): Often {
            if (rule.isNullOrEmpty()) return NEVER
            val parts = parts(rule) - "UNTIL" - "COUNT" - "WKST"
            val own = parts.filterNot { (key, value) ->
                // "Every Monday" for an event that starts on a Monday is just "every week".
                key == "INTERVAL" && value == "1" || key == "BYDAY" && value == day(start.dayOfWeek) && parts["FREQ"] == "WEEKLY" || key == "BYMONTHDAY" && value == start.dayOfMonth.toString() && parts["FREQ"] == "MONTHLY" ||
                    parts["FREQ"] == "YEARLY" && (key == "BYMONTHDAY" && value == start.dayOfMonth.toString() || key == "BYMONTH" && value == start.monthValue.toString())
            }
            return entries.firstOrNull { it != NEVER && it != OTHER && parts(it.rule) == own } ?: OTHER
        }

        fun until(rule: String?): LocalDate? = parts(rule.orEmpty())["UNTIL"]?.take(8)?.takeIf { it.length == 8 }?.let { runCatching { LocalDate.of(it.take(4).toInt(), it.substring(4, 6).toInt(), it.takeLast(2).toInt()) }.getOrNull() }

        /** The same rule with another last day. The last day itself still counts. */
        fun ending(rule: String, last: LocalDate?, allDay: Boolean, zone: ZoneId): String {
            val bare = rule.split(';').filterNot { it.startsWith("UNTIL", true) || it.startsWith("COUNT", true) }.joinToString(";")
            if (last == null || bare.isEmpty()) return bare
            val end = if (allDay) "%04d%02d%02d".format(last.year, last.monthValue, last.dayOfMonth)
            else last.atTime(23, 59, 59).atZone(zone).withZoneSameInstant(ZoneOffset.UTC).let { "%04d%02d%02dT%02d%02d%02dZ".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute, it.second) }
            return "$bare;UNTIL=$end"
        }
    }
}

/** An event in words: "dentist tomorrow at 15:30", "каждую среду бассейн с 19 до 20:30". */
object Words {
    data class Said(val title: String, val day: LocalDate, val from: LocalTime?, val to: LocalTime?, val days: Int = 1, val rule: String = "", /** Whether the words name a day at all. */ val named: Boolean = false) {
        fun begin(zone: ZoneId): ZonedDateTime = day.atTime(from ?: LocalTime.MIDNIGHT).atZone(zone)
        fun end(zone: ZoneId): ZonedDateTime = if (from == null) day.plusDays(days.toLong()).atStartOfDay(zone) else {
            val end = day.atTime(to ?: from.plusHours(1)).atZone(zone)
            if (end > begin(zone)) end else end.plusDays(1)
        }
    }

    private val weekdays = listOf(
        "monday mon понедельник понедельникам пн", "tuesday tue вторник вторникам вт", "wednesday wed среда среду средам ср", "thursday thu четверг четвергам чт",
        "friday fri пятница пятницу пятницам пт", "saturday sat суббота субботу субботам сб", "sunday sun воскресенье воскресеньям вс",
    ).map { it.split(' ') }
    private val months = listOf(
        "january jan января янв", "february feb февраля фев", "march mar марта мар", "april apr апреля апр", "may мая май", "june jun июня июн",
        "july jul июля июл", "august aug августа авг", "september sep sept сентября сен", "october oct октября окт", "november nov ноября ноя", "december dec декабря дек",
    ).map { it.split(' ') }
    private val minutes = setOf("minute", "minutes", "min", "минуту", "минуты", "минут", "мин")
    private val hours = setOf("hour", "hours", "h", "час", "часа", "часов", "ч")
    private val daysWords = setOf("day", "days", "день", "дня", "дней")
    private val weeksWords = setOf("week", "weeks", "неделю", "недели", "недель")
    private val monthsWords = setOf("month", "months", "месяц", "месяца", "месяцев")

    private fun time(word: String, loose: Boolean): LocalTime? {
        Regex("""(\d{1,2})[:.](\d{2})(am|pm)?""").matchEntire(word)?.let { match ->
            val (h, m, half) = match.destructured
            // "12.05" may be a day as well, so a dot counts only after a word like "at".
            if ('.' in word && !loose) return null
            return clock(h.toInt(), m.toInt(), half)
        }
        Regex("""(\d{1,2})(am|pm)""").matchEntire(word)?.let { return clock(it.groupValues[1].toInt(), 0, it.groupValues[2]) }
        return if (loose) word.toIntOrNull()?.let { clock(it, 0, "") } else null
    }

    private fun clock(h: Int, m: Int, half: String): LocalTime? {
        val hour = when { half == "pm" && h < 12 -> h + 12; half == "am" && h == 12 -> 0; else -> h }
        return if (hour in 0..23 && m in 0..59) LocalTime.of(hour, m) else null
    }

    fun read(text: String, now: ZonedDateTime): Said {
        val raw = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val low = raw.map { it.lowercase().trim(',', ';', '!') }
        val used = BooleanArray(raw.size)
        fun word(i: Int) = low.getOrNull(i)?.takeUnless { used[i] }
        fun use(vararg at: Int) = at.forEach { used[it] = true }
        var day: LocalDate? = null
        var from: LocalTime? = null
        var to: LocalTime? = null
        var rule = ""
        val today = now.toLocalDate()
        fun next(target: DayOfWeek) = today.plusDays(((target.value - today.dayOfWeek.value + 7) % 7).toLong())
        fun weekday(word: String?) = word?.let { one -> weekdays.indexOfFirst { one in it } }?.takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) }
        fun before(i: Int, vararg words: String) = if (i > 0 && word(i - 1) in words) use(i - 1) else Unit

        // "every ..." first, because it contains the words of a day.
        for (i in low.indices) {
            val one = word(i) ?: continue
            if (one in setOf("every", "каждый", "каждую", "каждое", "каждые")) {
                val other = word(i + 1)
                val target = weekday(other)
                val new = when {
                    target != null -> { day = next(target); "FREQ=WEEKLY;BYDAY=" + Often.day(target) }
                    other in daysWords -> Often.DAY.rule
                    other in weeksWords -> Often.WEEK.rule
                    other in monthsWords -> Often.MONTH.rule
                    other in setOf("year", "год") -> Often.YEAR.rule
                    else -> ""
                }
                if (new.isNotEmpty()) { rule = new; use(i, i + 1) }
            } else if (one == "по" && weekday(word(i + 1)) != null && low[i + 1].endsWith("м")) {
                val target = weekday(word(i + 1))!!
                day = next(target)
                rule = "FREQ=WEEKLY;BYDAY=" + Often.day(target)
                use(i, i + 1)
            } else if (one in setOf("daily", "ежедневно")) { rule = Often.DAY.rule; use(i) }
            else if (one in setOf("weekly", "еженедельно")) { rule = Often.WEEK.rule; use(i) }
            else if (one in setOf("yearly", "ежегодно")) { rule = Often.YEAR.rule; use(i) }
        }

        // "in 2 hours", "через 3 дня", "через час"
        for (i in low.indices) if (word(i) in setOf("in", "через")) {
            val number = word(i + 1)?.toLongOrNull()
            val at = if (number != null) i + 2 else i + 1
            val unit = word(at) ?: continue
            val n = number ?: 1
            if (number == null && word(i) == "in") continue
            when (unit) {
                in minutes -> now.plusMinutes(n)
                in hours -> now.plusHours(n)
                else -> null
            }?.let { moment -> day = moment.toLocalDate(); from = moment.toLocalTime().withSecond(0).withNano(0) }
                ?: when (unit) { in daysWords -> today.plusDays(n); in weeksWords -> today.plusWeeks(n); in monthsWords -> today.plusMonths(n); else -> null }?.let { day = it } ?: continue
            use(*(i..at).toList().toIntArray())
        }

        // "from 10 to 12", "с 19 до 20:30", "10-12", "10:00-11:30"
        for (i in low.indices) {
            val one = word(i) ?: continue
            if (one in setOf("from", "с") && word(i + 2) in setOf("to", "till", "until", "до")) {
                val (a, b) = time(word(i + 1).orEmpty(), true) to time(word(i + 3).orEmpty(), true)
                if (a != null && b != null) { from = a; to = b; use(i, i + 1, i + 2, i + 3) }
            } else Regex("""([\d:]{1,5}(?:am|pm)?)[-–—]([\d:]{1,5}(?:am|pm)?)""").matchEntire(one)?.let { match ->
                val (a, b) = time(match.groupValues[1], true) to time(match.groupValues[2], true)
                if (a != null && b != null) { from = a; to = b; before(i, "at", "в"); use(i) }
            }
        }

        // Days
        for (i in low.indices) {
            val one = word(i) ?: continue
            if (one in setOf("today", "сегодня")) { day = today; use(i) }
            else if (one in setOf("tomorrow", "завтра")) { day = today.plusDays(1); use(i) }
            else if (one == "послезавтра") { day = today.plusDays(2); use(i) }
            else if (Regex("""\d{1,2}[./]\d{1,2}([./]\d{2,4})?""").matches(one) && !(i > 0 && word(i - 1) in setOf("at", "в"))) {
                val (d, m, y) = one.split('.', '/').map(String::toInt) + 0
                val year = if (y == 0) null else if (y < 100) 2000 + y else y
                runCatching { LocalDate.of(year ?: today.year, m, d) }.getOrNull()?.let { found -> day = if (year == null && found < today) found.plusYears(1) else found; before(i, "on", "в"); use(i) }
            } else if (day == null && weekday(one) != null && (one.length > 2 || i > 0 && word(i - 1) in setOf("в", "во", "on") || raw.size < 5) && one != "sun" && one != "ср.") {
                // The name of today means the day in a week.
                day = next(weekday(one)!!).let { if (it == today) it.plusWeeks(1) else it }
                before(i, "on", "в", "во", "this", "next")
                use(i)
            } else {
                val month = months.indexOfFirst { one in it } + 1
                if (month > 0) {
                    val (at, number) = listOf(i - 1, i + 1).map { it to word(it)?.toIntOrNull() }.firstOrNull { it.second in 1..31 } ?: continue
                    val year = word(maxOf(i, at) + 1)?.toIntOrNull()?.takeIf { it in 1970..2100 }
                    runCatching { LocalDate.of(year ?: today.year, month, number!!) }.getOrNull()?.let { found ->
                        day = if (year == null && found < today) found.plusYears(1) else found
                        before(minOf(i, at), "on")
                        use(i, at)
                        if (year != null) use(maxOf(i, at) + 1)
                    }
                }
            }
        }

        // "at 15", "в 15:30", "15:30", "3pm", "3 pm"
        if (from == null) for (i in low.indices) {
            val one = word(i) ?: continue
            val half = word(i + 1)?.takeIf { it in setOf("am", "pm") }.orEmpty()
            if (one in setOf("at", "в", "во")) {
                val next = word(i + 2)?.takeIf { it in setOf("am", "pm") }.orEmpty()
                val found = time(word(i + 1).orEmpty() + next, true) ?: continue
                from = found
                use(i, i + 1)
                if (next.isNotEmpty()) use(i + 2)
                // "в 9 утра", "в 7 вечера"
                val part = word(i + 2)
                if (part in setOf("утра", "дня", "вечера", "ночи")) { if (part in setOf("дня", "вечера") && found.hour < 12) from = found.plusHours(12); use(i + 2) } else if (part in hours) use(i + 2)
                break
            }
            val found = time(one + half, false) ?: continue
            from = found
            use(i)
            if (half.isNotEmpty()) use(i + 1)
            break
        }

        val title = raw.filterIndexed { i, _ -> !used[i] }.joinToString(" ").trim(' ', ',', ';', '-').replaceFirstChar(Char::uppercaseChar)
        // A time that is over today means tomorrow.
        val date = day ?: if (from != null && from!! <= now.toLocalTime()) today.plusDays(1) else today
        return Said(title, date, from, to, 1, rule, named = day != null)
    }
}
