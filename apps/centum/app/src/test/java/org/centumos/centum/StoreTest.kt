package org.centumos.centum

import org.centumos.centum.core.AndroidSetting
import org.centumos.centum.core.ChargePlan
import org.centumos.centum.core.LineageSetting
import org.centumos.centum.core.ListMember
import org.centumos.centum.core.Load
import org.centumos.centum.core.Nodes
import org.centumos.centum.core.Overlay
import org.centumos.centum.core.PrivateDns
import org.centumos.centum.core.ResourceUnit
import org.centumos.centum.core.Table
import org.centumos.centum.core.ThemeField
import org.centumos.centum.core.Wear
import org.centumos.centum.core.quote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTest {
    @Test
    fun quotingKeepsTheValueInOnePiece() = assertEquals("'a'\\''b \$c'", quote("a'b \$c"))

    @Test
    fun unsetSettingIsDeletedOnRestore() {
        val store = AndroidSetting(Table.GLOBAL, listOf("a", "b"))
        assertEquals(listOf("settings put global a '0.5'", "settings put global b '0.5'"), store.write("0.5", listOf(null, "1")))
        assertEquals(listOf("settings delete global a", "settings put global b '1'"), store.restore(listOf(null, "1"), listOf("0.5", "0.5")))
    }

    @Test
    fun lineageSettingGoesThroughItsProvider() = assertEquals(
        listOf("content insert --uri content://lineagesettings/system --bind name:s:x --bind value:s:'2'"),
        LineageSetting(Table.SYSTEM, "x").write("2", listOf(null)),
    )

    @Test
    fun otherServicesStayInTheList() {
        val store = ListMember(Table.SECURE, "s", "me/.S", ":")
        assertEquals("settings put secure s 'other/.A:me/.S'", store.write("1", listOf("other/.A")).first())
        assertEquals("settings put secure s 'other/.A'", store.write("0", listOf("other/.A:me/.S")).first())
        assertEquals("settings delete secure s", store.write("0", listOf("me/.S")).first())
        assertEquals("0", store.value(listOf(null)))
    }

    @Test
    fun firstHiddenIconKeepsTheIconsAndroidHidesItself() {
        val store = ListMember(Table.SECURE, "icon_blacklist", "nfc", ",", unset = listOf("rotate", "headset"))
        assertEquals("settings put secure icon_blacklist 'rotate,headset,nfc'", store.write("1", listOf(null)).first())
    }

    @Test
    fun themeKeepsForeignFields() {
        val store = ThemeField(listOf("style"), mapOf("source" to "preset"))
        val raw = listOf("""{"font":"x","source":"home"}""")
        val written = JSONObject(store.write("CALM", raw).first().substringAfter("packages '").removeSuffix("'"))
        assertEquals("x", written.getString("font"))
        assertEquals("CALM", written.getString("style"))
        assertEquals("preset", written.getString("source"))
        val back = JSONObject(store.restore(store.original(raw), listOf(written.toString())).first().substringAfter("packages '").removeSuffix("'"))
        assertTrue(back.similar(JSONObject(raw.first())))
    }

    @Test
    fun dnsServerIsSetBeforeTheMode() {
        assertEquals(
            listOf("settings put global private_dns_specifier 'dns.quad9.net'", "settings put global private_dns_mode 'hostname'"),
            PrivateDns.write("dns.quad9.net", listOf(null, null)),
        )
        assertEquals("dns.quad9.net", PrivateDns.value(listOf("hostname", "dns.quad9.net")))
        assertEquals("off", PrivateDns.value(listOf("off", "dns.quad9.net")))
    }

    @Test
    fun overlayValuesUseTheAndroidEncoding() {
        assertEquals("0x05 0x5001", ResourceUnit.DP.encode(80))
        assertEquals("0x05 0xe02", ResourceUnit.SP.encode(14))
        assertEquals("0x10 0x3", ResourceUnit.INTEGER.encode(3))
        assertEquals(
            listOf(
                "cmd overlay fabricate --target t --name centum_x_0 t:dimen/r 0x05 0x101",
                "cmd overlay enable --user 0 com.android.shell:centum_x_0",
            ),
            Overlay("x", "t", ResourceUnit.DP, listOf("r")).write("1", listOf(null)),
        )
    }

    @Test
    fun missingKernelFilesAreNotRestored() {
        val store = Nodes("m", mapOf("a" to mapOf("/x" to "1", "/y" to "2")))
        assertEquals(listOf("[ ! -w /y ] || echo '7' > /y"), store.restore(store.original(listOf(null, null, "7")), emptyList()))
    }

    @Test
    fun chargingStopsAtTheLimitAndStartsAgainLower() {
        fun pause(level: Int, paused: Boolean, heat: Int = 300, limit: Int = 80, cool: Boolean = false, plugged: Boolean = true) =
            ChargePlan.pause(plugged, level, heat, limit, cool, paused)
        assertFalse(pause(79, paused = false))
        assertTrue(pause(80, paused = false))
        assertTrue(pause(76, paused = true))
        assertFalse(pause(75, paused = true))
        assertFalse(pause(100, paused = false, limit = 100))
        assertFalse(pause(90, paused = true, plugged = false))
        assertTrue(pause(50, paused = false, heat = 430, cool = true))
        assertTrue(pause(50, paused = true, heat = 400, cool = true))
        assertFalse(pause(50, paused = true, heat = 390, cool = true))
        assertFalse(pause(50, paused = false, heat = 450))
    }

    @Test
    fun loadUsesTheLastMeasurement() {
        val top = "Tasks: 9 total\n %CPU  RSS NAME\n 90.0 10M old\nTasks: 9 total\n%CPU RSS NAME\n 12.5 200M com.app:push\n 0.0 1.5G big app\n 33.3 900K tiny"
        val load = Load.parse(top, "10001 1 2 3 400 5 6 7 80 0 0\n0 0 0 0 0 0 0 0 0 0 0\n1000 0 0 0 900 0 0 0 0 0 0")
        assertEquals(listOf("tiny", "com.app:push"), load.processor.map { it.name })
        assertEquals(listOf("big app", "com.app:push", "tiny"), load.memory.map { it.name })
        assertEquals(204800L, load.memory[1].amount)
        assertEquals(listOf(1000 to 900L, 10001 to 480L), load.writers)
    }

    @Test
    fun wearIsReadFromTheHardware() {
        val wear = Wear.parse("cycle_count=1200\ncharge_full=4100000\ncharge_full_design=5000000\ntemp=315\nlife=0x02\nlife=0x0B")
        assertEquals(1200, wear.cycles)
        assertEquals(4100, wear.capacity)
        assertEquals(5000, wear.design)
        assertEquals(110, wear.storagePercent)
        val empty = Wear.parse("cycle_count=\ncharge_full=\nlife=")
        assertNull(empty.cycles)
        assertNull(empty.storagePercent)
    }
}
