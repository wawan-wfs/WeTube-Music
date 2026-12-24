package com.wfsproject.wetubemusic.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** New versions, from the project's own releases on GitHub. */
object Updater {
    data class Update(val version: String, val notes: String, val url: String, val sha256: String?, val page: String)

    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.trimStart('v').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val (x, y) = parts(a) to parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    fun read(releases: J, current: String): Update? = releases.list.asSequence()
        .filter { it["draft"].bool != true && it["prerelease"].bool != true }
        .mapNotNull { r ->
            val apk = r["assets"].list.firstOrNull { a -> a["name"].str?.let { it.endsWith(".apk") && "android" in it } == true } ?: return@mapNotNull null
            val tag = r["tag_name"].str ?: return@mapNotNull null
            Update(tag.trimStart('v'), r["body"].str.orEmpty(), apk["browser_download_url"].str ?: return@mapNotNull null, apk["digest"].str?.removePrefix("sha256:"), r["html_url"].str.orEmpty())
        }
        .firstOrNull { newer(it.version, current) }

    suspend fun check(current: String): Update? =
        read(Http.json(Request.Builder().url("https://api.github.com/repos/wawan-wfs/WeTube-Music/releases?per_page=10").header("User-Agent", Http.APP_UA).header("Accept", "application/vnd.github+json").build()), current)

    /** The APK, checked against the digest GitHub publishes for it. */
    suspend fun download(u: Update, dir: File, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val file = File(dir, "WeTubeMusic-${u.version}.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        Http.client.newCall(Request.Builder().url(u.url).header("User-Agent", Http.APP_UA).build()).await().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty")
            val total = body.contentLength().coerceAtLeast(1)
            file.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                val input = body.byteStream()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    hash.update(buf, 0, n)
                    done += n
                    progress(done.toFloat() / total)
                }
            }
        }
        if (u.sha256 != null && u.sha256 != hash.digest().joinToString("") { "%02x".format(it) }) {
            file.delete()
            throw IOException("The download doesn't match its checksum")
        }
        file
    }
}
