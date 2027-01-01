package org.centumos.recorder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

class RecorderTest {
    private fun block(value: Int) = ShortArray(10) { value.toShort() }

    @Test fun decibelsAndHeights() {
        assertEquals(0f, Pcm.decibels(32768), 0.01f)
        assertEquals(-6f, Pcm.decibels(16384), 0.03f)
        assertEquals(0f, Pcm.height(0), 0f)
        assertEquals(1f, Pcm.height(32768), 0.01f)
        assertEquals(32768, Pcm.peak(shortArrayOf(5, -32768, 7), 3))
    }

    @Test fun louderNeverCutsOff() {
        val samples = ShortArray(2000) { (it * 16).toShort() }
        val before = samples.copyOf()
        Pcm.louder(samples, samples.size, 12)
        // Quiet samples get exactly four times as loud, loud ones come closer to the limit and keep their order.
        assertEquals(before[100] * 3.98f, samples[100].toFloat(), 2f)
        assertTrue((1 until samples.size).all { samples[it] >= samples[it - 1] })
        assertTrue(samples.last() in 32000..32767)
        val untouched = before.copyOf()
        Pcm.louder(untouched, untouched.size, 0)
        assertArrayEquals(before, untouched)
    }

    @Test fun theGateKeepsShortPausesAndTheStartOfWords() {
        val gate = Gate(-40f, 2)
        assertEquals(1, gate.pass(block(1), -10f).size)
        assertEquals(1, gate.pass(block(2), -60f).size)
        assertEquals(1, gate.pass(block(3), -60f).size)
        assertEquals(0, gate.pass(block(4), -60f).size)
        assertEquals(0, gate.pass(block(5), -60f).size)
        val back = gate.pass(block(6), -10f)
        assertEquals(listOf<Short>(5, 6), back.map { it[0] })
        assertEquals(1, gate.pass(block(7), -10f).size)
    }

    @Test fun aBrokenWavFileIsRepaired() {
        val file = File.createTempFile("centum", ".wav")
        try {
            RandomAccessFile(file, "rw").use { out ->
                out.channel.write(Wav.header(48000, 2, 0))
                out.channel.write(ByteBuffer.allocate(48000 * 4))
                assertTrue(Wav.repair(out.fd))
            }
            val bytes = ByteBuffer.wrap(file.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals(48000 * 4, bytes.getInt(40))
            assertEquals(48000 * 4 + 36, bytes.getInt(4))
            assertEquals(48000, bytes.getInt(24))
            assertEquals(2, bytes.getShort(22).toInt())
        } finally {
            file.delete()
        }
    }

    @Test fun theLengthOfFlacLandsInItsBits() {
        val file = File.createTempFile("centum", ".flac")
        try {
            RandomAccessFile(file, "rw").use { out ->
                out.channel.write(ByteBuffer.allocate(64))
                Flac.length(0x3_1234_5678, out.channel)
            }
            val bytes = file.readBytes()
            assertEquals(0xF3.toByte(), bytes[21])
            assertArrayEquals(byteArrayOf(0x12, 0x34, 0x56, 0x78), bytes.copyOfRange(22, 26))
        } finally {
            file.delete()
        }
    }

    @Test fun aPartStartsAndEndsAtTheSample() {
        // One second of stereo at 1000 Hz, where every sample tells its own place.
        val samples = ShortArray(2000) { (it / 2).toShort() }
        val part = Cutter.part(samples, 1_000_000, 1000, 2, 1_250_000, 1_500_000)
        assertEquals(500, part.size)
        assertEquals(250, part.first().toInt())
        assertEquals(499, part.last().toInt())
        assertEquals(0, Cutter.part(samples, 1_000_000, 1000, 2, 0, 900_000).size)
        assertEquals(2000, Cutter.part(samples, 1_000_000, 1000, 2, 0, 9_000_000).size)
    }

    @Test fun clocks() {
        assertEquals("0:07", RecorderActivity.clock(7_900))
        assertEquals("12:05", RecorderActivity.clock(725_000))
        assertEquals("1:01:01", RecorderActivity.clock(3_661_000))
    }
}
