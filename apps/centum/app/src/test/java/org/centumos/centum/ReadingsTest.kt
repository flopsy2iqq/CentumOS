package org.centumos.centum

import org.centumos.centum.core.Drain
import org.centumos.centum.core.Lock
import org.centumos.centum.core.Phone
import org.centumos.centum.core.Programs
import org.centumos.centum.core.Wifi
import org.centumos.centum.ui.Brightness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingsTest {
    @Test fun currentInAnyUnit() {
        assertEquals(-312, Phone.current(-312_000, false))
        assertEquals(-312, Phone.current(312_000, false))
        assertEquals(1480, Phone.current(-1_480_000, true))
        assertEquals(1480, Phone.current(1480, true))
        assertNull(Phone.current(Int.MIN_VALUE, false))
        assertNull(Phone.current(0, false))
    }

    @Test fun whoTakesTheBattery() {
        val text = """
            |  Estimated power use (mAh):
            |    Capacity: 5000, Computed drain: 812, actual drain: 800-850
            |    Global
            |      screen: 210 apps: 210
            |    UID 0: 55.1 fg: 1.2 ( cpu=50 )
            |    UID u0a231: 301 fg: 250 bg: 51 ( screen=200 cpu=90 )
            |    UID u10a5: 7.25
            |    UID 1000: 0.01
        """.trimMargin()
        assertEquals(listOf(10_231 to 301f, 0 to 55.1f, 1_010_005 to 7.25f), Drain.parse(text))
        assertEquals(emptyList<Pair<Int, Float>>(), Drain.parse(""))
    }

    @Test fun networks() {
        val text = """
            |Wifi is enabled
            |Wifi scanning is only available when wifi is enabled
            |==== Primary ClientModeManager instance ====
            |Wifi is connected to "Home 5"
            |WifiInfo: SSID: "Home 5", BSSID: 00:13:10:85:fe:01, MAC: 02:15:b2:00:00:00, IP: /10.0.2.16, Security type: 2, Supplicant state: COMPLETED, Wi-Fi standard: 5, RSSI: -50, Link speed: 433Mbps, Tx Link speed: 433Mbps, Frequency: 5180MHz, Net ID: 3
            |centum-part
            |    BSSID              Frequency      RSSI           Age(sec)     SSID                                 Flags
            |  00:13:10:85:fe:01       5180    -50(0:-50/1:-50)     1.234    Home 5                            [WPA2-PSK-CCMP-128][RSN-PSK-CCMP-128][ESS]
            |  00:13:10:85:fe:02       2437        -62              1.234    Home 5                            [WPA2-PSK-CCMP-128][ESS]
            |  00:13:10:85:fe:03       2412    -71(0:-71/1:-80)     0.200    Cafe                              [ESS]
            |  00:13:10:85:fe:04       2412    -81(0:-81)           0.200    Old friend                        [RSN-SAE-CCMP-128][ESS]
            |  00:13:10:85:fe:05       2412    -40(0:-40)           0.200                                      [RSN-PSK-CCMP-128][ESS]
            |  00:13:10:85:fe:06       2412    -66(0:-66)           0.200    Office                            [RSN-EAP/SHA1-CCMP-128][ESS]
            |centum-part
            |Network Id      SSID                         Security type
            |3            Home 5                           wpa2-psk^
            |7            Old friend                       wpa3-sae^
        """.trimMargin()
        val air = Wifi.parse(text)
        assertTrue(air.on)
        assertEquals(listOf("Home 5", -50, 433, 5180, "10.0.2.16"), listOf(air.name, air.level, air.speed, air.frequency, air.address))
        // The one in use, then those with a known password, then the loudest.
        assertEquals(listOf("Home 5", "Old friend", "Office", "Cafe"), air.networks.map { it.name })
        assertEquals(listOf(3, 7, null, null), air.networks.map { it.id })
        assertEquals(listOf(Lock.WPA2, Lock.WPA3, Lock.OTHER, Lock.OPEN), air.networks.map { it.lock })
        assertTrue(air.networks[0].here && air.networks[0].fast)
        val off = Wifi.parse("Wifi is disabled\ncentum-part\ncentum-part\nNo networks\n")
        assertEquals(listOf(false, null, 0), listOf(off.on, off.name, off.networks.size))
        assertEquals(0, Wifi.parse("").networks.size)
    }

    @Test fun namesOfRightsAreOurs() = Programs.Right.entries.flatMap { it.names }.let { names ->
        // They go to a root shell.
        assertTrue(names.all { Regex("android\\.permission\\.[A-Z_]+").matches(it) })
        assertEquals(names.size, names.toSet().size)
    }

    @Test fun brightnessThereAndBack() {
        assertEquals(1, Brightness.toLight(0))
        assertEquals(255, Brightness.toLight(100))
        for (light in listOf(1, 2, 5, 20, 90, 180, 255)) assertEquals(light.toFloat(), Brightness.toLight(Brightness.toSlider(light)).toFloat(), light * 0.03f + 0.5f)
    }
}
