package com.wfsproject.wetubemusic.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Writes a song's title, artist, cover and lyrics into an MP4 file, as iTunes does.
 * Android can put audio in an MP4 file but has nothing that tags one.
 */
object Mp4Tags {
    class Tags(val title: String, val artist: String, val album: String?, val lyrics: String?, val cover: ByteArray?, val comment: String? = null)

    private class Box(val type: String, val at: Long, val header: Int, val size: Long)

    private fun atom(type: String, vararg parts: ByteArray): ByteArray {
        val size = 8 + parts.sumOf { it.size }
        return ByteArrayOutputStream(size).apply {
            write(ByteBuffer.allocate(4).putInt(size).array())
            write(type.toByteArray(Charsets.ISO_8859_1))
            parts.forEach { write(it) }
        }.toByteArray()
    }

    private fun data(kind: Int, value: ByteArray) = atom("data", ByteBuffer.allocate(8).putInt(kind).putInt(0).array(), value)

    fun udta(t: Tags): ByteArray {
        fun text(type: String, s: String?) = if (s.isNullOrEmpty()) ByteArray(0) else atom(type, data(1, s.toByteArray()))
        val png = t.cover != null && t.cover.size > 4 && t.cover[0] == 0x89.toByte()
        val ilst = atom(
            "ilst",
            text("\u00a9nam", t.title), text("\u00a9ART", t.artist), text("aART", t.artist), text("\u00a9alb", t.album),
            text("\u00a9lyr", t.lyrics), text("\u00a9cmt", t.comment),
            if (t.cover == null) ByteArray(0) else atom("covr", data(if (png) 14 else 13, t.cover)),
        )
        val hdlr = atom("hdlr", ByteArray(8), "mdirappl".toByteArray(), ByteArray(9))
        return atom("udta", atom("meta", ByteArray(4), hdlr, ilst))
    }

    private fun boxes(f: RandomAccessFile, from: Long, to: Long): List<Box> {
        val out = mutableListOf<Box>()
        var at = from
        while (at + 8 <= to) {
            f.seek(at)
            var size = f.readInt().toLong() and 0xffffffffL
            val type = ByteArray(4).also { f.readFully(it) }.toString(Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                size = f.readLong()
                header = 16
            } else if (size == 0L) {
                size = to - at
            }
            if (size < header || at + size > to) break
            out += Box(type, at, header, size)
            at += size
        }
        return out
    }

    /** Moves the sample offsets in a `moov` box by [by], for data that comes after it. */
    private fun shift(moov: ByteArray, from: Int, to: Int, by: Long) {
        val b = ByteBuffer.wrap(moov)
        var at = from
        while (at + 8 <= to) {
            val size = b.getInt(at)
            val type = String(moov, at + 4, 4, Charsets.ISO_8859_1)
            if (size < 8 || at + size > to) return
            when (type) {
                "trak", "mdia", "minf", "stbl" -> shift(moov, at + 8, at + size, by)
                "stco" -> repeat(b.getInt(at + 12)) { i -> (at + 16 + i * 4).let { p -> b.putInt(p, (b.getInt(p) + by).toInt()) } }
                "co64" -> repeat(b.getInt(at + 12)) { i -> (at + 16 + i * 8).let { p -> b.putLong(p, b.getLong(p) + by) } }
            }
            at += size
        }
    }

    fun write(file: File, out: File, tags: Tags) {
        RandomAccessFile(file, "r").use { f ->
            val top = boxes(f, 0, f.length())
            val moov = top.first { it.type == "moov" }
            val mdat = top.first { it.type == "mdat" }
            val body = ByteArray(moov.size.toInt() - moov.header).also { f.seek(moov.at + moov.header); f.readFully(it) }
            // The muxer's own tags are replaced: a file has one set.
            val kept = ByteArrayOutputStream()
            var at = 0
            val b = ByteBuffer.wrap(body)
            while (at + 8 <= body.size) {
                val size = b.getInt(at)
                if (size < 8 || at + size > body.size) break
                if (String(body, at + 4, 4, Charsets.ISO_8859_1) != "udta") kept.write(body, at, size)
                at += size
            }
            val inside = kept.toByteArray()
            val extra = udta(tags)
            val total = 8L + inside.size + extra.size
            if (moov.at < mdat.at) shift(inside, 0, inside.size, total - moov.size)
            out.outputStream().buffered(1 shl 16).use { o ->
                for (box in top) {
                    if (box === moov) {
                        o.write(atom("moov", inside, extra))
                        continue
                    }
                    f.seek(box.at)
                    val buf = ByteArray(1 shl 16)
                    var left = box.size
                    while (left > 0) {
                        val n = f.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                        if (n < 0) break
                        o.write(buf, 0, n)
                        left -= n
                    }
                }
            }
        }
    }
}
