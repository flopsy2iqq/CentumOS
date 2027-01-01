package org.centumos.camera

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScannerTest {
    private fun picture(text: String, format: BarcodeFormat): RGBLuminanceSource {
        val code = MultiFormatWriter().encode(text, format, 300, 300)
        return RGBLuminanceSource(300, 300, IntArray(300 * 300) { if (code[it % 300, it / 300]) 0xFF202020.toInt() else 0xFFE0E0E0.toInt() })
    }

    @Test fun readsCodes() {
        assertEquals(Code.Kind.LINK, Scanner().read(picture("https://example.org/a?b=c", BarcodeFormat.QR_CODE))!!.kind)
        assertEquals("4006381333931", Scanner().read(picture("4006381333931", BarcodeFormat.EAN_13))!!.text)
        assertNull(Scanner().read(RGBLuminanceSource(300, 300, IntArray(300 * 300) { 0xFF808080.toInt() })))
    }

    @Test fun showsWhereALinkReallyLeads() {
        assertEquals("evil.example", Code.of("https://bank.example@evil.example/login").title)
        assertEquals("example.org:8080", Code.of("HTTP://example.org:8080?x=https://bank.example").title)
    }

    @Test fun readsWifi() {
        val code = Code.of("""WIFI:T:WPA;S:Home\;net;P:pass\:word;H:false;;""")
        assertEquals("Home;net" to "pass:word", code.wifi)
        assertEquals("Home;net", code.title)
        assertEquals("" to "", Code.of("WIFI:broken").wifi)
    }
}
