package com.rentalx.playa.data.discord

import android.content.Context
import com.rentalx.playa.data.TrackLog
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * One owner for Discord presence, regardless of where a track is playing.
 *
 * Playa playback has priority over a remotely observed Yandex Music track.
 * Keeping one transport prevents the two sources racing and leaving an older
 * network request visible on the profile.
 *
 * On a phone with Discord installed the transport is the Discord app's own
 * local Social SDK RPC ([DiscordLocalRpc]): no sign-in, no account token. The
 * gateway transport is kept only when no Discord app is available, because
 * Discord invalidates tokens presented by a different client identity
 * (December 2026).
 */
object DiscordPresenceCoordinator {
    enum class Source { PLAYA, YANDEX_MUSIC }

    data class Snapshot(
        val song: Song,
        val positionMs: Long,
        val durationMs: Long,
        val playbackSpeed: Float = 1f,
        val capturedAtMs: Long = System.currentTimeMillis(),
        val listenUrl: String = DiscordRPC.watchUrl(song),
        val defaultButton1Text: String = DiscordRPC.DEFAULT_BUTTON_1,
        val audioQuality: String? = null,
    ) {
        fun currentPosition(nowMs: Long): Long {
            val elapsed = ((nowMs - capturedAtMs).coerceAtLeast(0L) * playbackSpeed).toLong()
            val current = (positionMs + elapsed).coerceAtLeast(0L)
            return if (durationMs > 0L) current.coerceAtMost(durationMs) else current
        }
    }

    private data class Target(val token: String?, val local: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sources = mutableMapOf<Source, Snapshot>()
    private var appContext: Context? = null
    private var localMode = false
    @Volatile
    private var gatewayRpc: DiscordRPC? = null
    @Volatile
    private var localRpc: DiscordLocalRpc? = null
    private var updateJob: Job? = null
    private var localRetryJob: Job? = null
    private val updateMutex = Mutex()
    @Volatile
    private var updateGeneration = 0L
    private var presenceUp = false

    /**
     * True when Discord is installed with its local Social SDK RPC, so presence
     * needs no account sign-in. Observed by the Discord settings screen.
     */
    val usingLocalApp = MutableStateFlow(false)

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        localMode = DiscordLocalRpc.isAvailable(app)
        usingLocalApp.value = localMode

        scope.launch {
            combine(AppSettings.discordToken, AppSettings.discordRpcEnabled) { token, enabled ->
                when {
                    !enabled -> null
                    localMode -> Target(token = null, local = true)
                    token.isNotBlank() -> Target(token = token, local = false)
                    else -> null
                }
            }.distinctUntilChanged().collect { target ->
                replaceConnection(target)
            }
        }

        scope.launch {
            combine<Any, List<Any>>(
                AppSettings.discordUseDetails,
                AppSettings.discordStatus,
                AppSettings.discordActivityType,
                AppSettings.discordActivityName,
                AppSettings.discordButton1Text,
                AppSettings.discordButton1Visible,
                AppSettings.discordButton2Text,
                AppSettings.discordButton2Visible,
            ) { it.toList() }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }

        scope.launch {
            AppSettings.meteredConnection.drop(1).collect { metered ->
                if (metered == null) return@collect
                val current = gatewayRpc ?: return@collect
                withContext(Dispatchers.IO) { runCatching { current.wakeUp() } }
                if (presenceUp) refresh()
            }
        }
    }

    fun publish(source: Source, snapshot: Snapshot) {
        scope.launch {
            val before = effective()
            sources[source] = snapshot
            val after = effective()
            // A Yandex update while Playa itself is playing is retained as a
            // fallback, but must not overwrite the higher-priority activity.
            if (source == Source.PLAYA || before != after) refresh()
        }
    }

    fun clear(source: Source) {
        scope.launch {
            val before = effective()
            sources.remove(source)
            if (before != effective()) refresh()
        }
    }

    private fun effective(): Snapshot? = sources[Source.PLAYA] ?: sources[Source.YANDEX_MUSIC]

    private suspend fun replaceConnection(target: Target?) {
        updateGeneration++
        updateJob?.cancel()
        updateJob = null
        localRetryJob?.cancel()
        localRetryJob = null
        pendingPush?.cancel()
        pendingPush = null
        val wasUp = presenceUp
        presenceUp = false
        lastPushedKey = null
        lastPushAtMs = 0L

        val oldGateway = gatewayRpc
        gatewayRpc = null
        val oldLocal = localRpc
        localRpc = null

        if (oldGateway != null) {
            withContext(Dispatchers.IO + NonCancellable) {
                withTimeoutOrNull(TEARDOWN_TIMEOUT_MS) {
                    if (wasUp) runCatching { oldGateway.close() }
                }
                runCatching { oldGateway.closeRPC() }
            }
        }
        if (oldLocal != null) {
            withContext(Dispatchers.IO + NonCancellable) {
                runCatching { oldLocal.close() }
            }
        }

        if (target == null) return
        val app = appContext ?: return
        if (target.local) {
            val rpc = DiscordLocalRpc(app)
            rpc.onReady = { user ->
                scope.launch {
                    if (localRpc !== rpc) return@launch
                    if (user != null) {
                        AppSettings.setDiscordAccount(user.username, user.name, user.avatarUrl)
                    }
                    // A new RPC session starts with an empty card. Re-send the
                    // current one even when its key is unchanged.
                    lastPushedKey = null
                    lastPushAtMs = 0L
                    presenceUp = false
                    refresh()
                }
            }
            rpc.onDisconnected = {
                scope.launch {
                    if (localRpc === rpc) presenceUp = false
                }
            }
            localRpc = rpc
            startLocalConnection(rpc)
            refresh()
        } else if (target.token != null) {
            gatewayRpc = DiscordRPC(app, target.token)
            refresh()
        }
    }

    private fun startLocalConnection(rpc: DiscordLocalRpc) {
        rpc.start(DiscordApplication.ID.toLong())
        localRetryJob?.cancel()
        localRetryJob = scope.launch {
            while (isActive && localRpc === rpc) {
                delay(LOCAL_RETRY_MS)
                if (localRpc !== rpc) break
                if (!rpc.isReady) rpc.start(DiscordApplication.ID.toLong())
            }
        }
    }

    private fun refresh() {
        val snapshot = effective()
        val local = localRpc
        val gateway = gatewayRpc
        if (local == null && gateway == null) return
        val generation = ++updateGeneration
        updateJob?.cancel()

        if (snapshot == null) {
            if (local != null) {
                local.updateActivity(null)
                presenceUp = false
                lastPushedKey = null
                lastPushAtMs = 0L
                pendingPush?.cancel()
                pendingPush = null
                return
            }
            if (!presenceUp || gateway == null) return
            presenceUp = false
            // The next card is a new one whatever it says: a track replayed
            // after its card closed must not wait out the old window.
            lastPushedKey = null
            lastPushAtMs = 0L
            updateJob = scope.launch(Dispatchers.IO) {
                updateMutex.withLock {
                    if (generation == updateGeneration && gatewayRpc === gateway) {
                        runCatching { gateway.close() }
                    }
                }
            }
            return
        }

        val now = System.currentTimeMillis()
        val position = snapshot.currentPosition(now)
        // A stale fallback must never resurrect a card after its own track has
        // ended while Playa playback had priority over it.
        if (snapshot.durationMs > 0L && position >= snapshot.durationMs) {
            val staleSource = sources.entries.firstOrNull { it.value === snapshot }?.key
            if (staleSource != null) sources.remove(staleSource)
            refresh()
            return
        }

        presenceUp = true
        val key = presenceKey(snapshot)
        if (!shouldPushPresence(now, lastPushAtMs, key, lastPushedKey, MIN_PUSH_INTERVAL_MS)) {
            // Coalesced, not dropped: the card carries a position, and the one
            // that goes out when the window ends carries the latest of it.
            if (pendingPush?.isActive != true) {
                val wait = (MIN_PUSH_INTERVAL_MS - (now - lastPushAtMs)).coerceAtLeast(0L)
                pendingPush = scope.launch {
                    delay(wait)
                    refresh()
                }
            }
            return
        }
        lastPushAtMs = now
        lastPushedKey = key

        if (local != null) {
            val card = buildLocalCard(snapshot, position)
            if (card != null) {
                // Idempotent while bound: rebinds when the Discord app went away.
                local.start(DiscordApplication.ID.toLong())
                local.updateActivity(card)
            }
            return
        }
        if (gateway == null) return

        updateJob = scope.launch(Dispatchers.IO) {
            updateMutex.withLock {
                if (generation != updateGeneration || gatewayRpc !== gateway) {
                    return@withLock
                }
                gateway.updateSong(
                    song = snapshot.song,
                    currentPlaybackTimeMillis = position,
                    durationMillis = snapshot.durationMs,
                    playbackSpeed = snapshot.playbackSpeed,
                    useDetails = AppSettings.discordUseDetails.value,
                    status = AppSettings.discordStatus.value,
                    button1Text = AppSettings.discordButton1Text.value,
                    button1Visible = AppSettings.discordButton1Visible.value,
                    button2Text = AppSettings.discordButton2Text.value,
                    button2Visible = AppSettings.discordButton2Visible.value,
                    activityType = AppSettings.discordActivityType.value,
                    activityName = AppSettings.discordActivityName.value,
                    audioQuality = snapshot.audioQuality,
                    listenUrl = snapshot.listenUrl,
                    defaultButton1Text = snapshot.defaultButton1Text,
                ).onFailure {
                    TrackLog.d("Playa", "Discord presence failed: ${it.message}", about = snapshot.song.videoId)
                }
            }
        }
    }

    private fun buildLocalCard(snapshot: Snapshot, position: Long): JsonObject? {
        val context = appContext ?: return null
        return buildDiscordCard(
            song = snapshot.song,
            currentPlaybackTimeMillis = position,
            durationMillis = snapshot.durationMs,
            playbackSpeed = snapshot.playbackSpeed,
            useDetails = AppSettings.discordUseDetails.value,
            status = AppSettings.discordStatus.value,
            button1Text = AppSettings.discordButton1Text.value,
            button1Visible = AppSettings.discordButton1Visible.value,
            button2Text = AppSettings.discordButton2Text.value,
            button2Visible = AppSettings.discordButton2Visible.value,
            activityType = AppSettings.discordActivityType.value,
            activityName = AppSettings.discordActivityName.value,
            appName = DiscordRPC.appName(context),
            audioQuality = snapshot.audioQuality,
            listenUrl = snapshot.listenUrl,
            defaultButton1Text = snapshot.defaultButton1Text,
        ).toLocalActivity()
    }

    /**
     * What the card would say, apart from where in the track it is.
     *
     * The position is deliberately absent: it moves every state frame, and
     * resending the card for it is what tripped Discord's rate limit. A new
     * track, a new setting or a new source all change this key and go out at
     * once; the same card again waits for [MIN_PUSH_INTERVAL_MS].
     */
    private fun presenceKey(snapshot: Snapshot): String = buildString {
        append(snapshot.song.videoId).append('|')
        append(snapshot.durationMs).append('|')
        append(snapshot.playbackSpeed).append('|')
        append(snapshot.audioQuality).append('|')
        append(snapshot.listenUrl).append('|')
        append(AppSettings.discordUseDetails.value).append('|')
        append(AppSettings.discordStatus.value).append('|')
        append(AppSettings.discordActivityType.value).append('|')
        append(AppSettings.discordActivityName.value).append('|')
        append(AppSettings.discordButton1Text.value).append('|')
        append(AppSettings.discordButton1Visible.value).append('|')
        append(AppSettings.discordButton2Text.value).append('|')
        append(AppSettings.discordButton2Visible.value)
    }

    private var lastPushAtMs = 0L
    private var lastPushedKey: String? = null

    /** A card held back by the window, waiting to go out once it ends. */
    private var pendingPush: Job? = null

    private const val MIN_PUSH_INTERVAL_MS = 15_000L

    private const val TEARDOWN_TIMEOUT_MS = 3_000L

    /** How often a lost Discord app binding is retried while presence is on. */
    private const val LOCAL_RETRY_MS = 5_000L
}

/**
 * Whether a presence card may go out now.
 *
 * A different card goes out at once; the same one again waits for the window.
 * Discord rate-limits presence updates, and an update per Yandex state frame
 * got the card stalled or dropped instead of moving.
 */
internal fun shouldPushPresence(
    nowMs: Long,
    lastPushAtMs: Long,
    key: String,
    lastKey: String?,
    windowMs: Long,
): Boolean = key != lastKey || nowMs - lastPushAtMs >= windowMs
