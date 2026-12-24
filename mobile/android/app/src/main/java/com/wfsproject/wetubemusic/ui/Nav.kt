package com.wfsproject.wetubemusic.ui

import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.vector.ImageVector
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.BrowseLink
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import kotlinx.coroutines.CancellationException

enum class Tab(@StringRes val label: Int, val icon: ImageVector, val selected: ImageVector) {
    Home(R.string.tab_home, Icons.Outlined.Home, Icons.Rounded.Home),
    Explore(R.string.tab_explore, Icons.Outlined.Explore, Icons.Rounded.Explore),
    Together(R.string.tab_together, Icons.Outlined.Groups, Icons.Rounded.Groups),
    Library(R.string.tab_library, Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
    Downloads(R.string.tab_downloads, Icons.Outlined.Download, Icons.Rounded.Download),
}

sealed interface Page {
    val key: String

    data class Songs(val target: Target, val title: String = "", val cover: String? = null) : Page {
        override val key = "songs:$target"
    }

    data class Artist(val id: String, val name: String = "") : Page {
        override val key = "artist:$id"
    }

    data class Browse(val link: BrowseLink, val title: String) : Page {
        override val key = "browse:$link"
    }

    data class Search(val query: String = "") : Page {
        override val key = "search:$query"
    }

    data object Settings : Page {
        override val key = "settings"
    }

    data object SignIn : Page {
        override val key = "sign-in"
    }

    data object Stats : Page {
        override val key = "stats"
    }

    data object Recognize : Page {
        override val key = "recognize"
    }
}

/** A bottom sheet over everything. */
sealed interface Sheet {
    /** [list]: the playlist it's shown in, if the user can take it out of there. */
    data class Song(val track: Track, val list: String? = null, val uid: Long? = null) : Sheet
    data class AddTo(val tracks: List<Track>) : Sheet
    data object SleepTimer : Sheet
    data object Speed : Sheet
    data object Equalizer : Sheet
    data object LyricsTools : Sheet
}

enum class Panel(@StringRes val label: Int) {
    Queue(R.string.up_next), Lyrics(R.string.lyrics), Related(R.string.related), Comments(R.string.comments)
}

/** Where the user is. Kept by the app, so it survives the activity being made again. */
class Nav {
    var tab by mutableStateOf(Tab.Home)
    private val stacks = Tab.entries.associateWith { mutableStateListOf<Page>() }
    val stack: SnapshotStateList<Page> get() = stacks.getValue(tab)
    val page: Page? get() = stack.lastOrNull()
    var player by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    var sheet by mutableStateOf<Sheet?>(null)

    fun open(p: Page) {
        player = false
        sheet = null
        if (stack.lastOrNull() != p) stack += p
    }

    fun open(t: Target, title: String = "", cover: String? = null) {
        when (t) {
            is Target.Song -> App.app.player.playRadio(t.track)
            is Target.Artist -> open(Page.Artist(t.id, title))
            else -> open(Page.Songs(t, title, cover))
        }
    }

    /** Tapping the tab that's open goes back to its start. */
    fun select(t: Tab) {
        player = false
        if (tab == t) stack.clear() else tab = t
    }

    val canGoBack: Boolean get() = player || stack.isNotEmpty() || tab != Tab.Home

    fun back() {
        when {
            player && panel != null -> panel = null
            player -> player = false
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            else -> tab = Tab.Home
        }
    }
}

/** Something from the network: its value, or why there's none. */
class Load<T : Any>(private val key: String, private val work: suspend () -> T) {
    @Suppress("UNCHECKED_CAST")
    var value by mutableStateOf(cache.get(key) as T?)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    internal var attempt by mutableIntStateOf(0)

    fun reload() {
        attempt++
    }

    fun set(v: T) {
        value = v
        cache.put(key, v)
    }

    internal suspend fun run() {
        if (value != null && attempt == 0) return
        loading = true
        error = null
        try {
            set(work())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Load", key, e)
            error = e
        } finally {
            loading = false
        }
    }

    companion object {
        /** Pages already read, so going back doesn't wait. */
        val cache = LruCache<String, Any>(60)
    }
}

@Composable
fun <T : Any> rememberLoad(key: String, work: suspend () -> T): Load<T> {
    val load = remember(key) { Load(key, work) }
    LaunchedEffect(load, load.attempt) { load.run() }
    return load
}
