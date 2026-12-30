package com.rentalx.playa.download

import android.content.Context
import android.net.Uri
import com.rentalx.playa.data.Http
import com.rentalx.playa.data.lyrics.WORD_LYRICS_FIELD
import com.rentalx.playa.data.soundcloud.SoundCloudManifestStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * An offline copy of an unencrypted HLS media playlist.  This deliberately
 * keeps fMP4 samples untouched: Media3's HLS reader is the same one that
 * plays the network stream, and therefore supports codecs MediaMuxer cannot
 * put in a fresh MP4 (notably FLAC and Dolby variants).
 */
internal object OfflineHls {
    suspend fun save(
        context: Context,
        id: String,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long) -> Unit,
        lyrics: LyricsTag.Embeddable?,
        artwork: MediaTagger.Artwork?,
    ): Uri = withContext(Dispatchers.IO) {
        val root = File(File(context.filesDir, "offline-hls"), id.hashCode().toUInt().toString(16))
        root.deleteRecursively()
        if (!root.mkdirs()) error("Could not create offline HLS package")
        try {
            fun request(target: String) = Request.Builder().url(target).apply {
                headers.forEach { (name, value) -> header(name, value) }
            }.build()
            // A SoundCloud stream arrives as `rx-sc-manifest://`: a playlist
            // this app synthesised and holds in memory, with no HTTP response
            // behind it. Asking OkHttp for it — which is what this did — threw
            // `Expected URL scheme 'http' or 'https'` before a byte was read, so
            // every SoundCloud download failed. Its fragments are ordinary
            // signed CDN URLs and are fetched exactly as any other are.
            val playlist = SoundCloudManifestStore.bytes(url)?.decodeToString()
                ?: Http.client.newCall(request(url)).execute().use { response ->
                    if (!response.isSuccessful) error("HLS playlist failed (HTTP ${response.code})")
                    response.body?.string() ?: error("Empty HLS playlist")
                }
            if (!playlist.startsWith("#EXTM3U")) error("Invalid HLS playlist")
            if (playlistIsEncrypted(playlist)) error("Encrypted HLS cannot be saved")
            val fragments = offlineHlsFragments(playlist, url)
            if (fragments.isEmpty()) error("HLS playlist has no fragments")
            val localNames = linkedMapOf<String, String>()
            fragments.forEachIndexed { index, fragment ->
                coroutineContext.ensureActive()
                val local = "segment-${index.toString().padStart(5, '0')}.m4s"
                Http.client.newCall(request(fragment.url)).execute().use { response ->
                    if (!response.isSuccessful) error("HLS fragment failed (HTTP ${response.code})")
                    response.body?.byteStream()?.use { input -> File(root, local).outputStream().use(input::copyTo) }
                        ?: error("Empty HLS fragment")
                }
                localNames[fragment.reference] = local
                onProgress((index + 1).toLong(), fragments.size.toLong())
            }
            val localPlaylist = playlist
                .replace(Regex("""(URI=\")([^\"]+)(\")""")) { match ->
                    match.groupValues[1] + (localNames[match.groupValues[2]] ?: match.groupValues[2]) + match.groupValues[3]
                }
                .lineSequence().joinToString("\n") { line -> localNames[line.trim()] ?: line }
            File(root, "playlist.m3u8").writeText(localPlaylist)
            lyrics?.let { File(root, "lyrics.lrc").writeText(it.enhanced ?: it.plain.orEmpty()) }
            artwork?.let { File(root, "cover.${if (it.mime.contains("png")) "png" else "jpg"}").writeBytes(it.bytes) }
            Uri.fromFile(File(root, "playlist.m3u8"))
        } catch (e: Throwable) {
            root.deleteRecursively()
            throw e
        }
    }
}

/** True when any EXT-X-KEY in the playlist names a real encryption method. */
internal fun playlistIsEncrypted(playlist: String): Boolean =
    playlist.lineSequence().any { rawLine ->
        val line = rawLine.trimStart()
        line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE")
    }

/** One fragment a playlist names: as written in it, and as it must be fetched. */
internal data class OfflineHlsFragment(val reference: String, val url: String)

/**
 * The fragments [playlist] names — its init segment first, then its media —
 * resolved to the URLs they are actually fetched from.
 *
 * [playlistUrl] supplies the base relative fragments hang off. A playlist this
 * app synthesised itself has no fetchable base, because `rx-sc-manifest` is not
 * an HTTP scheme; every fragment in it is already absolute, so the first of
 * them stands in for the base.
 */
internal fun offlineHlsFragments(playlist: String, playlistUrl: String): List<OfflineHlsFragment> {
    val references = playlist.lineSequence().map(String::trim).filter {
        it.isNotEmpty() && !it.startsWith('#')
    }.toMutableList()
    Regex("""#EXT-X-MAP:.*URI=\"([^\"]+)\"""").find(playlist)?.groupValues?.get(1)?.let {
        references.add(0, it)
    }
    val base = playlistUrl.toHttpUrlOrNull() ?: references.firstNotNullOfOrNull { it.toHttpUrlOrNull() }
    return references.distinct().map { reference ->
        val url = base?.resolve(reference)?.toString() ?: reference.toHttpUrlOrNull()?.toString()
            ?: error("Invalid HLS fragment")
        OfflineHlsFragment(reference, url)
    }
}
