package com.wfsproject.wetubemusic

import com.wfsproject.wetubemusic.core.*
import com.wfsproject.wetubemusic.core.Target
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.sin

class CoreTest {
    private val id = "dQw4w9WgXcQ"

    @Test
    fun links() {
        assertEquals(Opens.Song(id), Links.parse("https://music.youtube.com/watch?v=$id&si=x"))
        assertEquals(Opens.Song(id, "PL1"), Links.parse("Listen: https://youtu.be/$id?list=PL1"))
        assertEquals(Opens.Song(id), Links.parse("wetubemusic://watch?v=$id"))
        assertEquals(Opens.Page(Target.Playlist("PL1")), Links.parse("https://www.youtube.com/playlist?list=PL1"))
        assertEquals(Opens.Page(Target.Album("MPREb_1")), Links.parse("https://music.youtube.com/browse/MPREb_1"))
        assertEquals(Opens.Page(Target.Artist("UC1")), Links.parse("https://music.youtube.com/channel/UC1"))
        assertEquals(Opens.Room("ABC234"), Links.parse("https://aerimusic.app/jam/?c=abc-234"))
        assertEquals(Opens.Room("ABC234"), Links.parse("wetubemusic://jam/ABC234"))
        assertNull(Links.parse("https://youtube.com.evil.example/watch?v=$id"))
        assertNull(Links.parse("https://music.youtube.com/watch?v=../../x"))
        assertNull(Links.parse("no link"))
    }

    @Test
    fun roomCodes() {
        repeat(50) { JamCode.new().let { assertEquals(it, JamCode.normalize(it)) } }
        assertEquals("ABC234", JamCode.normalize(" jmab-c234 "))
        assertEquals("JMAB23", JamCode.normalize("JMAB23"))
        assertNull(JamCode.normalize("ABC23O"))
        assertNull(JamCode.normalize("ABC2345"))
    }

    @Test
    fun songsFromTheRoomAreChecked() {
        val t = Track(id, "T", thumbs = listOf(Thumb("https://i.ytimg.com/a.jpg", 60, 60), Thumb("https://ytimg.com.evil.example/a.jpg", 60, 60)), localUri = "file:///x")
        assertEquals(1, Jam.checked(t)!!.thumbs.size)
        assertNull(Jam.checked(t)!!.localUri)
        assertNull(Jam.checked(t.copy(id = "../../../x")))
        val v = J.parse("""{"t":"state","queue":[{"id":"$id","title":"T"}],"index":0,"vid":"$id","pos":5,"playing":true,"ts":1}""")
        assertEquals(5, Jam.readState(v)!!.guestWaiting)
        assertNull(Jam.readState(J.parse("""{"queue":[],"vid":"","guest_waiting":null}"""))!!.guestWaiting)
        assertNull(Jam.readState(J.parse("""{"queue":[{"id":"bad","title":"T"}],"vid":""}""")))
        assertEquals(JamCmd.Seek(9), Jam.decode(J(Jam.encode(JamCmd.Seek(9)))))
    }

    @Test
    fun sessionSignsAndTakesNewCookies() {
        val s = Session("SID=a; SAPISID=b; __Secure-3PAPISID=c")
        assertTrue(s.valid)
        assertTrue(s.authorization("https://music.youtube.com", 1).startsWith("SAPISIDHASH 1_${Session.sha1("1 b https://music.youtube.com")} SAPISID3PHASH 1_"))
        val n = s.updated(listOf("SIDCC=z; Domain=.youtube.com; Path=/", "SID=; Domain=.youtube.com; Max-Age=0", "X=1; Domain=.google.com"))
        assertEquals("SID=a; SAPISID=b; __Secure-3PAPISID=c; SIDCC=z", n.cookie)
        assertFalse(Session("SID=a").valid)
    }

    @Test
    fun sponsorSegments() {
        val v = J.parse("""[{"videoID":"$id","segments":[{"actionType":"skip","segment":[10,20.5],"videoDuration":200},{"actionType":"skip","segment":[1,2],"videoDuration":300}]},{"videoID":"other","segments":[{"actionType":"skip","segment":[1,9]}]}]""")
        assertEquals(listOf(Segment(10_000, 20_500)), SponsorBlock.parse(v, id, 201_000))
    }

    @Test
    fun versions() {
        assertTrue(Updater.newer("v0.10.0", "0.9.9"))
        assertFalse(Updater.newer("0.5.0", "0.5.0"))
        val r = J.parse("""[{"tag_name":"v9.0.0","prerelease":true,"assets":[]},{"tag_name":"v0.6.0","assets":[{"name":"WeTubeMusic-0.6.0-setup.exe"},{"name":"WeTubeMusic-0.6.0-android-universal.apk","browser_download_url":"u","digest":"sha256:ab"}]}]""")
        assertEquals("0.6.0", Updater.read(r, "0.5.0")!!.version)
        assertEquals("ab", Updater.read(r, "0.5.0")!!.sha256)
        assertNull(Updater.read(r, "0.6.0"))
    }

    @Test
    fun aToneGivesAWellFormedSignature() {
        val rate = Signature.SAMPLE_RATE
        // 3 s of a 1 kHz tone struck four times a second: a steady one has no peaks to pick.
        val samples = ShortArray(3 * rate) { i -> (16384 * (1 - i * 4 % rate / rate.toDouble()) * sin(2 * PI * 1000 * i / rate)).toInt().toShort() }
        val sig = Signature.of(samples)
        assertTrue(sig.peaks > 0)
        assertEquals(3000, sig.durationMs)
        val bytes = sig.toBinary()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xcafe2580.toInt(), b.getInt(0))
        assertEquals(bytes.size - 48, b.getInt(8))
        assertEquals(bytes.size - 48, b.getInt(52))
        assertEquals(CRC32().apply { update(bytes, 8, bytes.size - 8) }.value.toInt(), b.getInt(4))
    }

    private fun atom(type: String, body: ByteArray) = ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()

    @Test
    fun tagsMoveTheSampleOffsets() {
        fun moov(offset: Int) = atom("moov", atom("trak", atom("mdia", atom("minf", atom("stbl", atom("stco", ByteBuffer.allocate(12).putInt(0).putInt(1).putInt(offset).array()))))) + atom("udta", ByteArray(4)))
        val head = atom("ftyp", ByteArray(4))
        val size = moov(0).size
        val audio = byteArrayOf(1, 2, 3, 4)
        for (first in listOf(true, false)) {
            val offset = head.size + (if (first) size else 0) + 8
            val file = File.createTempFile("in-", ".m4a")
            val out = File.createTempFile("out-", ".m4a")
            file.writeBytes(if (first) head + moov(offset) + atom("mdat", audio) else head + atom("mdat", audio) + moov(offset))
            Mp4Tags.write(file, out, Mp4Tags.Tags("Title", "Artist", "Album", "La la", byteArrayOf(-1, -40, 0, 0, 0)))
            val bytes = out.readBytes()
            val text = String(bytes, Charsets.ISO_8859_1)
            val at = ByteBuffer.wrap(bytes).getInt(text.indexOf("stco") + 12)
            assertArrayEquals(audio, bytes.copyOfRange(at, at + 4))
            assertEquals(1, Regex("udta").findAll(text).count())
            assertTrue("Title" in text && "covr" in text && "La la" in text)
        }
    }

    @Test
    fun picturesAreResized() {
        assertEquals("https://lh3.googleusercontent.com/x=w400-h400-l90", resizeThumb("https://lh3.googleusercontent.com/x=w60-h60-l90", 400))
        assertNotNull(Track(id, "T", thumbs = listOf(Thumb("https://i.ytimg.com/a.jpg", 60, 60))).cover(500))
    }
}
