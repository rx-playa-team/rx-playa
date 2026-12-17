package com.rentalx.playa.data.soundcloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SoundCloud tags/genre/description mark AI uploads whose title is clean (#87). */
class SoundCloudAiTagTest {

    private fun track(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `ai tags, genre and description mark an upload`() {
        assertTrue(soundCloudLooksAiGenerated(track("""{"title":"Song","tag_list":"ai, dream pop"}""")))
        assertTrue(soundCloudLooksAiGenerated(track("""{"title":"Song","tag_list":"suno, ai generated"}""")))
        assertTrue(soundCloudLooksAiGenerated(track("""{"title":"Song","genre":"AI"}""")))
        assertTrue(soundCloudLooksAiGenerated(track("""{"title":"Song","description":"Made with AI"}""")))
        assertTrue(soundCloudLooksAiGenerated(track("""{"title":"Song","tag_list":"нейросеть"}""")))
    }

    @Test
    fun `ordinary uploads are not marked`() {
        assertFalse(
            soundCloudLooksAiGenerated(
                track("""{"title":"Song","tag_list":"indie, dream pop","genre":"Indie"}"""),
            ),
        )
        assertFalse(soundCloudLooksAiGenerated(track("""{"title":"Song","description":"Recorded at home"}""")))
        assertFalse(soundCloudLooksAiGenerated(track("""{"title":"Song"}""")))
    }
}
