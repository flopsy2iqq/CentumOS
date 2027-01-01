package org.centumos.clock

import android.app.AlarmManager
import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/** Lets alarms really ring. */
class RingTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext
    private val store = Store(context)

    private fun until(what: String, seconds: Int, good: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (!good()) {
            assertTrue(what, SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(100)
        }
    }

    private fun now(alarm: Alarm) {
        store.put(alarm)
        // A pause that ends in two seconds is the shortest way to a real alarm.
        Plan.set(context, alarm)
    }

    private fun clean() {
        tools.runOnMainSync { RingService.running?.stop() }
        store.alarms.forEach { Plan.drop(context, it) }
        store.timers.forEach { Plan.set(context, it.copy(end = 0)) }
        store.alarms = emptyList()
        store.timers = emptyList()
    }

    @Test fun anAlarmRingsPausesRingsAgainAndStops() {
        clean()
        val next = ZonedDateTime.now().plusHours(5)
        now(Alarm(1, next.hour, next.minute, days = 127, later = System.currentTimeMillis() + 2000, pause = 1))
        assertNotNull("the phone knows the next alarm", context.getSystemService(AlarmManager::class.java).nextAlarmClock)
        until("it does not ring", 15) { RingService.ring?.alarm?.id == 1 }
        tools.runOnMainSync { RingService.running!!.later(false) }
        assertNull(RingService.ring)
        val pause = store.alarm(1)!!.later - System.currentTimeMillis()
        assertTrue("the pause is $pause ms", pause in 50_000..61_000)

        now(store.alarm(1)!!.copy(later = System.currentTimeMillis() + 2000))
        until("it does not ring again", 15) { RingService.ring?.alarm?.id == 1 }
        tools.runOnMainSync { RingService.running!!.stop() }
        val after = store.alarm(1)!!
        assertEquals(0, after.later)
        assertTrue("tomorrow is lost", after.on)
        assertEquals(after.planned(ZonedDateTime.now()).toInstant().toEpochMilli(), context.getSystemService(AlarmManager::class.java).nextAlarmClock.triggerTime)
        clean()
    }

    @Test fun anAlarmForOnceTurnsItselfOff() {
        clean()
        now(Alarm(2, 3, 3, sound = "content://nobody/nothing", later = System.currentTimeMillis() + 2000))
        until("a lost melody keeps it silent", 15) { RingService.ring?.alarm?.id == 2 }
        tools.runOnMainSync { RingService.running!!.stop() }
        assertEquals(false, store.alarm(2)!!.on)
        clean()
    }

    @Test fun aTimerRingsAndCanGoOn() {
        clean()
        val timer = Timer(3, 2000, end = System.currentTimeMillis() + 2000)
        store.put(timer)
        Plan.set(context, timer)
        until("the timer does not ring", 15) { RingService.ring?.timer?.id == 3 }
        context.startService(Intent(context, RingService::class.java).setAction(RingService.LATER))
        until("one more minute", 5) { RingService.ring == null }
        assertTrue(store.timers.single().end - System.currentTimeMillis() in 50_000..61_000)
        clean()
    }
}
