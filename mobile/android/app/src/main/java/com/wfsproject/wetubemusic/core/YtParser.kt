package com.wfsproject.wetubemusic.core

/**
 * Reads the pages music.youtube.com gets from InnerTube. Ported from the desktop app's
 * `src/ytm.rs`; when YouTube changes a page, change both.
 */
object YtParser {
    private const val ARTIST = "MUSIC_PAGE_TYPE_ARTIST"
    private const val CHANNEL = "MUSIC_PAGE_TYPE_USER_CHANNEL"
    private const val ALBUM = "MUSIC_PAGE_TYPE_ALBUM"
    private const val SHOW = "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE"

    // ---------------------------------------------------------------- small pieces

    fun runs(v: J): List<J> = v["runs"].list

    fun text(v: J): String? = runs(v).mapNotNull { it["text"].str }.joinToString("").ifEmpty { null }

    fun thumbs(r: J): List<Thumb> = r["thumbnail"]["thumbnails"].list.mapNotNull { t ->
        val url = t["url"].str ?: return@mapNotNull null
        Thumb(if (url.startsWith("//")) "https:$url" else url, t["width"].int ?: 0, t["height"].int ?: 0)
    }

    private fun pageType(v: J): String? {
        val nav = if (v["navigationEndpoint"].isNull) v else v["navigationEndpoint"]
        return nav["browseEndpoint"]["browseEndpointContextSupportedConfigs"]["browseEndpointContextMusicConfig"]["pageType"].str
    }

    private fun browseId(run: J): String? = run["navigationEndpoint"]["browseEndpoint"]["browseId"].str

    fun parseDuration(s: String): Int? {
        if (':' !in s) return null
        return s.trim().split(':').fold(0 as Int?) { acc, p ->
            val n = p.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()
            if (acc == null || n == null) null else acc * 60 + n
        }
    }

    private val COUNT = Regex("([\\d.,]+)\\s*([KMB]|rb|jt)?", RegexOption.IGNORE_CASE)

    /** "3.6B plays", "12K", "1,2 jt": the number. */
    fun count(s: String): Long? {
        val m = COUNT.find(s) ?: return null
        val unit = when (m.groupValues[2].lowercase()) {
            "k", "rb" -> 1e3
            "m", "jt" -> 1e6
            "b" -> 1e9
            else -> 1.0
        }
        val raw = m.groupValues[1].trim('.', ',')
        val n = if (unit == 1.0) raw.filter(Char::isDigit).toDoubleOrNull() else raw.replace(',', '.').toDoubleOrNull()
        return n?.let { Math.round(it * unit) }
    }

    private fun artistLinks(v: J): List<Link> =
        runs(v).filter { pageType(it) == ARTIST || pageType(it) == CHANNEL }.map { Link(it["text"].str.orEmpty(), browseId(it)) }

    private fun showLinks(v: J): List<Link> =
        runs(v).filter { pageType(it) == SHOW }.map { Link(it["text"].str.orEmpty(), browseId(it)) }

    private fun artistsOrShow(v: J): List<Link> = artistLinks(v).ifEmpty { showLinks(v) }

    /** The run at [i] only joins names ("&", ",", "dan" between two linked ones). */
    private fun joinsNames(all: List<J>, i: Int): Boolean {
        fun linked(j: Int) = all.getOrNull(j)?.let { !it["navigationEndpoint"].isNull } ?: false
        val t = all[i]["text"].str.orEmpty()
        return !linked(i) && (t.none(Char::isLetterOrDigit) || linked(i - 1) && linked(i + 1))
    }

    private fun links(v: J): List<Link> {
        val all = runs(v)
        return all.indices.filter { !joinsNames(all, it) }.mapNotNull { i -> all[i]["text"].str?.let { Link(it.trim(), browseId(all[i])) } }
    }

    private fun videoType(parts: List<J>): String? = parts.firstNotNullOfOrNull { it.findString("musicVideoType") }

    private fun isVideoType(t: String?) =
        t == "MUSIC_VIDEO_TYPE_OMV" || t == "MUSIC_VIDEO_TYPE_UGC" || t == "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC"

    private fun isVideo(item: J): Boolean {
        val two = item["musicTwoRowItemRenderer"]
        val row = item["musicResponsiveListItemRenderer"]
        return isVideoType(videoType(listOf(two["navigationEndpoint"], row["overlay"], row["flexColumns"][0], item["navigationEndpoint"])))
    }

    private fun explicit(badges: J) = badges.list.any { it["musicInlineBadgeRenderer"]["icon"]["iconType"].str == "MUSIC_EXPLICIT_BADGE" }

    fun continuation(sec: J): String? = sec["continuations"][0]["nextContinuationData"]["continuation"].str

    private fun itemToken(items: List<J>): String? = items.firstNotNullOfOrNull { i ->
        val more = i["continuationItemRenderer"]["continuationEndpoint"]
        (listOf(more) + more["commandExecutorCommand"]["commands"].list).firstNotNullOfOrNull { it["continuationCommand"]["token"].str }
    }

    private fun browseLink(nav: J): BrowseLink? {
        val b = nav["browseEndpoint"]
        return b["browseId"].str?.takeIf(String::isNotEmpty)?.let { BrowseLink(it, b["params"].str?.takeIf(String::isNotEmpty)) }
    }

    // ---------------------------------------------------------------- items

    fun target(nav: J): Target? {
        val id = nav["browseEndpoint"]["browseId"].str ?: return null
        return when (pageType(nav)) {
            ALBUM, "MUSIC_PAGE_TYPE_AUDIOBOOK" -> Target.Album(id)
            ARTIST, CHANNEL -> Target.Artist(id)
            "MUSIC_PAGE_TYPE_LIBRARY_ARTIST" -> Target.Artist(id.removePrefix("MPLA"))
            "MUSIC_PAGE_TYPE_PLAYLIST" -> Target.Playlist(id.removePrefix("VL"))
            SHOW -> Target.Playlist(id)
            else -> null
        }
    }

    /** Whether a run after the first dot is a name, rather than an album, a count or a length. */
    private fun leadsNames(run: J): Boolean = when (pageType(run)) {
        ARTIST, CHANNEL -> true
        null -> run["text"].str?.trim()?.firstOrNull()?.isDigit() == false
        else -> false
    }

    /** A song row: playlists, search, history, album tracks, Quick picks. */
    fun listItem(r: J): Track? {
        val cols = r["flexColumns"].list.map { it["musicResponsiveListItemFlexColumnRenderer"]["text"] }
        val first = cols.firstOrNull() ?: return null
        val title = text(first) ?: return null
        val id = r["playlistItemData"]["videoId"].str
            ?: runs(first).firstNotNullOfOrNull { it["navigationEndpoint"]["watchEndpoint"]["videoId"].str }
            ?: return null
        var artists = mutableListOf<Link>()
        var album: Link? = null
        var duration: Int? = null
        var plays: Long? = null
        val type = videoType(listOf(r["overlay"], r["flexColumns"][0]))
        for (c in 1 until cols.size) {
            val column = runs(cols[c])
            var inArtists = c == 1
            for ((i, run) in column.withIndex()) {
                val name = run["text"].str.orEmpty()
                val kind = pageType(run)
                val link = browseId(run)
                if (inArtists) {
                    val n = name.trim()
                    when {
                        n == "•" -> inArtists = false
                        joinsNames(column, i) -> {}
                        // The kind that leads a search row, in whatever language: unlinked, and a dot after it.
                        i == 0 && kind == null && column.getOrNull(1)?.get("text")?.str?.trim() == "•" && column.getOrNull(2)?.let(::leadsNames) == true -> {}
                        (kind == null || kind == ARTIST || kind == CHANNEL) && parseDuration(n) == null && !n.endsWith(" plays") -> artists += Link(n, link)
                    }
                    if (inArtists) continue
                    if (n == "•") {
                        // A leading kind isn't an artist: the names come after its dot.
                        if (artists.isEmpty() && i == 1) inArtists = true
                        continue
                    }
                }
                when {
                    kind == ARTIST || kind == CHANNEL -> if (artists.none { it.name == name }) artists += Link(name, link)
                    kind == ALBUM -> album = Link(name, link)
                    duration == null && parseDuration(name) != null -> duration = parseDuration(name)
                    name.endsWith(" plays") || name.endsWith("x diputar") -> plays = count(name)
                }
            }
        }
        cols.getOrNull(1)?.let(::showLinks)?.takeIf { it.isNotEmpty() }?.let { artists = it.toMutableList() }
        text(r["fixedColumns"][0]["musicResponsiveListItemFixedColumnRenderer"]["text"])?.let(::parseDuration)?.let { duration = it }
        return Track(
            id = id, title = title, artists = artists, album = album, duration = duration,
            thumbs = thumbs(r["thumbnail"]["musicThumbnailRenderer"]), plays = plays,
            musicVideo = type == "MUSIC_VIDEO_TYPE_OMV", video = isVideoType(type), explicit = explicit(r["badges"]),
            setId = r["playlistItemData"]["playlistSetVideoId"].str,
        )
    }

    /** A podcast episode, on a show's page. */
    private fun episode(r: J): Track? {
        val id = r["onTap"]["watchEndpoint"]["videoId"].str ?: return null
        return Track(id, text(r["title"]) ?: return null, showLinks(r["secondTitle"]), thumbs = thumbs(r["thumbnail"]["musicThumbnailRenderer"]))
    }

    /** A square or round card. */
    fun twoRow(r: J): Card? {
        val title = text(r["title"]) ?: return null
        val nav = r["navigationEndpoint"]
        val pictures = thumbs(r["thumbnailRenderer"]["musicThumbnailRenderer"])
        val names = artistsOrShow(r["subtitle"])
        val video = nav["watchEndpoint"]["videoId"].str
        val list = nav["watchPlaylistEndpoint"]["playlistId"].str
        val target = when {
            video != null -> {
                val type = videoType(listOf(nav))
                Target.Song(Track(video, title, names, thumbs = pictures, musicVideo = type == "MUSIC_VIDEO_TYPE_OMV", video = isVideoType(type), explicit = explicit(r["subtitleBadges"])))
            }
            list != null -> Target.Playlist(list)
            else -> target(nav) ?: return null
        }
        return Card(title, text(r["subtitle"]).orEmpty(), pictures, target, names)
    }

    /** A list row that opens a page: search results, chart artists. */
    fun listCard(r: J): Card? {
        val target = target(r["navigationEndpoint"]) ?: return null
        fun col(i: Int) = r["flexColumns"][i]["musicResponsiveListItemFlexColumnRenderer"]["text"]
        val title = text(col(0)) ?: return null
        return Card(title, text(col(1)).orEmpty(), thumbs(r["thumbnail"]["musicThumbnailRenderer"]), target, artistLinks(col(1)))
    }

    /** A song in a radio or up-next panel. */
    fun panelItem(item: J): Pair<Track, Boolean>? {
        val wrapped = item["playlistPanelVideoWrapperRenderer"]["primaryRenderer"]["playlistPanelVideoRenderer"]
        val r = if (wrapped.isNull) item["playlistPanelVideoRenderer"] else wrapped
        val id = r["videoId"].str ?: return null
        val title = text(r["title"]) ?: return null
        val byline = r["longBylineText"]
        val artists = artistsOrShow(byline).ifEmpty { listOfNotNull(runs(byline).firstOrNull()?.get("text")?.str?.let { Link(it) }) }
        val album = runs(byline).firstOrNull { pageType(it) == ALBUM }?.let { Link(it["text"].str.orEmpty(), browseId(it)) }
        val type = videoType(listOf(r["navigationEndpoint"]))
        val t = Track(id, title, artists, album, text(r["lengthText"])?.let(::parseDuration), thumbs(r), musicVideo = type == "MUSIC_VIDEO_TYPE_OMV", video = isVideoType(type), explicit = explicit(r["badges"]))
        return t to isVideoType(type)
    }

    // ---------------------------------------------------------------- shelves

    fun shelf(s: J, videos: Boolean = true): Shelf? {
        val grid = s["musicGridCarouselShelfViewModel"]
        if (!grid.isNull) return gridShelf(grid)
        val r = s["musicCarouselShelfRenderer"]
        if (r.isNull) return null
        val h = r["header"]["musicCarouselShelfBasicHeaderRenderer"]
        val title = text(h["title"]) ?: return null
        val raw = r["contents"].list
        val items = if (videos) raw else raw.filter { !isVideo(it) || !it["musicResponsiveListItemRenderer"].isNull }
        val more = browseLink(h["moreContentButton"]["buttonRenderer"]["navigationEndpoint"]) ?: browseLink(h["title"]["runs"][0]["navigationEndpoint"])
        val tracks = items.mapNotNull { listItem(it["musicResponsiveListItemRenderer"]) ?: episode(it["musicMultiRowListItemRenderer"]) }
        val cards = items.mapNotNull { twoRow(it["musicTwoRowItemRenderer"]) ?: listCard(it["musicResponsiveListItemRenderer"]) }
        if (tracks.isEmpty() && cards.isEmpty()) return null
        return Shelf(title, text(h["strapline"]), more, cards, tracks)
    }

    /** The view-model form YouTube Music sends the Speed dial in. */
    private fun gridShelf(g: J): Shelf? {
        val title = g["header"]["sectionHeaderViewModel"]["headline"]["content"].str?.ifEmpty { null } ?: "Speed dial"
        val more = browseLink(g["headerTrailingButton"]["buttonViewModel"]["onTap"]["innertubeCommand"])
        val cards = g["contents"].list.mapNotNull { lockup(it["lockupViewModel"]) }
        return if (cards.isEmpty()) null else Shelf(title, more = more, cards = cards)
    }

    private fun lockup(r: J): Card? {
        val meta = r["metadata"]["lockupMetadataViewModel"]
        val title = meta["title"]["content"].str?.ifEmpty { null } ?: return null
        val tap = r["rendererContext"]["commandContext"]["onTap"]["innertubeCommand"]
        val subtitle = meta["metadata"]["contentMetadataViewModel"]["metadataRows"].list
            .flatMap { it["metadataParts"].list }.mapNotNull { it["text"]["content"].str?.ifEmpty { null } }.joinToString(" • ")
        val pictures = r["contentImage"].find("sources")?.list.orEmpty().mapNotNull { s -> s["url"].str?.let { Thumb(it, s["width"].int ?: 0, s["height"].int ?: 0) } }
        val video = tap["watchEndpoint"]["videoId"].str
        val list = tap["watchPlaylistEndpoint"]["playlistId"].str
        val target = when {
            video != null -> Target.Song(Track(video, title, listOfNotNull(subtitle.ifEmpty { null }?.substringAfterLast(" • ")?.let { Link(it) }), thumbs = pictures))
            list != null -> Target.Playlist(list)
            else -> target(tap) ?: return null
        }
        return Card(title, subtitle, pictures, target)
    }

    private fun sections(v: J): J = v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]

    fun home(v: J, videos: Boolean): HomePage {
        val sec = sections(v)
        val chips = sec["header"]["chipCloudRenderer"]["chips"].list.map { it["chipCloudChipRenderer"] }.mapNotNull { c ->
            val selected = c["isSelected"].bool ?: false
            val ep = if (selected) c["onDeselectedCommand"] else c["navigationEndpoint"]
            text(c["text"])?.let { Chip(it, ep["browseEndpoint"]["params"].str, selected) }
        }
        return HomePage(chips, sec["contents"].list.mapNotNull { shelf(it, videos) }, continuation(sec))
    }

    fun homeMore(v: J, videos: Boolean): HomePage {
        val sec = v["continuationContents"]["sectionListContinuation"]
        return HomePage(emptyList(), sec["contents"].list.mapNotNull { shelf(it, videos) }, continuation(sec))
    }

    /** Any page of shelves, grids and lists: a mood, a shelf's More, new releases. */
    fun browse(v: J): BrowsePage {
        val header = v["header"].find("title")?.let(::text).orEmpty()
        val shelves = sections(v)["contents"].list.mapNotNull { s ->
            shelf(s) ?: run {
                val grid = s["gridRenderer"]
                val cards = grid["items"].list.mapNotNull { twoRow(it["musicTwoRowItemRenderer"]) }
                val list = s["musicShelfRenderer"]
                val tracks = list["contents"].list.mapNotNull { listItem(it["musicResponsiveListItemRenderer"]) }
                val rows = list["contents"].list.mapNotNull { listCard(it["musicResponsiveListItemRenderer"]) }
                val title = text(grid["header"]["gridHeaderRenderer"]["title"]) ?: text(list["title"]) ?: ""
                if (cards.isEmpty() && tracks.isEmpty() && rows.isEmpty()) null else Shelf(title, cards = cards + rows, tracks = tracks)
            }
        }
        return BrowsePage(header, shelves)
    }

    fun moods(v: J): List<MoodGroup> = sections(v)["contents"].list.mapNotNull { s ->
        val g = s["gridRenderer"]
        val moods = g["items"].list.mapNotNull { i ->
            val b = i["musicNavigationButtonRenderer"]
            val params = b["clickCommand"]["browseEndpoint"]["params"].str ?: return@mapNotNull null
            Mood(text(b["buttonText"]) ?: return@mapNotNull null, params, b["solid"]["leftStripeColor"].long ?: 0xFF888888)
        }
        if (moods.isEmpty()) null else MoodGroup(text(g["header"]["gridHeaderRenderer"]["title"]).orEmpty(), moods)
    }

    fun charts(v: J): Charts {
        val countries = v["frameworkUpdates"]["entityBatchUpdate"]["mutations"].list.mapNotNull { it["payload"]["musicFormBooleanChoice"]["opaqueToken"].str }
        val top = mutableListOf<Track>()
        val lists = mutableListOf<Card>()
        val artists = mutableListOf<Card>()
        for (i in sections(v)["contents"].list.flatMap { it["musicCarouselShelfRenderer"]["contents"].list }) {
            val card = twoRow(i["musicTwoRowItemRenderer"])
            if (card != null) {
                if (card.target is Target.Playlist) lists += card
                continue
            }
            val r = i["musicResponsiveListItemRenderer"]
            val artist = listCard(r)
            if (artist?.target is Target.Artist) artists += artist else listItem(r)?.let { top += it }
        }
        return Charts(top, lists, artists, countries)
    }

    // ---------------------------------------------------------------- search

    /** A filtered search's rows, or a later page of them. */
    fun search(v: J): SearchPage {
        val rows = mutableListOf<J>()
        var token: String? = null
        val tab = v["contents"]["tabbedSearchResultsRenderer"]["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"].list
        val appended = v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]["continuationItems"].list
        val shelf = v["continuationContents"]["musicShelfContinuation"]
        when {
            tab.isNotEmpty() -> for (s in tab.map { it["musicShelfRenderer"] }.filter { !it.isNull }) {
                rows += s["contents"].list
                token = token ?: continuation(s) ?: itemToken(s["contents"].list)
            }
            appended.isNotEmpty() -> {
                rows += appended
                token = itemToken(appended)
            }
            !shelf.isNull -> {
                rows += shelf["contents"].list
                token = continuation(shelf) ?: itemToken(shelf["contents"].list)
            }
        }
        val items = rows.map { it["musicResponsiveListItemRenderer"] }
        return SearchPage(items.mapNotNull { if (target(it["navigationEndpoint"]) == null) listItem(it) else null }, items.mapNotNull(::listCard), token)
    }

    /** The unfiltered search: the top result, a corrected spelling and the mixed shelves. */
    fun searchLead(v: J): SearchLead {
        val tabs = v["contents"]["tabbedSearchResultsRenderer"]["tabs"].list.map { it["tabRenderer"] }
        val tab = tabs.firstOrNull { it["selected"].bool == true } ?: tabs.firstOrNull() ?: return SearchLead(null, null, emptyList())
        var top: Card? = null
        var corrected: String? = null
        val shelves = mutableListOf<Shelf>()
        for (s in tab["content"]["sectionListRenderer"]["contents"].list) {
            if (top == null) top = topCard(s["musicCardShelfRenderer"])
            val fix = s["itemSectionRenderer"]["contents"].list
            corrected = corrected ?: fix.firstNotNullOfOrNull { text(it["showingResultsForRenderer"]["correctedQuery"]) ?: text(it["didYouMeanRenderer"]["correctedQuery"]) }
            val shelf = s["musicShelfRenderer"]
            val rows = (shelf["contents"].list + fix).map { it["musicResponsiveListItemRenderer"] }.filter { !it.isNull }
            val cards = rows.mapNotNull(::listCard)
            val tracks = rows.mapNotNull { if (target(it["navigationEndpoint"]) == null) listItem(it) else null }
            if (cards.isNotEmpty() || tracks.isNotEmpty()) shelves += Shelf(text(shelf["title"]).orEmpty(), cards = cards, tracks = tracks)
        }
        return SearchLead(top, corrected, shelves)
    }

    private fun topCard(r: J): Card? {
        val title = text(r["title"]) ?: return null
        val nav = r["title"]["runs"][0]["navigationEndpoint"].let { if (it.isNull) r["onTap"] else it }
        val sub = r["subtitle"]
        val pictures = thumbs(r["thumbnail"]["musicThumbnailRenderer"])
        val video = nav["watchEndpoint"]["videoId"].str
        val target = if (video == null) target(nav) ?: return null else {
            val type = videoType(listOf(nav))
            val length = runs(sub).firstNotNullOfOrNull { it["text"].str?.let(::parseDuration) }
            Target.Song(Track(video, title, artistsOrShow(sub), duration = length, thumbs = pictures, musicVideo = type == "MUSIC_VIDEO_TYPE_OMV", video = isVideoType(type), explicit = explicit(r["subtitleBadges"])))
        }
        return Card(title, text(sub).orEmpty(), pictures, target, artistsOrShow(sub))
    }

    fun suggestions(v: J): List<Suggestion> = v["contents"].list.flatMap { it["searchSuggestionsSectionRenderer"]["contents"].list }.mapNotNull { i ->
        val past = i["historySuggestionRenderer"]
        val r = if (past.isNull) i["searchSuggestionRenderer"] else past
        text(r["suggestion"])?.let { Suggestion(it, !past.isNull) }
    }

    // ---------------------------------------------------------------- albums and playlists

    private fun header(two: J): J? {
        val c = two["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"][0]
        return listOf(c["musicResponsiveHeaderRenderer"], c["musicEditablePlaylistDetailHeaderRenderer"]["header"]["musicResponsiveHeaderRenderer"]).firstOrNull { !it.isNull }
    }

    private fun mix(h: J): String? = h["buttons"].list.flatMap { it["menuRenderer"]["items"].list }
        .mapNotNull { it["menuNavigationItemRenderer"]["navigationEndpoint"]["watchPlaylistEndpoint"]["playlistId"].str }
        .firstOrNull { it.startsWith("RDAMPL") }

    fun album(v: J, id: String): Collection? {
        val two = v["contents"]["twoColumnBrowseResultsRenderer"]
        val h = header(two) ?: return null
        val title = text(h["title"]) ?: return null
        val artists = links(h["straplineTextOne"])
        val pictures = thumbs(h["thumbnail"]["musicThumbnailRenderer"])
        val me = Link(title, id)
        val tracks = two["secondaryContents"]["sectionListRenderer"]["contents"].list.flatMap { it["musicShelfRenderer"]["contents"].list }
            .mapNotNull { listItem(it["musicResponsiveListItemRenderer"]) }
            .map { t -> t.copy(thumbs = t.thumbs.ifEmpty { pictures }, artists = t.artists.ifEmpty { artists }, album = t.album ?: me) }
        val saveId = h["buttons"].list.firstNotNullOfOrNull { b ->
            val play = b["musicPlayButtonRenderer"]["playNavigationEndpoint"]
            play["watchPlaylistEndpoint"]["playlistId"].str ?: play["watchEndpoint"]["playlistId"].str
        }
        val subtitle = (listOf(artists.joinToString(", ") { it.name }) + text(h["subtitle"]).orEmpty().split(" • ")).filter { it.isNotBlank() }.joinToString(" • ")
        return Collection(id, true, title, subtitle, artists, text(h["description"]["musicDescriptionShelfRenderer"]["description"]), pictures, tracks, saveId, mix(h), false, null)
    }

    private fun listRows(items: List<J>): List<Track> = items.mapNotNull { i ->
        val r = i["musicResponsiveListItemRenderer"]
        when {
            r.isNull -> episode(i["musicMultiRowListItemRenderer"])
            // Hidden, private or blocked here: queued, it would only fail.
            r["musicItemRendererDisplayPolicy"].str == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT" -> null
            else -> listItem(r)
        }
    }

    fun playlist(v: J, id: String): Collection? {
        val two = v["contents"]["twoColumnBrowseResultsRenderer"]
        val h = header(two) ?: return null
        val first = two["secondaryContents"]["sectionListRenderer"]["contents"][0]
        val shelf = if (first["musicPlaylistShelfRenderer"].isNull) first["musicShelfRenderer"] else first["musicPlaylistShelfRenderer"]
        val rows = shelf["contents"].list
        val face = h["facepile"]["avatarStackViewModel"]
        val owners = listOfNotNull(face["text"]["content"].str?.let { Link(it, face["rendererContext"]["commandContext"]["onTap"]["innertubeCommand"]["browseEndpoint"]["browseId"].str) }) + links(h["straplineTextOne"])
        val th = h["thumbnail"].let { if (it["musicThumbnailRenderer"].isNull) it["croppedSquareThumbnailRenderer"] else it["musicThumbnailRenderer"] }
        val owned = !two["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"][0]["musicEditablePlaylistDetailHeaderRenderer"].isNull
        val subtitle = listOfNotNull(owners.firstOrNull()?.name, text(h["secondSubtitle"])).joinToString(" • ")
        return Collection(
            id, false, text(h["title"]) ?: return null, subtitle, owners.filter { it.id != null },
            text(h["description"]["musicDescriptionShelfRenderer"]["description"]), thumbs(th), listRows(rows), id, mix(h), owned,
            itemToken(rows) ?: continuation(shelf),
        )
    }

    /** Library › Songs, which is one plain shelf. */
    fun librarySongs(v: J): Pair<List<Track>, String?> {
        val shelf = sections(v)["contents"].list.map { it["musicShelfRenderer"] }.firstOrNull { !it.isNull } ?: return emptyList<Track>() to null
        val rows = shelf["contents"].list
        return listRows(rows) to (itemToken(rows) ?: continuation(shelf))
    }

    fun playlistMore(v: J): Pair<List<Track>, String?> {
        val items = v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]["continuationItems"].list
        if (items.isNotEmpty()) return listRows(items) to itemToken(items)
        val c = v["continuationContents"]
        val shelf = if (c["musicPlaylistShelfContinuation"].isNull) c["musicShelfContinuation"] else c["musicPlaylistShelfContinuation"]
        val rows = shelf["contents"].list
        return listRows(rows) to (itemToken(rows) ?: continuation(shelf))
    }

    fun history(v: J): List<Track> = sections(v)["contents"].list.flatMap { it["musicShelfRenderer"]["contents"].list }
        .mapNotNull { listItem(it["musicResponsiveListItemRenderer"]) }.distinctBy { it.id }

    // ---------------------------------------------------------------- library grids and lists

    /** A library page's cards, however it was asked for, and the next page's token. */
    fun library(v: J): Pair<List<Card>, String?> {
        val appended = v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]["continuationItems"].list
        if (appended.isNotEmpty()) return cards(appended) to itemToken(appended)
        for (more in listOf(v["continuationContents"]["gridContinuation"], v["continuationContents"]["musicShelfContinuation"])) {
            if (!more.isNull) {
                val items = more["items"].list + more["contents"].list
                return cards(items) to (continuation(more) ?: itemToken(items))
            }
        }
        val list = v["continuationContents"]["sectionListContinuation"]["contents"].list + sections(v)["contents"].list
        var token: String? = null
        val out = list.flatMap { s ->
            val g = if (s["gridRenderer"].isNull) s["musicShelfRenderer"] else s["gridRenderer"]
            val items = g["items"].list + g["contents"].list
            token = token ?: continuation(g) ?: itemToken(items)
            cards(items)
        }
        return out to token
    }

    private fun cards(items: List<J>): List<Card> = items.mapNotNull { twoRow(it["musicTwoRowItemRenderer"]) ?: listCard(it["musicResponsiveListItemRenderer"]) }

    // ---------------------------------------------------------------- artists

    fun artist(v: J, id: String): ArtistPage? {
        val h = listOf("musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer").map { v["header"][it] }.firstOrNull { !it.isNull } ?: return null
        val name = text(h["title"]) ?: return null
        val sub = h["subscriptionButton"]["subscribeButtonRenderer"]
        var top = emptyList<Track>()
        var topList: String? = null
        var about = text(h["description"])
        val shelves = mutableListOf<Shelf>()
        for (s in sections(v)["contents"].list) {
            val list = s["musicShelfRenderer"]
            if (!list.isNull && top.isEmpty()) {
                top = list["contents"].list.mapNotNull { listItem(it["musicResponsiveListItemRenderer"]) }
                topList = (list["bottomEndpoint"]["browseEndpoint"]["browseId"].str ?: list["title"]["runs"][0]["navigationEndpoint"]["browseEndpoint"]["browseId"].str)?.removePrefix("VL")
                continue
            }
            about = about ?: text(s["musicDescriptionShelfRenderer"]["description"])
            shelf(s)?.let { shelves += it }
        }
        return ArtistPage(
            id, name, thumbs(h["thumbnail"]["musicThumbnailRenderer"]), text(sub["subscriberCountText"]) ?: text(sub["shortSubscriberCountText"]),
            sub["subscribed"].bool ?: false, sub["channelId"].str, h["startRadioButton"]["buttonRenderer"]["navigationEndpoint"]["watchEndpoint"]["playlistId"].str,
            about, top, topList, shelves,
        )
    }

    // ---------------------------------------------------------------- next

    private fun watchTabs(v: J) = v["contents"]["singleColumnMusicWatchNextResultsRenderer"]["tabbedRenderer"]["watchNextTabbedResultsRenderer"]["tabs"].list.map { it["tabRenderer"] }

    /** A radio page: its songs, each with whether it's a video, and the next page's token. */
    fun radio(v: J): Pair<List<Pair<Track, Boolean>>, String?> {
        val first = watchTabs(v).firstOrNull()?.get("content")?.get("musicQueueRenderer")?.get("content")?.get("playlistPanelRenderer") ?: J(null)
        val panel = if (first.isNull) v["continuationContents"]["playlistPanelContinuation"] else first
        return panel["contents"].list.mapNotNull(::panelItem) to panel["continuations"][0]["nextRadioContinuationData"]["continuation"].str
    }

    /** The page id of a song's Lyrics (`MPLY`) or Related (`MPTR`) tab. */
    fun tabId(v: J, prefix: String): String? = watchTabs(v).firstNotNullOfOrNull { t -> t["endpoint"]["browseEndpoint"]["browseId"].str?.takeIf { it.startsWith(prefix) } }

    fun plainLyrics(v: J): String? = v["contents"]["sectionListRenderer"]["contents"].list
        .mapNotNull { text(it["musicDescriptionShelfRenderer"]["description"]) }.joinToString("").ifBlank { null }

    fun related(v: J): List<Shelf> = v["contents"]["sectionListRenderer"]["contents"].list.mapNotNull { shelf(it) }

    fun likeStatus(v: J, id: String): Boolean? = v["playerOverlays"]["playerOverlayRenderer"]["actions"].list.map { it["likeButtonRenderer"] }
        .firstOrNull { it["target"]["videoId"].str == id }?.get("likeStatus")?.str?.let { it == "LIKE" }

    fun commentsToken(v: J): String? {
        val tabs = watchTabs(v)
        val tab = tabs.firstOrNull { it["title"].str == "Comments" } ?: tabs.firstOrNull { !it["content"]["sectionListRenderer"].isNull }
        return tab?.get("content")?.findString("continuation") ?: tab?.get("content")?.findString("token")
    }

    fun comments(v: J): CommentPage {
        val muts = v["frameworkUpdates"]["entityBatchUpdate"]["mutations"].list.mapNotNull { m -> m["entityKey"].str?.let { it to m["payload"] } }.toMap()
        fun token(more: J) = more["continuationEndpoint"]["continuationCommand"]["token"].str ?: more["button"]["buttonRenderer"]["command"]["continuationCommand"]["token"].str
        var next: String? = null
        val out = mutableListOf<Comment>()
        val items = v["onResponseReceivedEndpoints"].list.flatMap { it["reloadContinuationItemsCommand"]["continuationItems"].list + it["appendContinuationItemsAction"]["continuationItems"].list }
        for (i in items) {
            val thread = i["commentThreadRenderer"]
            val vm = (if (thread.isNull) i["commentViewModel"] else thread["commentViewModel"]).let { if (it["commentViewModel"].isNull) it else it["commentViewModel"] }
            val e = vm["commentKey"].str?.let { muts[it] }?.get("commentEntityPayload")
            if (e != null) {
                val replies = thread["replies"]["commentRepliesRenderer"]
                out += Comment(
                    vm["commentId"].str.orEmpty(), e["author"]["displayName"].str.orEmpty(), e["author"]["avatarThumbnailUrl"].str.orEmpty(),
                    e["properties"]["publishedTime"].str.orEmpty(), e["properties"]["content"]["content"].str.orEmpty(),
                    e["toolbar"]["likeCountNotliked"].str.orEmpty(), e["toolbar"]["replyCount"].text.orEmpty(),
                    (replies["subThreads"].list + replies["contents"].list).firstNotNullOfOrNull { token(it["continuationItemRenderer"]) },
                )
            } else if (!i["continuationItemRenderer"].isNull) next = token(i["continuationItemRenderer"])
        }
        return CommentPage(out, next)
    }

    fun account(v: J): Account? {
        val h = v.find("activeAccountHeaderRenderer") ?: return null
        return text(h["accountName"])?.let { Account(it, h["accountPhoto"]["thumbnails"].list.lastOrNull()?.get("url")?.str) }
    }
}
