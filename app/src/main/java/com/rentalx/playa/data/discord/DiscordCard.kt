package com.rentalx.playa.data.discord

import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.artworkAt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale

/**
 * One presence card, independent of how it reaches Discord.
 *
 * The gateway transport draws this through [DiscordRPC] (KizzyRPC), while the
 * local transport hands the same fields to the installed Discord app over its
 * Social SDK binder RPC. Keeping the card built in one place means a setting or
 * a timestamp fix lands on both without drifting apart.
 */
data class DiscordCard(
    val name: String,
    val details: String,
    val state: String?,
    val detailsUrl: String?,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val sinceMs: Long,
    val largeImageUrl: String?,
    val largeText: String?,
    val type: String,
    val useDetails: Boolean,
    val buttons: List<Pair<String, String>>,
    val status: String,
    val applicationId: String,
)

/** Discord draws the sleeve at roughly 96dp; 480px covers it on any density. */
const val DISCORD_ART_PX = 480

internal fun buildDiscordCard(
    song: Song,
    currentPlaybackTimeMillis: Long,
    durationMillis: Long,
    playbackSpeed: Float,
    useDetails: Boolean,
    status: String,
    button1Text: String,
    button1Visible: Boolean,
    button2Text: String,
    button2Visible: Boolean,
    activityType: String,
    activityName: String,
    appName: String,
    audioQuality: String?,
    listenUrl: String,
    defaultButton1Text: String,
    nowMs: Long = System.currentTimeMillis(),
): DiscordCard {
    // A speed change stretches the wall-clock countdown: dividing the media
    // position out of the start instant and the remaining media time out of the
    // end instant is what keeps Discord's own countdown correct at 1.5x.
    val adjustedPlaybackTime = (currentPlaybackTimeMillis / playbackSpeed).toLong()
    val startTime = nowMs - adjustedPlaybackTime
    val remaining = durationMillis - currentPlaybackTimeMillis
    val adjustedRemaining = (remaining / playbackSpeed).toLong()

    val songTitleWithRate = if (playbackSpeed != 1.0f) {
        "${song.title} [${String.format(Locale.ROOT, "%.2fx", playbackSpeed)}]"
    } else {
        song.title
    }

    val buttons = mutableListOf<Pair<String, String>>()
    if (button1Visible) {
        val resolved = DiscordRPC.resolveVariables(
            button1Text.ifEmpty { defaultButton1Text },
            song,
        )
        buttons.add(resolved to listenUrl)
    }
    if (button2Visible) {
        buttons.add(
            DiscordRPC.resolveVariables(
                button2Text.ifEmpty { DiscordRPC.DEFAULT_BUTTON_2 },
                song,
            ) to DiscordRPC.PROJECT_URL,
        )
    }

    val image = song.artworkAt(DISCORD_ART_PX)?.takeIf { it.startsWith("http") }

    return DiscordCard(
        name = activityName.ifEmpty { appName },
        details = songTitleWithRate,
        state = song.artist,
        detailsUrl = listenUrl,
        startTimeMs = startTime,
        endTimeMs = nowMs + adjustedRemaining,
        sinceMs = nowMs,
        largeImageUrl = image,
        largeText = audioQuality,
        type = activityType,
        useDetails = useDetails,
        buttons = buttons,
        status = status,
        applicationId = DiscordApplication.ID,
    )
}

/**
 * The activity object inside a local `SET_ACTIVITY` frame.
 *
 * Field names and shapes follow Discord's Social SDK local RPC (same model as
 * Kizzy's local transport): timestamps in epoch milliseconds, buttons as
 * `{label, url}` objects, raw https artwork in `assets.large_image`, and
 * `status_display_type` for the leading line. Discord's normalizer overwrites
 * `application_id` from the binder `connect()` call and adds `platform`.
 */
internal fun DiscordCard.toLocalActivity(): JsonObject = buildJsonObject {
    applicationId.toLongOrNull()?.let { put("application_id", it) }
    put("name", name)
    put("type", discordActivityTypeCode(type))
    details.takeIf { it.isNotBlank() }?.let { put("details", it) }
    state?.takeIf { it.isNotBlank() }?.let { put("state", it) }
    detailsUrl?.takeIf { it.isNotBlank() }?.let { put("details_url", it) }
    // A duration that isn't known yet (live stream, player still loading)
    // used to produce end < start, which the server rejects with a silent 400.
    if (startTimeMs > 0L || endTimeMs > startTimeMs) {
        putJsonObject("timestamps") {
            if (startTimeMs > 0L) put("start", startTimeMs)
            if (endTimeMs > startTimeMs) put("end", endTimeMs)
        }
    }
    if (!largeImageUrl.isNullOrBlank() || !largeText.isNullOrBlank()) {
        putJsonObject("assets") {
            largeImageUrl?.takeIf { it.isNotBlank() }?.let { put("large_image", it) }
            largeText?.takeIf { it.isNotBlank() }?.let { put("large_text", it) }
        }
    }
    if (buttons.isNotEmpty()) {
        putJsonArray("buttons") {
            buttons.forEach { (label, url) ->
                addJsonObject {
                    put("label", label)
                    put("url", url)
                }
            }
        }
    }
    put("status_display_type", if (useDetails) 2 else 1)
}

/** Same card shaped like the activity Discord's own app posts to headless-sessions. */
internal fun DiscordCard.toRestActivity(): JsonObject = buildJsonObject {
    put("application_id", applicationId)
    put("platform", "android")
    put("name", name)
    put("type", discordActivityTypeCode(type))
    details.takeIf { it.isNotBlank() }?.let { put("details", it) }
    state?.takeIf { it.isNotBlank() }?.let { put("state", it) }
    detailsUrl?.takeIf { it.isNotBlank() }?.let { put("details_url", it) }
    if (startTimeMs > 0L || endTimeMs > startTimeMs) {
        putJsonObject("timestamps") {
            if (startTimeMs > 0L) put("start", startTimeMs)
            if (endTimeMs > startTimeMs) put("end", endTimeMs)
        }
    }
    if (!largeImageUrl.isNullOrBlank() || !largeText.isNullOrBlank()) {
        putJsonObject("assets") {
            largeImageUrl?.takeIf { it.isNotBlank() }?.let { put("large_image", it) }
            largeText?.takeIf { it.isNotBlank() }?.let { put("large_text", it) }
        }
    }
    if (buttons.isNotEmpty()) {
        putJsonArray("buttons") {
            buttons.forEach { (label, url) ->
                addJsonObject {
                    put("label", label)
                    put("url", url)
                }
            }
        }
    }
    put("status_display_type", if (useDetails) 2 else 1)
}

/** Discord activity type codes used by both gateway and local RPC payloads. */
internal fun discordActivityTypeCode(type: String): Int = when (type) {
    "playing" -> 0
    "streaming" -> 1
    "watching" -> 3
    "competing" -> 5
    else -> 2
}
