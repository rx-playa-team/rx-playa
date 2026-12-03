package com.rentalx.playa.download

import com.rentalx.playa.data.lyrics.EmbeddedLyrics
import com.rentalx.playa.data.lyrics.WORD_LYRICS_FIELD
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MP3 tag has no reader in this app to check it against — playback goes by
 * the bytes, not the tag — so these assert the layout the standard fixes: a
 * v2.3 header, syncsafe size, big-endian frame sizes, and the audio left exactly
 * as it arrived behind the tag.
 */
class Id3v2TaggerTest {

    private val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00, 0x01, 0x02, 0x03)

    private fun syncsafe(bytes: ByteArray): Int =
        ((bytes[6].toInt() and 0x7F) shl 21) or
            ((bytes[7].toInt() and 0x7F) shl 14) or
            ((bytes[8].toInt() and 0x7F) shl 7) or
            (bytes[9].toInt() and 0x7F)

    @Test
    fun `a v2_3 tag goes in front of the audio`() {
        val tagged = Id3v2Tagger.tag(audio, "Title", "Artist", "Album", null, null, "image/jpeg")
        assertEquals("ID3", tagged.decodeToString(0, 3))
        assertEquals(3, tagged[3].toInt())
        assertEquals(0, tagged[4].toInt())
        val size = syncsafe(tagged)
        // The tag holds the frames alone; the audio behind it is not counted.
        assertEquals(tagged.size - 10 - audio.size, size)
        assertEquals("TIT2", tagged.decodeToString(10, 14))
        assertArrayEquals(audio, tagged.copyOfRange(10 + size, tagged.size))
    }

    @Test
    fun `the tag the source already had is dropped, not stacked`() {
        // A v2.3 tag of five bytes of padding, then the audio.
        val existing = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 5,
        ) + ByteArray(5)
        val tagged = Id3v2Tagger.tag(existing + audio, "Title", "Artist", null, null, null, "image/jpeg")
        val size = syncsafe(tagged)
        assertArrayEquals(audio, tagged.copyOfRange(10 + size, tagged.size))
        // One header only: the second "ID3" would be inside the tag body.
        assertEquals("ID3", tagged.decodeToString(0, 3))
        assertTrue(tagged.decodeToString(10, tagged.size).indexOf("ID3") < 0)
    }

    @Test
    fun `a cover becomes an APIC frame and the words become USLT`() {
        val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01)
        val tagged = Id3v2Tagger.tag(audio, "Title", "Artist", null, "words", cover, "image/jpeg")
        val body = tagged.decodeToString(10)
        assertTrue(body.contains("APIC"))
        assertTrue(body.contains("image/jpeg"))
        assertTrue(body.contains("USLT"))
    }

    @Test
    fun `USLT frame payload includes UTF-16 null terminator between descriptor and lyrics`() {
        val lyrics = "[00:01.00]hello"
        val tagged = Id3v2Tagger.tag(audio, "Title", "Artist", null, lyrics, null, "image/jpeg")
        val payload = findFramePayload(tagged, "USLT")
        assertNotNull(payload)

        val expected = byteArrayOf(1) +
            "und".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            byteArrayOf(0x00, 0x00) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            lyrics.toByteArray(Charsets.UTF_16LE)
        assertArrayEquals(expected, payload)
        assertEquals(lyrics, EmbeddedLyrics.fromBytes(tagged))
    }

    @Test
    fun `TXXX frame payload includes UTF-16 null terminator between description and value`() {
        val lyrics = "[00:01.00]hello"
        val wordLyrics = "[00:01.00]<00:01.00>hello"
        val tagged = Id3v2Tagger.tag(audio, "Title", "Artist", null, lyrics, null, "image/jpeg", wordLyrics)
        val payload = findFramePayload(tagged, "TXXX")
        assertNotNull(payload)

        val expected = byteArrayOf(1) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            WORD_LYRICS_FIELD.toByteArray(Charsets.UTF_16LE) +
            byteArrayOf(0x00, 0x00) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            wordLyrics.toByteArray(Charsets.UTF_16LE)
        assertArrayEquals(expected, payload)
        assertEquals(wordLyrics, EmbeddedLyrics.fromBytes(tagged))
    }

    private fun findFramePayload(tagged: ByteArray, frameId: String): ByteArray? {
        val tagEnd = 10 + syncsafe(tagged)
        var pos = 10
        while (pos + 10 <= tagEnd) {
            val id = String(tagged, pos, 4, Charsets.US_ASCII)
            val size = ((tagged[pos + 4].toInt() and 0xFF) shl 24) or
                ((tagged[pos + 5].toInt() and 0xFF) shl 16) or
                ((tagged[pos + 6].toInt() and 0xFF) shl 8) or
                (tagged[pos + 7].toInt() and 0xFF)
            val start = pos + 10
            val end = start + size
            if (id == frameId) return tagged.copyOfRange(start, end)
            pos = end
        }
        return null
    }
}
