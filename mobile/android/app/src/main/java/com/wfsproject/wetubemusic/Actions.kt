package com.wfsproject.wetubemusic

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import com.wfsproject.wetubemusic.core.Collection
import com.wfsproject.wetubemusic.core.LocalStore
import com.wfsproject.wetubemusic.core.Opens
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.ui.Page
import com.wfsproject.wetubemusic.ui.Tab
import com.wfsproject.wetubemusic.ui.say
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/** This context in the language picked in the settings. */
fun Context.inLanguage(language: String): Context {
    if (language == "system") return this
    val config = Configuration(resources.configuration).apply { setLocale(Locale(language)) }
    return createConfigurationContext(config)
}

fun App.localized(): Context = inLanguage(settings.value.language)

/** Likes a song here, and on the account when one is signed in. */
fun App.favorite(t: Track, on: Boolean) {
    store.setFavorite(t, on)
    if (api.signedIn && !t.isLocal) scope.launch { runCatching { music.setLike(t.id, on) } }
}

/** Runs a change to the account, and says so when it fails. */
fun App.change(done: Int?, work: suspend () -> Unit) = scope.launch {
    try {
        work()
        if (done != null) say(done)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("App", "change failed", e)
        say(R.string.change_failed)
    }
}

/** The songs of an album or playlist, wherever it's kept. */
suspend fun App.collection(t: Target): Collection {
    val id = (t as? Target.Playlist)?.id
    if (id?.startsWith(LocalStore.PREFIX) == true) {
        val p = store.value.playlists.first { it.id == id }
        return Collection(id, false, p.name, "", emptyList(), null, p.tracks.firstOrNull()?.thumbs.orEmpty(), p.tracks, null, null, true, null)
    }
    return music.collection(t)
}

fun App.open(o: Opens) {
    when (o) {
        is Opens.Song -> scope.launch {
            val t = runCatching { music.song(o.id) }.getOrNull() ?: Track(o.id, o.id)
            player.play(listOf(t))
            nav.player = true
        }
        is Opens.Page -> nav.open(o.target)
        is Opens.Search -> nav.open(Page.Search(o.query))
        is Opens.Room -> {
            nav.select(Tab.Together)
            room.join(o.code)
        }
    }
}

fun Context.share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
