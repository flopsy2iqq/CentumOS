package org.centumos.centum

import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.centumos.centum.core.Drain
import org.centumos.centum.core.Phone
import org.centumos.centum.core.Programs
import org.centumos.centum.core.Wifi
import org.centumos.centum.ui.Places
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the pages of the settings read and change, on a real Android. */
class PagesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun wait(what: String, seconds: Int = 20, until: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (!until()) { assertTrue(what, SystemClock.elapsedRealtime() < end); SystemClock.sleep(400) }
    }

    @Test fun pagesExist() {
        val missing = Places.all.filter { !it.exists(context) }.map { it.id }
        Log.i("CentumTest", "no such page here: $missing")
        // The emulator has no Google services and no equalizer.
        assertEquals(emptyList<String>(), missing - setOf("google", "equalizer", "print", "dream", "sim", "hotspot"))
    }

    @Test fun numbers() {
        val phone = Phone.read(context)
        assertTrue(phone.memoryUsed in 1 until phone.memory)
        assertTrue(phone.storageUsed in 1 until phone.storage)
        assertTrue(Phone.battery(context).percent in 1..100)
        Log.i("CentumTest", "battery eaters: ${Drain.read().take(4)}")
    }

    @Test fun appsCanBeFrozenAndLimited() {
        Programs.grants(context)
        val all = Programs.read(context)
        assertTrue(all.size > 20)
        val own = all.first { it.name == context.packageName }
        wait("no sizes") { Programs.measured(context, own).size > 100_000 }
        assertTrue(Programs.fixed(own, context))
        assertTrue(all.filter { it.name == "com.android.systemui" }.all { Programs.fixed(it, context) })
        val one = all.first { it.visible && !Programs.fixed(it, context) && it.name != "com.android.dialer" }
        Log.i("CentumTest", "testing with ${one.name}")
        fun frozen() = Programs.read(context).first { it.name == one.name }.frozen
        assertTrue(Programs.freeze(one.name, true).ok)
        assertTrue(frozen())
        assertTrue(Programs.freeze(one.name, false).ok)
        assertFalse(frozen())
        for (mode in Programs.Background.entries + Programs.Background.NORMAL) {
            val output = Programs.background(one.name, mode)
            assertTrue(output.text, output.ok)
            assertEquals(mode, Programs.background(context, one.name))
        }
        val cache = Programs.clearCache(one.name)
        assertTrue(cache.text, cache.ok)
        assertFalse(cache.text, "Error" in cache.text || "Unknown" in cache.text)
    }

    @Test fun rightsCanBeGivenAndTaken() {
        fun info(name: String) = context.packageManager.getPackageInfo(name, PackageManager.GET_PERMISSIONS)
        val (name, right) = Programs.read(context).filter { it.visible && it.name != context.packageName }.firstNotNullOf { one ->
            // Android keeps some rights of its own apps fixed, so look for one that moves.
            Programs.rights(info(one.name)).entries.firstOrNull { (right, on) ->
                Programs.right(info(one.name), right, !on)
                Programs.rights(info(one.name))[right] == !on
            }?.let { one.name to it.key }
        }
        val now = Programs.rights(info(name)).getValue(right)
        Programs.right(info(name), right, !now)
        assertEquals(!now, Programs.rights(info(name))[right])
        Log.i("CentumTest", "$right of $name went and came")
    }

    @Test fun wifiGoesAndComes() {
        wait("no network") { Wifi.read()!!.name != null }
        val air = Wifi.read(scan = true)!!
        Log.i("CentumTest", "networks: ${air.networks}")
        val here = air.networks.first { it.here }
        assertNotNull(here.id)
        assertTrue(Wifi.switch(false).ok)
        wait("does not go off") { !Wifi.read()!!.on }
        assertTrue(Wifi.switch(true).ok)
        wait("does not come back", 40) { Wifi.read()!!.name == here.name }
        val output = Wifi.connect(here.id!!)
        assertTrue(output.text, output.ok)
        wait("does not connect again", 40) { Wifi.read()!!.name == here.name }
    }
}
