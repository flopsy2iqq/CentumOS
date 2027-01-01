package org.centumos.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class MusicTest {
    private fun song(id: Long, track: Int = 0, album: Long = 1, folder: String = "Music") = Song(id, "Song $id", "Artist ${id % 2}", "Album", album, folder, track, 2000, 60_000, id, "$id.mp3")
    private val five = (1L..5).map { song(it) }
    private fun Queue.ids() = order.map { songs[it].id }

    @Test fun inOrder() {
        var queue = Queue().of(five, 2)
        assertEquals(3L, queue.now!!.id)
        queue = queue.next(true)!!.next(true)!!
        assertEquals(5L, queue.now!!.id)
        assertNull(queue.next(true))
        assertEquals(1L, queue.copy(repeat = Repeat.ALL).next(true)!!.now!!.id)
        assertEquals(4L, queue.previous()!!.now!!.id)
        assertNull(Queue().of(five, 0).previous())
    }

    @Test fun oneSongRepeatsOnlyByItself() {
        val queue = Queue(repeat = Repeat.ONE).of(five, 1)
        assertEquals(2L, queue.next(true)!!.now!!.id)
        assertEquals(3L, queue.next(false)!!.now!!.id)
    }

    @Test fun mixingKeepsTheSongThatPlays() {
        val queue = Queue().of(five, 3).shuffled(true, Random(7))
        assertEquals(4L, queue.now!!.id)
        assertEquals(setOf(1L, 2, 3, 4, 5), queue.ids().toSet())
        val back = queue.next(false)!!.shuffled(false)
        assertEquals(listOf(1L, 2, 3, 4, 5), back.ids())
        assertEquals(queue.next(false)!!.now, back.now)
    }

    @Test fun theQueueCanBeChanged() {
        val queue = Queue().of(five.take(3), 0)
        assertEquals(listOf(1L, 4, 2, 3), queue.then(listOf(five[3])).ids())
        assertEquals(listOf(1L, 2, 3, 5), queue.add(listOf(five[4])).ids())
        assertEquals(listOf(1L, 3), queue.without(0).ids())
        assertEquals(listOf(1L, 3, 2), queue.move(1, 0).ids())
        assertEquals(queue, queue.move(7, 0))
        assertEquals(4L, Queue().then(listOf(five[3])).now!!.id)
    }

    @Test fun groups() {
        val songs = listOf(song(1, 2), song(2, 1), song(3, 1, album = 2, folder = "Music/Live"))
        val albums = Library.albums(songs)
        assertEquals(listOf(2L, 1L), albums.first { it.key == "album:1" }.songs.map { it.id })
        assertEquals(listOf("Music", "Live"), Library.folders(songs).map { it.title })
        assertEquals(2, Library.artists(songs).size)
    }

    private fun frame(name: String, body: ByteArray) = name.toByteArray() + byteArrayOf(0, 0, (body.size shr 7).toByte(), (body.size and 127).toByte(), 0, 0) + body

    private fun id3(vararg frames: ByteArray): ByteArray {
        val body = frames.fold(ByteArray(0)) { all, one -> all + one } + ByteArray(20)
        return "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, (body.size shr 7).toByte(), (body.size and 127).toByte()) + body
    }

    @Test fun wordsAndLoudnessFromMp3() {
        val words = byteArrayOf(3) + "rus".toByteArray() + byteArrayOf(0) + "Привет\nмир".toByteArray()
        val gain = byteArrayOf(0) + "replaygain_track_gain".toByteArray() + byteArrayOf(0) + "-7.25 dB".toByteArray()
        assertEquals(Tags("Привет\nмир", -7.25f), Tags.read(id3(frame("TIT2", byteArrayOf(3, 65)), frame("USLT", words), frame("TXXX", gain)).inputStream()))
        val other = byteArrayOf(0) + "lyrics-eng".toByteArray() + byteArrayOf(0) + "La".toByteArray()
        assertEquals("La", Tags.read(id3(frame("TXXX", other)).inputStream()).words)
        val wide = byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(-1, -2, 0, 0) + "Hé".toByteArray(Charsets.UTF_16)
        assertEquals("Hé", Tags.read(id3(frame("USLT", wide)).inputStream()).words)
    }

    @Test fun wordsFromFlac() {
        val out = ByteArrayOutputStream()
        fun small(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), 0, 0)
        out.write(small(1)); out.write("x".toByteArray()); out.write(small(2))
        for (line in listOf("LYRICS=La la", "REPLAYGAIN_TRACK_GAIN=+1.5 dB")) { out.write(small(line.length)); out.write(line.toByteArray()) }
        val body = out.toByteArray()
        val file = "fLaC".toByteArray() + byteArrayOf(0, 0, 0, 2, 9, 9) + byteArrayOf(0x84.toByte(), 0, 0, body.size.toByte()) + body
        assertEquals(Tags("La la", 1.5f), Tags.read(file.inputStream()))
    }

    @Test fun brokenFilesHaveNoWords() {
        assertEquals(Tags(), Tags.read("ID3".toByteArray().inputStream()))
        assertEquals(Tags(), Tags.read(byteArrayOf().inputStream()))
        val random = Random(1)
        repeat(300) {
            Tags.read((id3() + random.nextBytes(64)).also { bytes -> for (k in 4 until bytes.size) if (random.nextInt(4) == 0) bytes[k] = random.nextInt().toByte() }.inputStream())
            Tags.read(("fLaC".toByteArray() + random.nextBytes(64)).inputStream())
        }
    }

    @Test fun timesInWords() {
        assertEquals(listOf(1500L to "one", 62_000L to "two", 90_250L to "one"), Tags.timed("[00:01.5][01:30.25]one\n[ti:Title]\n[01:02]two"))
        assertNull(Tags.timed("no times\nat all"))
    }

    @Test fun loudSongsGetQuieter() {
        assertTrue(Tags.volume(-10f) < Tags.volume(-3f))
        assertEquals(1f, Tags.volume(5f), 0.001f)
        assertEquals(Tags.volume(-6f), Tags.volume(null), 0f)
    }
}
