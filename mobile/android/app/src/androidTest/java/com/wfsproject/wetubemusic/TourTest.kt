package com.wfsproject.wetubemusic

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.wfsproject.wetubemusic.core.Link
import com.wfsproject.wetubemusic.core.Settings
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.ui.Load
import com.wfsproject.wetubemusic.ui.Panel
import com.wfsproject.wetubemusic.ui.Tab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Walks through the app and photographs each screen, on whatever device it runs on. */
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app get() = App.app
    private val shots by lazy { File(app.getExternalFilesDir(null), "shots").apply { mkdirs() } }

    private fun <T> main(f: () -> T): T {
        var r: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { r = runCatching(f) }
        return r!!.getOrThrow()
    }

    private fun shot(name: String) {
        // Animations that never end keep Compose from going idle, so this waits by the clock.
        Thread.sleep(900)
        device.takeScreenshot(File(shots, "$name.png"))
    }

    private fun until(ms: Long, f: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (main(f)) return true
            Thread.sleep(200)
        }
        return false
    }

    @Before
    fun start() {
        compose.mainClock.autoAdvance = true
        listOf("POST_NOTIFICATIONS", "RECORD_AUDIO", "READ_MEDIA_AUDIO").forEach { device.executeShellCommand("pm grant ${app.packageName} android.permission.$it") }
        main { app.settings.update { Settings(checkUpdates = false) } }
    }

    @After
    fun stop() = main {
        app.player.pause()
        app.nav.player = false
        app.nav.sheet = null
    }

    /** Two seconds-long tones the player can play without a connection. */
    private fun tone(name: String, hz: Int, seconds: Int): Track {
        val rate = 44_100
        val data = ByteBuffer.allocate(44 + rate * seconds * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + rate * seconds * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(rate * seconds * 2)
        repeat(rate * seconds) { data.putShort((6000 * sin(2 * PI * hz * it / rate)).toInt().toShort()) }
        val f = File(app.cacheDir, "$name.wav").apply { writeBytes(data.array()) }
        return Track("device-$name", name, listOf(Link("WFS Project")), duration = seconds, localUri = Uri.fromFile(f).toString())
    }

    @Test
    fun theQueuePlaysAndMovesOn() {
        val tracks = listOf(tone("One", 440, 4), tone("Two", 550, 6), tone("Three", 660, 6))
        main { app.player.play(tracks) }
        assertTrue("plays", until(10_000) { app.player.position > 1000 })
        assertTrue("moves on by itself", until(10_000) { app.player.queue.value.index == 1 })
        main { app.player.pause() }
        assertTrue("pauses", until(3000) { !app.player.playing.value })
        main { app.player.move(2, 0) }
        assertEquals("Three", main { app.player.queue.value.entries[0].track.title })
        main { app.player.previous() }
        assertTrue(until(3000) { app.player.queue.value.entries.size == 3 })
        main { app.player.setShuffle(true); app.player.setShuffle(false) }
        assertEquals(setOf("One", "Two", "Three"), main { app.player.queue.value.entries.map { it.track.title }.toSet() })
        main { app.player.playNext(listOf(tone("Four", 700, 3))) }
        assertEquals("Four", main { app.player.queue.value.upcoming.first().track.title })
        main { app.nav.player = true; app.nav.panel = Panel.Queue }
        shot("20-queue-local")
        main { app.nav.panel = null }
        shot("21-player-local")
        // Liking is kept.
        compose.onNodeWithTag("like").performClick()
        assertTrue(until(3000) { app.store.value.favorites.isNotEmpty() })
    }

    @Test
    fun everyScreen() {
        val report = StringBuilder()
        fun note(s: String) {
            Log.i("Tour", s)
            report.appendLine(s)
        }
        main { app.nav.select(Tab.Home) }
        val home = until(40_000) { compose.onAllNodesWithTag("home").fetchSemanticsNodes().isNotEmpty() && Load.cache.snapshot().keys.any { it.startsWith("home:") } }
        note("home loaded: $home")
        Thread.sleep(3000)
        shot("01-home")
        for ((i, t) in Tab.entries.drop(1).withIndex()) {
            compose.onNodeWithTag("tab-${t.name}", useUnmergedTree = false).performClick()
            assertEquals(t, main { app.nav.tab })
            Thread.sleep(if (t == Tab.Explore) 5000 else 500)
            shot("0${i + 2}-${t.name.lowercase()}")
        }
        main { app.nav.select(Tab.Home) }
        main { app.nav.open(com.wfsproject.wetubemusic.ui.Page.Search()) }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("search-field").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("search-field").performTextInput("daft punk get lucky")
        Thread.sleep(2500)
        shot("06-suggestions")
        compose.onNodeWithTag("search-field").performImeAction()
        val found = until(25_000) { Load.cache.snapshot().keys.any { it.startsWith("lead:") } }
        note("search loaded: $found")
        Thread.sleep(2500)
        shot("07-search")
        main { app.nav.open(com.wfsproject.wetubemusic.core.Target.Playlist("RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs"), "Playlist") }
        Thread.sleep(8000)
        shot("08-playlist")

        main { app.player.playRadio(Track("5NV6Rdv1a3I", "Get Lucky", listOf(Link("Daft Punk", "UCRr1xG_2WIDs18a6cIiCxeA")), duration = 248)); app.nav.player = true; app.nav.panel = null }
        val played = until(40_000) { app.player.position > 3000 }
        note("YouTube audio played: $played, position ${main { app.player.position }}, error ${main { app.player.exo.playerError?.cause }}")
        shot("09-player")
        for (p in Panel.entries) {
            main { app.nav.panel = p }
            Thread.sleep(6000)
            shot("10-${p.name.lowercase()}")
        }
        main { app.nav.panel = null; app.nav.sheet = com.wfsproject.wetubemusic.ui.Sheet.Song(app.player.queue.value.current!!) }
        shot("11-song-menu")
        main { app.nav.sheet = com.wfsproject.wetubemusic.ui.Sheet.Equalizer }
        shot("12-equalizer")
        main { app.nav.sheet = null; app.player.setVideo(true) }
        val video = until(30_000) { app.player.videoSize.value.height > 0 }
        note("video played: $video")
        shot("13-video")
        main { app.player.setVideo(false); app.nav.player = false; app.nav.open(com.wfsproject.wetubemusic.ui.Page.Settings) }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("settings-page").fetchSemanticsNodes().isNotEmpty() }
        shot("14-settings")
        main { app.settings.update { it.copy(theme = "light") }; app.nav.select(Tab.Home); app.nav.stack.clear() }
        shot("15-home-light")
        main { app.settings.update { it.copy(theme = "dark", language = "in") } }
        Thread.sleep(2500)
        shot("16-home-indonesian")
        main { app.nav.tab = Tab.Library; app.nav.stack.clear() }
        shot("17-library-indonesian")
        device.setOrientationLeft()
        Thread.sleep(2000)
        shot("18-turned")
        main { app.nav.player = true }
        Thread.sleep(1500)
        shot("19-player-turned")
        device.setOrientationNatural()
        File(shots, "report.txt").writeText(report.toString())
    }

    @Test
    fun aSharedLinkOpensItsPage() {
        compose.activityRule.scenario.onActivity { it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/channel/UCRr1xG_2WIDs18a6cIiCxeA"), it, MainActivity::class.java)) }
        assertTrue(until(5000) { app.nav.page is com.wfsproject.wetubemusic.ui.Page.Artist })
        Thread.sleep(6000)
        shot("22-artist")
    }
}
