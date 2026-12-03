package com.rentalx.playa.data.lyrics

import android.content.Context
import android.net.Uri
import com.rentalx.playa.data.DebugLog as Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The lyrics already sitting inside a downloaded file.
 *
 * The read side of what the download path wrote — see `MediaTagger`, and the
 * three taggers under it. A track that was downloaded had its lyrics fetched
 * once, at download time, and written into the file; asking four servers for
 * them again every time it is played is a network round trip to arrive at a
 * string that is already on disk, and it is the reason a downloaded song showed
 * nothing at all with the connection off.
 *
 * Two fields are read, in this order:
 *
 *  - `PLAYA_LYRICS`, this app's own, holding the "enhanced" A2 form with the
 *    word timings intact — see [toEnhancedLrc].
 *  - the container's standard lyrics field, holding plain `[mm:ss.xx]` LRC.
 *
 * The second is what every other player reads and what older downloads have,
 * so it is the fallback rather than the exception. Preferring the first is what
 * keeps a downloaded song lighting up word by word instead of a line at a time.
 *
 * Never throws. A file that isn't one of the three containers, or is one and
 * has no lyrics in it, is a null — the caller falls back to the network, which
 * is exactly what it did before this existed.
 *
 * ### Offline packages
 *
 * One kind of download has no container to have been written into: an HLS or
 * DASH stream is saved as a directory of fMP4 segments behind a playlist, and
 * its `localUri` points at that playlist. `OfflineHls` and `OfflineDash` write
 * the lyrics beside it as a `lyrics.lrc` sidecar for exactly that reason — so
 * [sidecar] is tried first, and a package's lyrics come back the same shape as
 * a tagged file's. Without it those tracks fetched their lyrics from the
 * network on every play and showed none at all offline, which is the failure
 * this whole object exists to prevent.
 */
object EmbeddedLyrics {

    private const val TAG = "Playa"

    /**
     * Most bytes worth pulling to find a tag.
     *
     * A cap rather than a size: this reads whatever region of the file holds
     * the metadata, and that region is small in all three containers — but its
     * length is stated *by the file*, so a corrupt or hostile one could claim
     * any number at all. `LyricsTag` caps what it writes at 64k, so anything
     * past this is not a tag this app produced.
     */
    private const val MAX_TAG_BYTES = 8 * 1024 * 1024

    /**
     * The lyrics inside [uriString], or null when it has none worth showing.
     *
     * Touches the filesystem, so it runs on [Dispatchers.IO] regardless of
     * where it is called from.
     */
    suspend fun forUri(context: Context, uriString: String): List<LyricLine>? =
        withContext(Dispatchers.IO) {
            val raw = runCatching { read(context, Uri.parse(uriString)) }
                .onFailure { Log.d(TAG, "no embedded lyrics in $uriString: ${it.message}") }
                .getOrNull()
                ?: return@withContext null
            // The same last pass the network sources get, so a downloaded track
            // and a streamed one draw their backing vocals the same way.
            LrcLib.parseLrc(raw).takeIf { lines -> lines.any { it.text.isNotBlank() } }
                ?.withBackgroundVocals()
        }

    /** The raw LRC text for the file, preferring this app's word-timed field. */
    private fun read(context: Context, uri: Uri): String? {
        sidecar(uri.path.takeIf { uri.scheme == "file" })?.let { return it }
        val seekableResult = readSeekableUri(context, uri)
        if (seekableResult.handled) return seekableResult.lyrics
        return open(context, uri)?.use { fromBytes(it.readAtMost(MAX_TAG_BYTES)) }
    }

    private class SeekableRead(val handled: Boolean, val lyrics: String?)

    private fun readSeekableUri(context: Context, uri: Uri): SeekableRead = runCatching {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)?.takeIf(File::isFile) ?: return SeekableRead(true, null)
            FileInputStream(file).use { fis ->
                SeekableRead(true, readSeekable(fis.channel))
            }
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val channel = fis.channel
                    val size = channel.size()
                    if (size <= 0L) return@use SeekableRead(false, null)
                    SeekableRead(true, readSeekable(channel, size))
                }
            } ?: SeekableRead(false, null)
        }
    }.getOrElse { SeekableRead(false, null) }

    internal fun readSeekable(channel: FileChannel, knownSize: Long? = null): String? {
        val fileSize = knownSize ?: channel.size()
        if (fileSize <= 0L) return null
        val headLen = minOf(fileSize, MAX_TAG_BYTES.toLong()).toInt()
        val head = readChannelExact(channel, 0L, headLen)
        fromBytes(head)?.let { return it }
        if (fileSize <= MAX_TAG_BYTES) return null

        val found = when {
            head.startsWith(MATROSKA_MAGIC) -> {
                val tailLen = minOf(fileSize, MAX_TAG_BYTES.toLong()).toInt()
                val tail = readChannelExact(channel, fileSize - tailLen, tailLen)
                matroska(tail)
            }
            head.isMp4() -> mp4FromChannel(channel, fileSize)
            else -> null
        }
        return found?.takeIf { it.isNotBlank() }
    }

    /**
     * The `lyrics.lrc` written next to the offline package playlist at [path].
     *
     * Recognised by the playlist rather than by the directory it sits in: the
     * package lives under a path this module has no business knowing, and a
     * local `.m3u8` is only ever one of these packages — nothing else in the
     * app saves a playlist to disk. What the sidecar holds is the enhanced A2
     * form where the download found one, which is why it is preferred over a
     * container search rather than used as a fallback to it.
     *
     * Takes the path rather than the `Uri` it came out of so the pairing with
     * the writers can be tested on a real directory, without a device.
     */
    internal fun sidecar(path: String?): String? {
        val playlist = path?.let(::File)?.takeIf { it.name.endsWith(".m3u8", ignoreCase = true) }
            ?: return null
        val file = File(playlist.parentFile ?: return null, "lyrics.lrc")
        // Bounded for the same reason [MAX_TAG_BYTES] is: this is read into a
        // string, and the size on disk is the only thing that says how big one.
        if (!file.isFile || file.length() !in 1..MAX_TAG_BYTES.toLong()) return null
        return runCatching { file.readText() }
            .onFailure { Log.d(TAG, "could not read $file: ${it.message}") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * The raw LRC text in [head], whichever of the three containers it is.
     *
     * Split from [read] so the parsing can be tested against bytes a tagger
     * just produced, without a device or a `Context` in the way — the round
     * trip is the only thing that proves a reader and a writer agree.
     */
    internal fun fromBytes(head: ByteArray): String? {
        val found = when {
            head.startsWith(FLAC_MAGIC) -> flac(head)
            head.startsWith(MATROSKA_MAGIC) -> matroska(head)
            head.startsWith(ID3_MAGIC) -> id3v2(head)
            head.isMp4() -> mp4(head)
            else -> null
        }
        return found?.takeIf { it.isNotBlank() }
    }

    private fun open(context: Context, uri: Uri): InputStream? =
        if (uri.scheme == "file") {
            uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
        } else {
            context.contentResolver.openInputStream(uri)
        }

    // ---- MP4 / M4A ----------------------------------------------------------

    /**
     * The `©lyr` atom's text, or this app's freeform one where it is present.
     *
     * Both live under `moov/udta/meta/ilst`, and the search is scoped to `moov`
     * rather than run over the file: a four-byte pattern turns up in audio data
     * often enough that scanning the whole thing would eventually read a frame
     * as a tag. Inside `moov` the same pattern is a tag or it is nothing.
     */
    private fun mp4(bytes: ByteArray): String? {
        val moov = topLevelBox(bytes, "moov") ?: return null
        // Exclusive, and deliberately so: the lyrics are the last item written
        // into `ilst`, so their value ends exactly on `moov`'s own end — an
        // inclusive bound here rejects the one atom this is looking for.
        val end = moov.last + 1
        return ilstText(bytes, moov.first, end, freeform = true)
            ?: ilstText(bytes, moov.first, end, freeform = false)
    }

    /**
     * The bounds of a top-level box, without walking into it.
     *
     * `moov` is not required to come before the audio — a file written without
     * the faststart pass puts it after `mdat` — so this steps box to box rather
     * than assuming a position.
     */
    private fun topLevelBox(bytes: ByteArray, type: String): IntRange? {
        var pos = 0
        while (pos + 8 <= bytes.size) {
            val declared = readU32(bytes, pos)
            var headerLen = 8
            var size = declared
            if (declared == 1L) {
                if (pos + 16 > bytes.size) return null
                size = readU64(bytes, pos + 8)
                headerLen = 16
            } else if (declared == 0L) {
                size = (bytes.size - pos).toLong()
            }
            if (size < headerLen || size > Int.MAX_VALUE) return null
            val end = (pos + size).toInt().coerceAtMost(bytes.size)
            if (String(bytes, pos + 4, 4, Charsets.ISO_8859_1) == type) return pos until end
            pos += size.toInt()
        }
        return null
    }

    /**
     * The text of the lyrics item inside [within].
     *
     * [freeform] picks which of the two: this app's `----` item, whose name is
     * carried in a `name` box beside the value, or the standard `©lyr`, whose
     * four-byte type *is* the name. They are stored differently enough that one
     * search cannot find both.
     */
    private fun ilstText(bytes: ByteArray, from: Int, endExclusive: Int, freeform: Boolean): String? {
        val marker = if (freeform) WORD_LYRICS_FIELD.toByteArray(Charsets.UTF_8) else LYR_ATOM
        var at = from
        while (true) {
            val found = bytes.indexOf(marker, at, endExclusive) ?: return null
            // The value is the first `data` box after the name, in both layouts:
            // a freeform item is mean/name/data, a standard one is type/data.
            val data = bytes.indexOf(DATA_ATOM, found, endExclusive) ?: return null
            dataText(bytes, data, endExclusive)?.let { return it }
            at = found + marker.size
        }
    }

    /**
     * An iTunes `data` box's payload as text.
     *
     * The box is version/flags(4) + locale(4) + the value, and the length in
     * front of it is what says where the value stops — a lyric sheet has
     * newlines in it and nothing else terminates it.
     */
    private fun dataText(bytes: ByteArray, dataAt: Int, endExclusive: Int): String? {
        val start = dataAt - 4
        if (start < 0 || dataAt + 12 > endExclusive) return null
        val size = readU32(bytes, start).toInt()
        if (size <= 16 || start + size > endExclusive) return null
        // Type indicator 1 is UTF-8 text; a cover's 13/14 is the other thing a
        // `data` box holds, and decoding a JPEG as a string is not a lyric.
        if (readU32(bytes, dataAt + 4).toInt() != 1) return null
        return String(bytes, dataAt + 12, start + size - (dataAt + 12), Charsets.UTF_8)
    }

    // ---- FLAC ---------------------------------------------------------------

    /**
     * The `LYRICS` (or [WORD_LYRICS_FIELD]) comment out of the `VORBIS_COMMENT` block.
     *
     * Every length in the block is **little-endian** — it reuses Ogg Vorbis'
     * layout, which is the one part of FLAC that isn't big-endian.
     */
    private fun flac(bytes: ByteArray): String? {
        var pos = FLAC_MAGIC.size
        while (pos + 4 <= bytes.size) {
            val flags = bytes[pos].toInt() and 0xFF
            val length = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            if (start + length > bytes.size) return null
            if (flags and 0x7F == FLAC_VORBIS_COMMENT) {
                return vorbisComment(bytes, start, start + length)
            }
            if (flags and 0x80 != 0) return null
            pos = start + length
        }
        return null
    }

    private fun vorbisComment(bytes: ByteArray, start: Int, end: Int): String? {
        var pos = start
        fun u32(): Int? {
            if (pos + 4 > end) return null
            val v = (bytes[pos].toInt() and 0xFF) or ((bytes[pos + 1].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 16) or ((bytes[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }
        val vendor = u32() ?: return null
        pos += vendor
        val count = u32() ?: return null
        var plain: String? = null
        repeat(count.coerceAtMost(4_096)) {
            val length = u32() ?: return plain
            if (length < 0 || pos + length > end) return plain
            val entry = String(bytes, pos, length, Charsets.UTF_8)
            pos += length
            val name = entry.substringBefore('=').uppercase()
            val value = entry.substringAfter('=', "")
            // This app's own field wins outright; the standard one is held in
            // case it turns out to be the only one there.
            if (name == WORD_LYRICS_FIELD && value.isNotBlank()) return value
            if (name == "LYRICS" && plain == null && value.isNotBlank()) plain = value
        }
        return plain
    }

    // ---- Matroska / WebM ----------------------------------------------------

    /**
     * The `LYRICS` SimpleTag's string.
     *
     * Scanned for rather than walked down to: the tags a download writes are
     * appended after everything else (see `WebmTagger`), so reaching them
     * properly would mean parsing the whole Segment — every cluster of audio —
     * to arrive at the last few hundred bytes. The name is matched inside a
     * `TagName` element and the value read out of the `TagString` that follows,
     * so this is looking at tag structure rather than guessing at loose bytes.
     */
    private fun matroska(bytes: ByteArray): String? {
        var plain: String? = null
        for (name in listOf(WORD_LYRICS_FIELD, "LYRICS")) {
            val needle = name.toByteArray(Charsets.US_ASCII)
            var from = 0
            while (true) {
                val at = bytes.indexOf(needle, from, bytes.size) ?: break
                from = at + needle.size
                // The name element's own header sits immediately in front of it:
                // id(2) + a one-byte length for a name this short.
                if (at < 3 || bytes[at - 3] != ID_TAGNAME[0] || bytes[at - 2] != ID_TAGNAME[1]) continue
                if ((bytes[at - 1].toInt() and 0x7F) != needle.size) continue
                val string = bytes.indexOf(ID_TAGSTRING, from, bytes.size) ?: continue
                val size = readVint(bytes, string + 2) ?: continue
                val valueAt = string + 2 + size.width
                if (size.value <= 0 || valueAt + size.value > bytes.size) continue
                val value = String(bytes, valueAt, size.value.toInt(), Charsets.UTF_8)
                if (value.isBlank()) continue
                if (name == WORD_LYRICS_FIELD) return value
                if (plain == null) plain = value
            }
        }
        return plain
    }

    private class Vint(val value: Long, val width: Int)

    /**
     * An EBML variable-length integer: the highest set bit of the first byte
     * gives the width, and the bits after it are the value.
     */
    private fun readVint(bytes: ByteArray, offset: Int): Vint? {
        if (offset >= bytes.size) return null
        val first = bytes[offset].toInt() and 0xFF
        if (first == 0) return null
        var width = 1
        var mask = 0x80
        while (first and mask == 0) {
            mask = mask shr 1
            width++
        }
        if (offset + width > bytes.size) return null
        var value = (first and mask.inv() and 0xFF).toLong()
        for (i in 1 until width) value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
        return Vint(value, width)
    }

    // ---- ID3v2 (MP3) --------------------------------------------------------

    /**
     * `TXXX` (`PLAYA_LYRICS`) or `USLT` out of an ID3v2.3 / ID3v2.4 tag.
     *
     * Supports ISO-8859-1, UTF-16 (with BOM), UTF-16BE, and UTF-8, and also
     * tolerates missing null terminators written by older builds.
     */
    private fun id3v2(bytes: ByteArray): String? {
        if (bytes.size < 10 || !bytes.startsWith(ID3_MAGIC)) return null
        val major = bytes[3].toInt() and 0xFF
        if (major !in 3..4) return null
        if ((6..9).any { bytes[it].toInt() and 0x80 != 0 }) return null
        val tagSize = readSyncsafe32(bytes, 6)
        val tagEnd = minOf(10L + tagSize.toLong(), bytes.size.toLong()).toInt()
        val flags = bytes[5].toInt() and 0xFF
        var pos = 10
        if (flags and 0x40 != 0) {
            if (pos + 4 > tagEnd) return null
            val extSize = if (major == 4 && isSyncsafe(bytes, pos)) {
                readSyncsafe32(bytes, pos).toLong()
            } else {
                4L + readU32(bytes, pos)
            }
            if (extSize < 4 || pos + extSize > tagEnd) return null
            pos += extSize.toInt()
        }

        var plain: String? = null
        while (pos + 10 <= tagEnd) {
            if (bytes[pos] == 0.toByte()) break
            val id = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val size = if (major == 4 && isSyncsafe(bytes, pos + 4)) {
                readSyncsafe32(bytes, pos + 4).toLong()
            } else {
                readU32(bytes, pos + 4)
            }
            if (size <= 0L) break
            val frameStart = pos + 10
            val frameEndLong = frameStart + size
            if (frameEndLong > tagEnd) break
            val frameEnd = frameEndLong.toInt()
            val formatFlags = bytes[pos + 9].toInt() and 0xFF
            val compressedOrEncrypted = if (major == 4) {
                (formatFlags and 0x0C) != 0
            } else {
                (formatFlags and 0xC0) != 0
            }
            if (!compressedOrEncrypted) {
                val payloadStart = if (major == 4 && (formatFlags and 0x01) != 0) frameStart + 4 else frameStart
                if (payloadStart < frameEnd) {
                    when (id) {
                        "TXXX" -> {
                            id3Txxx(bytes, payloadStart, frameEnd)?.let { (desc, value) ->
                                if (desc.equals(WORD_LYRICS_FIELD, ignoreCase = true) && value.isNotBlank()) {
                                    return value
                                }
                            }
                        }
                        "USLT" -> {
                            val value = id3Uslt(bytes, payloadStart, frameEnd)
                            if (plain == null && !value.isNullOrBlank()) plain = value
                        }
                    }
                }
            }
            pos = frameEnd
        }
        return plain
    }

    private fun id3Txxx(bytes: ByteArray, start: Int, end: Int): Pair<String, String>? {
        if (start >= end) return null
        val enc = bytes[start].toInt() and 0xFF
        if (enc !in 0..3) return null
        val body = start + 1
        val term = findId3Terminator(bytes, body, end, enc)
        if (term != null) {
            val sepLen = if (enc == 1 || enc == 2) 2 else 1
            val desc = decodeId3Text(bytes, body, term, enc)
            val value = decodeId3Text(bytes, term + sepLen, end, enc)
            return desc to value
        }
        // Older tags omitted the 00 00 terminator between description and value.
        if (enc == 1) {
            var i = body + 2
            while (i + 1 < end) {
                if (isUtf16Bom(bytes, i)) {
                    val desc = decodeId3Text(bytes, body, i, enc)
                    if (desc.equals(WORD_LYRICS_FIELD, ignoreCase = true)) {
                        return desc to decodeId3Text(bytes, i, end, enc)
                    }
                }
                i += 2
            }
        }
        return null
    }

    private fun id3Uslt(bytes: ByteArray, start: Int, end: Int): String? {
        if (start + 4 > end) return null
        val enc = bytes[start].toInt() and 0xFF
        if (enc !in 0..3) return null
        val body = start + 4
        val term = findId3Terminator(bytes, body, end, enc)
        val lyricsStart = if (term != null) {
            val sepLen = if (enc == 1 || enc == 2) 2 else 1
            term + sepLen
        } else if (enc == 1 && body + 4 <= end && isUtf16Bom(bytes, body) && isUtf16Bom(bytes, body + 2)) {
            // Older Id3v2Tagger wrote utf16("") + utf16(lyrics) with no 00 00 separator.
            body + 2
        } else {
            body
        }
        return decodeId3Text(bytes, lyricsStart, end, enc)
    }

    private fun findId3Terminator(bytes: ByteArray, from: Int, end: Int, enc: Int): Int? {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < end) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) return i
                i += 2
            }
            return null
        }
        for (i in from until end) {
            if (bytes[i] == 0.toByte()) return i
        }
        return null
    }

    private fun decodeId3Text(bytes: ByteArray, start: Int, end: Int, enc: Int): String {
        if (start >= end) return ""
        val decoded = when (enc) {
            0 -> String(bytes, start, end - start, Charsets.ISO_8859_1)
            1 -> {
                if (end - start < 2) return ""
                when {
                    bytes[start] == 0xFF.toByte() && bytes[start + 1] == 0xFE.toByte() ->
                        String(bytes, start + 2, end - start - 2, Charsets.UTF_16LE)
                    bytes[start] == 0xFE.toByte() && bytes[start + 1] == 0xFF.toByte() ->
                        String(bytes, start + 2, end - start - 2, Charsets.UTF_16BE)
                    else -> String(bytes, start, end - start, Charsets.UTF_16)
                }
            }
            2 -> String(bytes, start, end - start, Charsets.UTF_16BE)
            3 -> String(bytes, start, end - start, Charsets.UTF_8)
            else -> return ""
        }
        return decoded.trimEnd('\u0000')
    }

    private fun isUtf16Bom(bytes: ByteArray, off: Int): Boolean =
        off + 1 < bytes.size && (
            (bytes[off] == 0xFF.toByte() && bytes[off + 1] == 0xFE.toByte()) ||
                (bytes[off] == 0xFE.toByte() && bytes[off + 1] == 0xFF.toByte())
            )

    private fun isSyncsafe(bytes: ByteArray, off: Int): Boolean =
        (off until off + 4).none { bytes[it].toInt() and 0x80 != 0 }

    private fun readSyncsafe32(bytes: ByteArray, off: Int): Int =
        ((bytes[off].toInt() and 0x7F) shl 21) or
            ((bytes[off + 1].toInt() and 0x7F) shl 14) or
            ((bytes[off + 2].toInt() and 0x7F) shl 7) or
            (bytes[off + 3].toInt() and 0x7F)

    // ---- Seekable > 8 MiB helpers -------------------------------------------

    private fun mp4FromChannel(channel: FileChannel, fileSize: Long): String? {
        var pos = 0L
        while (pos + 8 <= fileSize) {
            val headBytes = readChannelExact(channel, pos, minOf(16L, fileSize - pos).toInt())
            if (headBytes.size < 8) return null
            val declared = readU32(headBytes, 0)
            var headerLen = 8
            var size = declared
            if (declared == 1L) {
                if (headBytes.size < 16) return null
                size = readU64(headBytes, 8)
                headerLen = 16
            } else if (declared == 0L) {
                size = fileSize - pos
            }
            if (size < headerLen || pos + size > fileSize) return null
            val type = String(headBytes, 4, 4, Charsets.ISO_8859_1)
            if (type == "moov") {
                if (size > MAX_TAG_BYTES) return null
                val moov = readChannelExact(channel, pos, size.toInt())
                return ilstText(moov, headerLen, moov.size, freeform = true)
                    ?: ilstText(moov, headerLen, moov.size, freeform = false)
            }
            pos += size
        }
        return null
    }

    private fun readChannelExact(channel: FileChannel, pos: Long, length: Int): ByteArray {
        channel.position(pos)
        val out = ByteArray(length)
        val buffer = ByteBuffer.wrap(out)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) break
        }
        val read = buffer.position()
        return if (read == length) out else out.copyOf(read)
    }

    // ---- Bytes --------------------------------------------------------------

    /** Reads up to [max] bytes, which is all of a normal file and a prefix of a huge one. */
    private fun InputStream.readAtMost(max: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(max, 1 shl 16))
        val buffer = ByteArray(1 shl 16)
        var total = 0
        while (total < max) {
            val read = read(buffer, 0, minOf(buffer.size, max - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        return prefix.indices.all { this[it] == prefix[it] }
    }

    /** `ftyp` at offset 4 is what says "this is an MP4" — there is no leading magic. */
    private fun ByteArray.isMp4(): Boolean =
        size > 12 && this[4] == 'f'.code.toByte() && this[5] == 't'.code.toByte() &&
            this[6] == 'y'.code.toByte() && this[7] == 'p'.code.toByte()

    private fun ByteArray.indexOf(needle: ByteArray, from: Int, until: Int): Int? {
        if (needle.isEmpty()) return null
        val last = minOf(until, size) - needle.size
        var i = from.coerceAtLeast(0)
        outer@ while (i <= last) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) {
                    i++
                    continue@outer
                }
            }
            return i
        }
        return null
    }

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun readU64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private const val FLAC_VORBIS_COMMENT = 4
    private val ID3_MAGIC = "ID3".toByteArray(Charsets.US_ASCII)
    private val FLAC_MAGIC = "fLaC".toByteArray(Charsets.US_ASCII)
    private val MATROSKA_MAGIC = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private val DATA_ATOM = "data".toByteArray(Charsets.ISO_8859_1)
    private val LYR_ATOM = byteArrayOf(0xA9.toByte()) + "lyr".toByteArray(Charsets.ISO_8859_1)
    private val ID_TAGNAME = byteArrayOf(0x45, 0xA3.toByte())
    private val ID_TAGSTRING = byteArrayOf(0x44, 0x87.toByte())
}
