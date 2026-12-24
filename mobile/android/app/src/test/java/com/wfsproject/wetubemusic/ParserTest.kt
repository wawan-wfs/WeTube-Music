package com.wfsproject.wetubemusic

import com.wfsproject.wetubemusic.core.J
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.YtParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {
    private fun run(text: String, id: String? = null, type: String? = null) =
        if (id == null) """{"text":"$text"}"""
        else """{"text":"$text","navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_$type"}}}}}"""

    private fun row(vararg runs: String) = J.parse(
        """{"playlistItemData":{"videoId":"dQw4w9WgXcQ","playlistSetVideoId":"S1"},"flexColumns":[
        {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song"}]}}},
        {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs.joinToString(",")}]}}}]}"""
    )

    private val dot = run(" • ")

    @Test
    fun aRowWithArtistsAlbumAndLength() {
        val t = YtParser.listItem(row(run("A", "UCa", "ARTIST"), run(" & "), run("B", "UCb", "ARTIST"), dot, run("LP", "MPREx", "ALBUM"), dot, run("3:45")))!!
        assertEquals(listOf("A", "B"), t.artists.map { it.name })
        assertEquals("MPREx", t.album?.id)
        assertEquals(225, t.duration)
        assertEquals("S1", t.setId)
    }

    @Test
    fun theKindThatLeadsASearchRowIsNoArtist() {
        val linked = YtParser.listItem(row(run("Lagu"), dot, run("A", "UCa", "ARTIST"), dot, run("3:45")))!!
        assertEquals(listOf("A"), linked.artists.map { it.name })
        val plain = YtParser.listItem(row(run("Video"), dot, run("Someone"), dot, run("1M views"), dot, run("3:45")))!!
        assertEquals(listOf("Someone"), plain.artists.map { it.name })
        val none = YtParser.listItem(row(run("Someone"), dot, run("1M views"), dot, run("3:45")))!!
        assertEquals(listOf("Someone"), none.artists.map { it.name })
    }

    @Test
    fun aCardOpensWhatItLinksTo() {
        val c = YtParser.twoRow(J.parse("""{"title":{"runs":[${run("Mix", "VLPL123", "PLAYLIST")}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLPL123","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_PLAYLIST"}}}}}"""))!!
        assertEquals(Target.Playlist("PL123"), c.target)
    }

    @Test
    fun durations() {
        assertEquals(3723, YtParser.parseDuration("1:02:03"))
        assertNull(YtParser.parseDuration("12"))
        assertNull(YtParser.parseDuration("a:b"))
    }

    @Test
    fun anEmptyPageIsEmptyRatherThanAnError() {
        assertTrue(YtParser.home(J.parse("{}"), true).shelves.isEmpty())
        assertTrue(YtParser.search(J.parse("{}")).tracks.isEmpty())
        assertNull(YtParser.artist(J.parse("{}"), "UC"))
    }
}
