package com.rentalx.playa.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.rentalx.playa.R
import com.rentalx.playa.data.model.LikeStatus
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.playingRowMatcher
import com.rentalx.playa.ui.components.PAGE_GUTTER
import com.rentalx.playa.ui.components.SongRow
import com.rentalx.playa.ui.icons.PlayaIcons
import com.rentalx.playa.ui.theme.LocalNothingStyleEnabled
import com.rentalx.playa.ui.theme.NothingPanelShape
import com.rentalx.playa.ui.theme.nothingPanelChrome
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import coil3.compose.AsyncImage
import com.rentalx.playa.data.model.HEADER_ART_PX
import com.rentalx.playa.data.model.artworkAt
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.rentalx.playa.download.DownloadProgress
import com.rentalx.playa.download.DownloadSession
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.download.DownloadState
import com.rentalx.playa.download.Downloads
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.getValue

/** A first-class cross-provider Favorites destination. */
@Composable
fun FavoritesScreen(
    songs: List<Song>,
    likeStatusOf: (Song) -> LikeStatus,
    currentSong: Song?,
    isPlaying: Boolean,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onSongSwipe: (Song) -> Unit,
    onToggleLike: (Song) -> Unit,
    /** Pauses or resumes when the current track is one of the favourites. */
    onTogglePlayPause: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** What the header's download button does with the tracks that are not on the device yet. */
    onDownloadAll: ((List<Song>) -> Unit)? = null,
    /** Stops what the same button started. */
    onCancelDownloads: ((List<Song>) -> Unit)? = null,
    /** Asks again for the tracks the last attempt could not fetch. */
    onRetryFailed: ((List<Song>) -> Unit)? = null,
) {
    val nothing = LocalNothingStyleEnabled.current
    var query by rememberSaveable { mutableStateOf("") }
    var pendingUnlike by remember { mutableStateOf<Song?>(null) }
    val shownSongs = remember(songs, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            songs
        } else {
            songs.filter { song ->
                song.title.contains(needle, ignoreCase = true) ||
                    song.artist.contains(needle, ignoreCase = true) ||
                    song.albumName?.contains(needle, ignoreCase = true) == true
            }
        }
    }
    val matcher = playingRowMatcher(shownSongs, currentSong)
    val favoriteCurrent = remember(songs, currentSong) {
        currentSong?.let { current -> songs.any(playingRowMatcher(songs, current)) } == true
    }
    // Two answers, from the two places that own them: the record of what is on
    // disk, and the queue of what is on its way. The header needs both to say
    // "twelve of thirty" and to know whether there is anything left to ask for.
    val saved by Downloads.saved.collectAsStateWithLifecycle()
    val active by Downloads.active.collectAsStateWithLifecycle()
    val session by DownloadSession.state.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val offlineMode by AppSettings.offlineMode.collectAsStateWithLifecycle()
    val offline = offlineMode || metered == null
    val missing = remember(songs, saved) { songs.filterNot { it.videoId in saved } }
    val inFlight = missing.count { active[it.videoId] is DownloadState.Queued || active[it.videoId] is DownloadState.Running }
    val failedSongs = remember(missing, session) {
        missing.filter { song ->
            session.items.any { it.videoId == song.videoId && it.progress is DownloadProgress.Failed }
        }
    }
    val downloadedCount = songs.size - missing.size
    val downloadState = favoriteDownloadState(
        total = songs.size,
        downloaded = downloadedCount,
        inFlight = inFlight,
        failed = failedSongs.size,
    )
    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item(key = "favorites-header") {
            Column(Modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp)) {
                FavoritesPlate(
                    count = songs.size,
                    artworkUrl = currentSong?.thumbnailUrl ?: songs.firstOrNull()?.thumbnailUrl,
                    playing = favoriteCurrent && isPlaying,
                    onPlayPause = {
                        if (favoriteCurrent && onTogglePlayPause != null) onTogglePlayPause()
                        else if (songs.isNotEmpty()) onSongClick(songs, 0)
                    },
                    onShuffle = {
                        if (songs.isNotEmpty()) {
                            val shuffled = songs.shuffled()
                            onSongClick(shuffled, 0)
                        }
                    },
                    enabled = songs.isNotEmpty(),
                )
                if (onDownloadAll != null && songs.isNotEmpty()) {
                    FavoriteDownloadBlock(
                        state = downloadState,
                        onDownload = { onDownloadAll(missing) },
                        onCancel = onCancelDownloads?.let { cancel -> { cancel(missing) } },
                        onRetry = onRetryFailed?.let { retry -> { retry(failedSongs) } },
                    )
                }
            }
        }
        if (songs.isNotEmpty()) {
            item(key = "favorites-search") {
                FavoritesSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 6.dp),
                )
            }
        }
        if (songs.isEmpty()) {
            item(key = "favorites-empty") {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.auto_empty_liked_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.auto_empty_liked_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else if (shownSongs.isEmpty()) {
            item(key = "favorites-no-results") {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.no_tracks_here),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            itemsIndexed(shownSongs, key = { _, song -> "favorite:${song.videoId}" }) { index, song ->
                SongRow(
                    song = song,
                    onClick = { onSongClick(shownSongs, index) },
                    onLongPress = { onSongLongPress(song) },
                    onSwipeToQueue = { onSongSwipe(song) },
                    isCurrent = matcher(song),
                    isPlaying = matcher(song) && isPlaying,
                    // Offline, a row that is not on this device can play nothing:
                    // dimmed rather than hidden, so the list still reads as the
                    // listener's own favourites and the missing ones can be
                    // brought back with the download button above.
                    modifier = Modifier.alpha(if (offline && song.videoId !in saved) 0.45f else 1f),
                    trailing = {
                        IconButton(
                            onClick = {
                                if (likeStatusOf(song) == LikeStatus.LIKE) {
                                    pendingUnlike = song
                                } else {
                                    onToggleLike(song)
                                }
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                PlayaIcons.StarFilled,
                                contentDescription = stringResource(R.string.remove_from_liked),
                                tint = if (likeStatusOf(song) == LikeStatus.LIKE) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    },
                )
            }
        }
    }
    pendingUnlike?.let { song ->
        AlertDialog(
            onDismissRequest = { pendingUnlike = null },
            title = { Text(stringResource(R.string.unlike_confirm_title)) },
            text = {
                Text(stringResource(R.string.unlike_confirm_message, song.title))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUnlike = null
                    onToggleLike(song)
                }) {
                    Text(stringResource(R.string.unlike_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlike = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    }
}

/**
 * A compact soft plate for Favourites: blurred cover, title and two quiet
 * actions — the RX Wave hero stripped down to its essentials.
 */
@Composable
private fun FavoritesPlate(
    count: Int,
    artworkUrl: String?,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onShuffle: () -> Unit,
    enabled: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(scheme.surfaceVariant, scheme.surfaceVariant.copy(alpha = 0.92f)),
                ),
            )
            .border(1.dp, scheme.onSurface.copy(alpha = 0.06f), shape),
    ) {
        if (!artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artworkUrl.artworkAt(HEADER_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = 0.5f }
                    .blur(24.dp),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .drawWithCache {
                    val scrim = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Black.copy(alpha = 0.10f),
                            0.5f to Color.Black.copy(alpha = 0.32f),
                            1f to scheme.surfaceVariant.copy(alpha = 0.92f),
                        ),
                        startY = 0f,
                        endY = size.height,
                    )
                    onDrawBehind { drawRect(scrim) }
                },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.auto_liked),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 32.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.W800,
                    letterSpacing = (-0.8).sp,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = pluralStringResource(R.plurals.track_count_plural, count, count),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = scheme.onSurface.copy(alpha = 0.64f),
                maxLines = 1,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FavoritesPlayPauseAction(
                playing = playing,
                onClick = onPlayPause,
                enabled = enabled,
            )
            FavoritesPlateAction(
                icon = Icons.Rounded.Shuffle,
                label = stringResource(R.string.shuffle),
                onClick = onShuffle,
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun FavoritesPlayPauseAction(
    playing: Boolean,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "favoritePlayPress",
    )
    val background by animateColorAsState(
        targetValue = if (playing) {
            scheme.primary
        } else {
            scheme.onSurface.copy(alpha = if (enabled) 0.10f else 0.04f)
        },
        animationSpec = tween(220),
        label = "favoritePlayBackground",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            !enabled -> scheme.onSurface.copy(alpha = 0.35f)
            playing -> scheme.onPrimary
            else -> scheme.onSurface.copy(alpha = 0.90f)
        },
        animationSpec = tween(220),
        label = "favoritePlayForeground",
    )
    val label = stringResource(if (playing) R.string.pause else R.string.play)

    Box(contentAlignment = Alignment.Center) {
        if (playing && enabled && !reduceMotion) {
            FavoritesPlayPulse(accent = scheme.primary, buttonSize = 42.dp)
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(CircleShape)
                .background(background)
                .border(
                    0.8.dp,
                    if (playing) scheme.primary.copy(alpha = 0.55f) else scheme.onSurface.copy(alpha = 0.10f),
                    CircleShape,
                )
                .then(
                    if (enabled) {
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .semantics {
                    role = Role.Button
                    contentDescription = label
                },
            contentAlignment = Alignment.Center,
        ) {
            if (reduceMotion) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = foreground,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                AnimatedContent(
                    targetState = playing,
                    transitionSpec = {
                        (scaleIn(
                            initialScale = 0.45f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 800f),
                        ) + fadeIn(tween(160))) togetherWith
                            (scaleOut(targetScale = 0.45f, animationSpec = tween(110)) + fadeOut(tween(110)))
                    },
                    label = "favoritePlayPause",
                ) { isPlaying ->
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = foreground,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoritesPlayPulse(accent: Color, buttonSize: androidx.compose.ui.unit.Dp) {
    val transition = rememberInfiniteTransition(label = "favoritePlayPulse")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "favoritePlayPulsePhase",
    )
    Box(
        Modifier
            .size(buttonSize * 1.5f)
            .drawBehind {
                val p = phase.value
                drawCircle(
                    color = accent.copy(alpha = (1f - p) * 0.42f),
                    radius = buttonSize.toPx() / 2f * (1f + 0.42f * p),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            },
    )
}

@Composable
private fun FavoritesPlateAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(scheme.onSurface.copy(alpha = if (enabled) 0.10f else 0.04f))
            .border(0.8.dp, scheme.onSurface.copy(alpha = 0.10f), CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = scheme.onSurface.copy(alpha = if (enabled) 0.9f else 0.35f),
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun FavoritesSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        modifier = modifier.fillMaxWidth().height(48.dp),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(scheme.surfaceVariant)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search),
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                    inner()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        },
    )
}

/**
 * What the header's download block is allowed to say.
 *
 * One of four, never a mixture: the block used to draw the start button, the
 * cancel button, the spinner and the counter side by side, so a phone at 360dp
 * wrapped "Отмена" one letter per line and grew the card over the list. The
 * state is decided here rather than by four independent booleans in the layout,
 * which is also what makes it testable — see `FavoriteDownloadStateTest`.
 */
internal sealed interface FavoriteDownloadState {

    /** Nothing running, nothing failed: something is still to fetch. */
    data class Idle(val downloaded: Int, val total: Int) : FavoriteDownloadState

    /** Anything queued or running. Cancel belongs here and nowhere else. */
    data class Downloading(val downloaded: Int, val total: Int) : FavoriteDownloadState

    /** The queue has stopped and some tracks did not arrive. */
    data class Failed(val downloaded: Int, val total: Int, val failed: Int) : FavoriteDownloadState

    /** Every track is on this device. */
    data class Complete(val total: Int) : FavoriteDownloadState
}

/**
 * Which of the four it is.
 *
 * Downloading outranks failed: as long as anything is still moving, the queue is
 * working and a retry would only add a second copy of a track already in it.
 * Failed outranks complete for the same reason in reverse — a queue that ended
 * with casualties is not a finished job, however many tracks did land.
 */
internal fun favoriteDownloadState(
    total: Int,
    downloaded: Int,
    inFlight: Int,
    failed: Int,
): FavoriteDownloadState {
    val songs = total.coerceAtLeast(0)
    val here = downloaded.coerceIn(0, songs)
    return when {
        inFlight > 0 -> FavoriteDownloadState.Downloading(here, songs)
        failed > 0 -> FavoriteDownloadState.Failed(here, songs, failed)
        songs > 0 && here >= songs -> FavoriteDownloadState.Complete(songs)
        else -> FavoriteDownloadState.Idle(here, songs)
    }
}

/**
 * The download block of the Favourites header: two short lines at most, and one
 * decision at a time.
 *
 * Every text that shares a line with a button is `weight(1f)` with a single line
 * and no wrapping, because the alternative on a narrow phone is a word folding
 * one letter per row and a card that grows over the list under it. Nothing here
 * is wider than the card, so the header keeps its height whatever the counts.
 */
@Composable
private fun FavoriteDownloadBlock(
    state: FavoriteDownloadState,
    onDownload: () -> Unit,
    onCancel: (() -> Unit)?,
    onRetry: (() -> Unit)?,
) {
    val caption = MaterialTheme.typography.bodyMedium
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        when (state) {
            is FavoriteDownloadState.Downloading -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.favorites_downloading, state.downloaded, state.total),
                        style = caption,
                        color = quiet,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCancel != null) {
                        TextButton(
                            onClick = onCancel,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.cancel),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { state.downloaded.toFloat() / state.total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(3.dp),
                    strokeCap = StrokeCap.Round,
                )
            }
            is FavoriteDownloadState.Failed -> Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.favorites_failed_count, state.failed),
                    style = caption,
                    color = quiet,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onRetry?.invoke() },
                    enabled = onRetry != null,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.favorites_retry, state.failed),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            is FavoriteDownloadState.Complete -> Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.favorites_all_offline, state.total),
                    style = caption,
                    color = quiet,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            is FavoriteDownloadState.Idle -> {
                Text(
                    text = stringResource(
                        R.string.favorites_offline_progress,
                        state.downloaded,
                        state.total,
                    ),
                    style = caption,
                    color = quiet,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.favorites_download_all,
                            (state.total - state.downloaded).coerceAtLeast(0),
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The four states at the width the layout broke at, so a regression is visible. */
@Preview(name = "Favourites download block · 360dp", widthDp = 360, showBackground = true)
@Composable
private fun FavoriteDownloadBlockPreview() {
    MaterialTheme {
        Column(
            Modifier.width(328.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FavoriteDownloadBlock(FavoriteDownloadState.Idle(12, 231), {}, null, null)
            FavoriteDownloadBlock(FavoriteDownloadState.Downloading(12, 231), {}, {}, null)
            FavoriteDownloadBlock(FavoriteDownloadState.Failed(12, 231, 5), {}, null) {}
            FavoriteDownloadBlock(FavoriteDownloadState.Complete(231), {}, null, null)
        }
    }
}
