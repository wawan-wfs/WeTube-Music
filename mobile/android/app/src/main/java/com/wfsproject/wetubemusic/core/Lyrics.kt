package com.wfsproject.wetubemusic.core

import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

@Serializable
data class LyricWord(val start: Long, val end: Long, val text: String)

@Serializable
data class LyricLine(val start: Long, val end: Long, val text: String, val words: List<LyricWord> = emptyList(), val background: String? = null)

@Serializable
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String) {
    /** The line being sung at [ms], or -1 before the first. */
    fun lineAt(ms: Long): Int {
        if (!synced) return -1
        var lo = 0
        var hi = lines.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].start <= ms) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    /** As a `.lrc` file, which the downloads carry. */
    fun toLrc(): String = if (!synced) lines.joinToString("\n") { it.text } else lines.joinToString("\n") {
        "[%02d:%02d.%02d]%s".format(java.util.Locale.ROOT, it.start / 60_000, it.start / 1000 % 60, it.start / 10 % 100, it.text)
    }
}

object LyricsParser {
    private val STAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val WORD = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")
    private val OFFSET = Regex("\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)

    private fun MatchResult.ms(): Long {
        val (m, s, f) = destructured
        return m.toLong() * 60_000 + s.toLong() * 1000 + f.padEnd(3, '0').take(3).toLong()
    }

    /** LRC, with or without a time for every word. */
    fun lrc(text: String, source: String): Lyrics? {
        // A positive offset shows the lyrics sooner.
        val offset = OFFSET.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val lines = text.lines().flatMap { raw ->
            var rest = raw.trim()
            val stamps = mutableListOf<Long>()
            while (true) {
                val m = STAMP.matchAt(rest, 0) ?: break
                stamps += (m.ms() - offset).coerceAtLeast(0)
                rest = rest.substring(m.range.last + 1).trimStart()
            }
            if (stamps.isEmpty()) return@flatMap emptyList()
            val marks = WORD.findAll(rest).toList()
            val words = marks.mapIndexedNotNull { i, m ->
                val piece = rest.substring(m.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: rest.length)
                val start = (m.ms() - offset).coerceAtLeast(0)
                if (piece.isBlank()) null else LyricWord(start, marks.getOrNull(i + 1)?.let { (it.ms() - offset).coerceAtLeast(start) } ?: -1, piece)
            }
            val plain = WORD.replace(rest, "").trim()
            stamps.map { LyricLine(it, -1, plain, if (stamps.size == 1) words else emptyList()) }
        }.sortedBy { it.start }
        if (lines.none { it.text.isNotEmpty() }) return null
        val timed = lines.mapIndexed { i, l ->
            val end = lines.getOrNull(i + 1)?.start ?: (l.start + 5000)
            l.copy(end = end, words = l.words.map { if (it.end < 0) it.copy(end = end) else it })
        }
        return Lyrics(timed, true, source)
    }

    fun plain(text: String, source: String): Lyrics? =
        text.trim().takeIf { it.isNotEmpty() }?.let { t -> Lyrics(t.lines().map { LyricLine(0, 0, it.trim()) }, false, source) }

    /** `12.3s`, `1:02.5`, `1:02:03.4` or `500ms`. */
    fun time(s: String?): Long? {
        val t = s?.trim() ?: return null
        return when {
            t.endsWith("ms") -> t.dropLast(2).toDoubleOrNull()?.toLong()
            t.endsWith("s") -> t.dropLast(1).toDoubleOrNull()?.let { (it * 1000).toLong() }
            else -> t.split(':').map { it.toDoubleOrNull() ?: return null }.fold(0.0) { a, b -> a * 60 + b }.let { (it * 1000 + 0.5).toLong() }
        }
    }

    private val TOKEN = Regex("<!--.*?-->|<[^>]*>|[^<]+", RegexOption.DOT_MATCHES_ALL)
    private val ATTR = Regex("([\\w:.-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("&#(x?)([0-9a-fA-F]+);")) { m -> m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)?.let { String(Character.toChars(it)) } ?: "" }
        .replace("&amp;", "&")

    /**
     * TTML, the format of word-by-word lyrics. Read by hand rather than by an XML parser,
     * since files with prefixes nothing declares are common and those refuse them.
     */
    fun ttml(xml: String, source: String): Lyrics? {
        class Span(val begin: Long?, val end: Long?, val role: String?)

        val lines = mutableListOf<LyricLine>()
        val spans = ArrayDeque<Span>()
        var inBody = false
        var line: Pair<Long, Long>? = null
        var text = StringBuilder()
        var back = StringBuilder()
        var words = mutableListOf<LyricWord>()
        for (m in TOKEN.findAll(xml)) {
            val tok = m.value
            if (!tok.startsWith("<")) {
                if (line == null) continue
                // Line breaks between tags are the file's layout, not a space in the lyrics.
                if (tok.isBlank() && '\n' in tok) continue
                val piece = unescape(tok).replace(Regex("\\s+"), " ")
                if (spans.any { it.role == "x-translation" || it.role == "x-roman" }) continue
                if (spans.any { it.role == "x-bg" }) {
                    back.append(piece)
                    continue
                }
                text.append(piece)
                val timed = spans.lastOrNull()?.takeIf { it.begin != null }
                if (timed != null && piece.isNotBlank()) {
                    words += LyricWord(timed.begin!!, timed.end ?: timed.begin, piece)
                } else if (words.isNotEmpty()) {
                    words[words.lastIndex] = words.last().let { it.copy(text = it.text + piece) }
                }
                continue
            }
            if (tok.startsWith("<!") || tok.startsWith("<?")) continue
            val closing = tok.startsWith("</")
            val name = tok.trim('<', '>', '/').trimStart().takeWhile { !it.isWhitespace() }.substringAfter(':')
            val attrs = if (closing) emptyMap() else ATTR.findAll(tok).associate { a -> a.groupValues[1] to (a.groupValues[3].ifEmpty { a.groupValues[4] }) }
            when {
                name == "body" -> inBody = !closing
                !inBody -> {}
                name == "p" && !closing -> {
                    val begin = time(attrs["begin"])
                    line = (begin ?: -1) to (time(attrs["end"]) ?: begin ?: -1)
                    text = StringBuilder()
                    back = StringBuilder()
                    words = mutableListOf()
                    spans.clear()
                }
                name == "p" -> {
                    val (begin, end) = line ?: continue
                    val t = text.toString().trim()
                    val b = back.toString().trim().ifEmpty { null }
                    if (t.isNotEmpty() || b != null) {
                        lines += LyricLine(if (begin >= 0) begin else words.firstOrNull()?.start ?: -1, if (end >= 0) end else words.lastOrNull()?.end ?: -1, t.ifEmpty { b!! }, words, if (t.isEmpty()) null else b)
                    }
                    line = null
                }
                name == "span" && closing -> spans.removeLastOrNull()
                name == "span" && !tok.endsWith("/>") -> spans.addLast(Span(time(attrs["begin"]), time(attrs["end"]), attrs.entries.firstOrNull { it.key.endsWith("role") }?.value))
                name == "br" && line != null -> text.append(' ')
            }
        }
        if (lines.isEmpty()) return null
        val synced = lines.all { it.start >= 0 }
        return Lyrics(if (synced) lines.sortedBy { it.start } else lines.map { LyricLine(0, 0, it.text) }, synced, source)
    }

    fun any(text: String, source: String): Lyrics? = when {
        "<tt" in text -> ttml(text, source)
        STAMP.containsMatchIn(text) -> lrc(text, source)
        else -> plain(text, source)
    }
}

/** Finds a song's lyrics: word by word where anyone has timed them so, then line by line, then plain. */
class LyricsFinder(private val music: YouTubeMusic, private val cacheDir: File) {
    init {
        cacheDir.mkdirs()
    }

    private fun file(id: String) = File(cacheDir, MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) } + ".json")

    fun cached(id: String): Lyrics? = runCatching { AppJson.decodeFromString<Lyrics>(file(id).readText()) }.getOrNull()

    fun keep(id: String, l: Lyrics) {
        runCatching { file(id).writeText(AppJson.encodeToString(Lyrics.serializer(), l)) }
    }

    fun forget(id: String) {
        file(id).delete()
    }

    suspend fun find(t: Track): Lyrics? {
        cached(t.id)?.let { return it }
        var best: Lyrics? = null
        var failed: Exception? = null
        for (source in listOf(::unison, ::lrclib, ::youtube)) {
            try {
                val l = source(t) ?: continue
                if (l.synced) {
                    best = l
                    break
                }
                best = best ?: l
            } catch (e: java.io.IOException) {
                failed = e
            }
        }
        best?.let { keep(t.id, it) }
        if (best == null && failed != null) throw failed
        return best
    }

    private suspend fun unison(t: Track): Lyrics? {
        if (t.isLocal) return null
        val url = "https://unison.betterlyrics.org/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("v", t.id).addQueryParameter("song", t.title).addQueryParameter("artist", t.artistLine)
            .apply {
                t.duration?.let { addQueryParameter("duration", it.toString()) }
                t.album?.let { addQueryParameter("album", it.name) }
            }.build()
        val v = get404(url.toString()) ?: return null
        val text = v["data"]["lyrics"].str ?: return null
        return LyricsParser.any(text, "Unison")
    }

    private suspend fun lrclib(t: Track): Lyrics? {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", t.title).addQueryParameter("artist_name", t.artists.firstOrNull()?.name ?: "").build()
        val hits = get404(url.toString())?.list.orEmpty().filter { h ->
            val d = h["duration"].double
            t.duration == null || d == null || kotlin.math.abs(d - t.duration) <= 3
        }
        hits.firstNotNullOfOrNull { h -> h["syncedLyrics"].str?.let { LyricsParser.lrc(it, "LRCLIB") } }?.let { return it }
        return hits.firstNotNullOfOrNull { h -> h["plainLyrics"].str?.let { LyricsParser.plain(it, "LRCLIB") } }
    }

    private suspend fun youtube(t: Track): Lyrics? = if (t.isLocal) null else music.plainLyrics(t.id)?.let { LyricsParser.plain(it, "YouTube Music") }

    private suspend fun get404(url: String): J? = try {
        Http.json(Request.Builder().url(url).header("User-Agent", Http.APP_UA).build())
    } catch (e: HttpError) {
        if (e.status in 400..499) null else throw e
    }

    /** Every line in [language], in order. */
    suspend fun translate(lines: List<String>, language: String): List<String> {
        val out = mutableListOf<String>()
        // The free endpoint turns down long texts.
        var i = 0
        while (i < lines.size) {
            var n = 0
            val part = lines.drop(i).takeWhile { l -> n += l.length + 1; n < 3000 }.ifEmpty { listOf(lines[i].take(2900)) }
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$language&dt=t"
            val v = Http.json(Request.Builder().url(url).header("User-Agent", Http.UA).post(FormBody.Builder().add("q", part.joinToString("\n")).build()).build())
            val text = v[0].list.mapNotNull { it[0].str }.joinToString("").split('\n')
            out += List(part.size) { text.getOrNull(it)?.trim().orEmpty() }
            i += part.size
        }
        return out
    }
}
