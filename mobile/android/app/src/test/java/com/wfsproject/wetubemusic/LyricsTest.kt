package com.wfsproject.wetubemusic

import com.wfsproject.wetubemusic.core.J
import com.wfsproject.wetubemusic.core.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test
    fun lineTimes() {
        val l = LyricsParser.lrc("[ar:X]\n[00:01.50]One\n[00:03.250][00:10.00]Two\n[00:05.00]", "t")!!
        assertEquals(listOf(1500L, 3250L, 5000L, 10000L), l.lines.map { it.start })
        assertEquals(3250L, l.lines[0].end)
        assertEquals(-1, l.lineAt(1000))
        assertEquals(1, l.lineAt(4000))
        assertEquals(3, l.lineAt(99_000))
    }

    @Test
    fun wordTimesAndOffset() {
        val l = LyricsParser.lrc("[offset:500]\n[00:01.00]<00:01.00>Hey <00:01.50>you\n[00:03.00]x", "t")!!
        assertEquals("Hey you", l.lines[0].text)
        assertEquals(listOf(500L, 1000L), l.lines[0].words.map { it.start })
        assertEquals(2500L, l.lines[0].words[1].end)
    }

    @Test
    fun ttmlFromUnison() {
        val v = J.parse(javaClass.getResource("/unison-hey-boyyy.json")!!.readText())
        val l = LyricsParser.any(v["data"]["lyrics"].str!!, "Unison")!!
        assertTrue(l.synced)
        assertEquals("Hey, boy", l.lines[0].text)
        assertEquals(1640L, l.lines[0].start)
        assertEquals(listOf("Hey, ", "boy"), l.lines[0].words.map { it.text })
        assertTrue(l.lines.zipWithNext().all { (a, b) -> a.start <= b.start })
        assertTrue(l.lines.none { '<' in it.text || '&' in it.text })
    }

    @Test
    fun backgroundVocalsAreKeptApart() {
        val l = LyricsParser.ttml("""<tt><body><div><p begin="1s" end="2s"><span begin="1s" end="1.5s">Rock &amp; roll</span><span ttm:role="x-bg"> <span begin="1.6s" end="2s">(oh)</span></span></p></div></body></tt>""", "t")!!
        assertEquals("Rock & roll", l.lines[0].text)
        assertEquals("(oh)", l.lines[0].background)
        assertEquals(1, l.lines[0].words.size)
    }

    @Test
    fun plainText() {
        assertFalse(LyricsParser.any("One\nTwo", "t")!!.synced)
        assertNull(LyricsParser.any("  ", "t"))
        assertEquals(90_500L, LyricsParser.time("1:30.5"))
        assertEquals(500L, LyricsParser.time("500ms"))
    }

    @Test
    fun writesLrc() {
        assertEquals("[01:02.34]Hi", LyricsParser.lrc("[01:02.34]Hi", "t")!!.toLrc())
    }
}
