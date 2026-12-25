package com.rentalx.playa.ui.screens

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import com.rentalx.playa.ui.components.trackArtSize
import com.rentalx.playa.ui.components.contextClick
import com.rentalx.playa.ui.AppUi
import com.rentalx.playa.sharedui.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.rentalx.playa.ui.components.longPressMenuClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.rentalx.playa.ui.components.HomeSourceBadges
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import com.rentalx.playa.ui.components.ShelfRow
import com.rentalx.playa.ui.components.shelfKey
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import com.rentalx.playa.ui.icons.PlayaIcons
import coil3.compose.AsyncImage
import com.rentalx.playa.data.model.CARD_ART_PX
import com.rentalx.playa.data.model.HEADER_ART_PX
import com.rentalx.playa.data.model.HomeShelf
import com.rentalx.playa.data.model.ROW_ART_PX
import com.rentalx.playa.data.model.ShelfItem
import com.rentalx.playa.data.model.ShelfLayout
import com.rentalx.playa.data.model.Song
import com.rentalx.playa.data.model.TopPick
import com.rentalx.playa.data.model.TopPickMood
import com.rentalx.playa.data.model.UiState
import java.util.Locale
import com.rentalx.playa.data.model.artworkAt
import com.rentalx.playa.ui.components.HERO_CARD_RATIO
import com.rentalx.playa.ui.components.MessageState
import com.rentalx.playa.ui.components.PAGE_GUTTER
import com.rentalx.playa.ui.components.RowMoreButton
import com.rentalx.playa.ui.components.PullToRefresh
import com.rentalx.playa.ui.components.SHELF_CARD_WIDTH
import com.rentalx.playa.ui.components.SearchPlayingBars
import com.rentalx.playa.ui.theme.LocalMaterial3StyleEnabled
import com.rentalx.playa.ui.components.SignInBanner
import com.rentalx.playa.ui.components.feedMoreSkeleton
import com.rentalx.playa.ui.components.feedSkeleton
import com.rentalx.playa.ui.components.feedItem
import com.rentalx.playa.ui.components.recentlyPlayedSkeleton
import com.rentalx.playa.ui.components.heroCardWidth
import com.rentalx.playa.ui.components.thumbnailBorder
import com.rentalx.playa.ui.components.trackColumnWidth
import com.rentalx.playa.ui.player.MeshGradientBackground
import com.rentalx.playa.ui.player.MeshPalette
import com.rentalx.playa.ui.player.PlayerSettings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import com.rentalx.playa.ui.rememberIsForeground

/** How far the Listen now heading and feed sit above the shared top inset. */
private val HOME_TITLE_LIFT = 28.dp

private const val RECENTS_TITLE = "Recents"
private const val RECENT_TRACKS_PER_COLUMN = 4
private const val SPOTIFY_QUICK_ITEMS = 6

private val ChipPillShape = RoundedCornerShape(50)
private val QuickPlaceholderShape = RoundedCornerShape(8.dp)
private val QuickCardShape = RoundedCornerShape(16.dp)
private val RowArtShape = RoundedCornerShape(7.dp)
private val HeroCardShape = RoundedCornerShape(18.dp)
private val ShelfArtShape = RoundedCornerShape(16.dp)

@Composable
private fun SpotifyHomeHeader(
    title: String,
    labels: List<String>,
    selected: Int,
    onSelected: (Int) -> Unit,
    personalizationHint: String? = null,
    waveLabel: String? = null,
    waveStatus: String? = null,
    waveArtwork: String? = null,
    waveGlowColors: List<Color> = emptyList(),
    waveSystemAccent: Color? = null,
    waveEnergy: () -> Float = { 0f },
    isPlaying: Boolean = false,
    isWaveStation: Boolean = isPlaying,
    onWaveToggle: (() -> Unit)? = null,
    onWaveClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val rawAccent = waveSystemAccent?.takeIf { it != Color.Unspecified } ?: scheme.primary
    val dark = scheme.onBackground.luminance() > 0.5f
    val neon = when {
        dark && rawAccent.luminance() < 0.34f -> lerp(rawAccent, Color.White, 0.52f)
        dark -> lerp(rawAccent, Color.White, 0.08f)
        !dark && rawAccent.luminance() > 0.78f -> lerp(rawAccent, Color.Black, 0.28f)
        else -> rawAccent
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                // A gentle system-accent neon wash at the top of Home. The
                // vertical pass starts and ends transparent so it never cuts a
                // visible rectangle into the page; the off-screen glow on the
                // right sits wholly inside the header's height.
                val washHeight = size.height * 0.9f
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            neon.copy(alpha = if (dark) 0.11f else 0.08f),
                            neon.copy(alpha = 0.025f),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = washHeight,
                    ),
                    size = Size(size.width, washHeight),
                )
                val glowRadius = minOf(size.width * 0.42f, size.height * 0.42f)
                val glowCenter = Offset(size.width * 1.02f, size.height * 0.48f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            neon.copy(alpha = if (dark) 0.24f else 0.17f),
                            neon.copy(alpha = 0.07f),
                            Color.Transparent,
                        ),
                        center = glowCenter,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = glowCenter,
                )
            },
    ) {
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.W800),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PAGE_GUTTER),
        )
        if (!waveLabel.isNullOrBlank() && onWaveClick != null) {
            Spacer(Modifier.height(14.dp))
            RxWaveHero(
                label = waveLabel,
                status = waveStatus,
                artworkUrl = waveArtwork,
                glowColors = waveGlowColors,
                systemAccent = waveSystemAccent,
                onStart = onWaveClick,
                onToggle = onWaveToggle,
                isWavePlaying = isPlaying,
                isWaveStation = isWaveStation,
                energy = waveEnergy,
                modifier = Modifier.padding(horizontal = PAGE_GUTTER),
            )
        }
        if (!personalizationHint.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                personalizationHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PAGE_GUTTER),
            )
        }
        if (labels.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(labels) { index, label ->
                    val active = index == selected
                    val content by animateColorAsState(
                        targetValue = if (active) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                        },
                        animationSpec = tween(180),
                        label = "tabColor",
                    )
                    Column(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelected(index) },
                            )
                            .padding(top = 10.dp, bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                            ),
                            color = content,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .width(18.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(if (active) MaterialTheme.colorScheme.onBackground else Color.Transparent),
                        )
                    }
                }
            }
        }
    }
    }
}

/** The same footprint as the quick poster rail, drawn while the feed resolves. */
@Composable
private fun SpotifyPosterRailPlaceholder() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) {
            Column(Modifier.width(132.dp)) {
                Box(
                    Modifier
                        .size(132.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.8f)
                        .height(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.55f)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
    }
}

/**
 * The quick picks as a minimal poster rail: square artwork, title and artist
 * under it, no boxes around the rows. Replaces the old two-column tile grid.
 */
@Composable
private fun SpotifyPosterRail(
    items: List<Pair<ShelfItem, String>>,
    currentSong: Song?,
    isPlaying: Boolean,
    onClick: (ShelfItem, String) -> Unit,
    onLongPress: ((ShelfItem) -> Unit)?,
) {
    val playing = remember(items, currentSong) {
        items.map { it.first }.playingItemMatcher(currentSong)
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
    ) {
        itemsIndexed(
            items,
            key = { index, (item, _) ->
                item.videoId ?: item.browseId ?: "${item.title}:${item.subtitle}:$index"
            },
        ) { _, (item, shelf) ->
            val itemPlaying = playing(item)
            Column(
                modifier = Modifier
                    .width(132.dp)
                    .longPressMenuClickable(
                        onClick = { onClick(item, shelf) },
                        onLongClick = onLongPress?.let { handler -> { handler(item) } },
                    )
                    .contextClick { onLongPress?.invoke(item) },
            ) {
                Box(
                    Modifier
                        .size(132.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    if (item.thumbnailUrl != null) {
                        AsyncImage(
                            model = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (itemPlaying) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.26f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.W700),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun List<ShelfItem>.playingItemMatcher(song: Song?): (ShelfItem) -> Boolean {
    song ?: return { false }
    // The card that was played, when the shelf holds it, and only that one —
    // see [com.rentalx.playa.data.model.playingRowMatcher], which rows use.
    if (any { it.videoId == song.videoId }) return { it.videoId == song.videoId }
    val byName = firstOrNull { it.videoId != null && it.title == song.title && it.subtitle == song.artist }
        ?: return { false }
    return { it == byName }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState<List<HomeShelf>>,
    listState: LazyListState,
    /** The tapped item and the recommendation shelf it came from. */
    onItemClick: (ShelfItem, String) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    /** The page's heading, or null for none — the desktop's pages carry no heading. */
    title: String?,
    signedIn: Boolean = true,
    onSignIn: (() -> Unit)? = null,
    /**
     * Holding a card rather than tapping it. Every card on the feed answers,
     * whichever kind it is: the caller reads the item the same way it does for
     * a tap, so a track card opens the track menu and a card that points at a
     * collection opens the album / playlist one.
     */
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    // Explore doesn't page — only Home has a continuation worth following.
    onLoadMore: (() -> Unit)? = null,
    loadingMore: Boolean = false,
    recentlyPlayedLoading: Boolean = false,
    /**
     * Whether the feed's first shelf gets the big full-bleed cards. The phone
     * leads with them; on a window as wide as a desktop's they are posters, so
     * there every shelf is the ordinary row.
     */
    leadHero: Boolean = true,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    isWavePlaying: Boolean = isPlaying,
    /**
     * The "Top Picks for You" row above Recents. Null while it has not been
     * built yet, empty when there is nothing to pick from. The row is only
     * drawn by a caller that can act on it, i.e. passes [onTopPickClick].
     */
    topPicks: List<TopPick>? = null,
    topPicksLoading: Boolean = false,
    /** The signed-in account's name, for the personal station's "Name's Station". */
    listenerName: String? = null,
    onTopPickClick: ((TopPick, String) -> Unit)? = null,
    onTopPickLongPress: ((TopPick) -> Unit)? = null,
    /** A Find Your Mood tile, and its name. The shelf is only drawn when this is set. */
    onMoodClick: ((TopPickMood, String) -> Unit)? = null,
    /** Find Your Mood's Show all: every mood and activity. */
    onMoodsShowAll: () -> Unit = {},
    /** Whether the Top Picks and mood artwork may animate — see [LocalArtworkMotion]. */
    artworkMotion: Boolean = true,
    /** Spotify-inspired greeting, functional filter chips and compact recent grid. */
    spotifyStyle: Boolean = false,
    greeting: String? = null,
    homeFilterLabels: List<String> = emptyList(),
    personalizationHint: String? = null,
    waveLabel: String? = null,
    waveStatus: String? = null,
    waveGlowColors: List<Color> = emptyList(),
    waveSystemAccent: Color? = null,
    waveEnergy: () -> Float = { 0f },
    isWaveStation: Boolean = isWavePlaying,
    onWaveToggle: (() -> Unit)? = null,
    onWaveClick: (() -> Unit)? = null,
) {
    var selectedHomeFilter by rememberSaveable { mutableIntStateOf(0) }
    val filterIndex = selectedHomeFilter.coerceIn(0, (homeFilterLabels.size - 1).coerceAtLeast(0))
    val displayedState = remember(state, filterIndex, spotifyStyle) {
        if (!spotifyStyle || state !is UiState.Success) {
            state
        } else {
            val seen = HashSet<String>()
            val shelves = state.data.mapNotNull { shelf ->
                val filtered = when (filterIndex) {
                    // 0 = Music: only playable tracks/rows. 1 = Playlists: real
                    // playlist cards only, without neural-slop uploads or the
                    // generic "all hits" shelf — the personal playlist shelf
                    // from the taste profile takes its place.
                    0 -> shelf.items.filter { it.videoId != null && !it.isVideo }
                    1 -> {
                        val title = shelf.title.trim().lowercase(Locale.ROOT)
                        if (title.contains("все хиты") || title.contains("all hits")) {
                            emptyList()
                        } else {
                            shelf.items.filter { it.isPlaylistCard() && !it.isNeuralPlaylistSlop() }
                        }
                    }
                    else -> shelf.items.filterNot { it.isVideo }
                }
                // One card per recording/collection across the whole page:
                // the same track used to sit in "For You", its artist shelf
                // and its source shelf at once.
                val items = filtered.filter { seen.add(it.identityKey()) }
                shelf.copy(items = items).takeIf { items.isNotEmpty() }
            }
            UiState.Success(shelves)
        }
    }
    val quickItems = remember(displayedState, spotifyStyle) {
        if (!spotifyStyle || displayedState !is UiState.Success) {
            emptyList()
        } else {
            val out = ArrayList<Pair<ShelfItem, String>>(SPOTIFY_QUICK_ITEMS)
            val seen = HashSet<String>()
            val shelves = displayedState.data
            var index = 0
            while (out.size < SPOTIFY_QUICK_ITEMS) {
                var added = false
                for (shelf in shelves) {
                    if (out.size >= SPOTIFY_QUICK_ITEMS) break
                    val item = shelf.items.getOrNull(index) ?: continue
                    if (seen.add(item.identityKey())) {
                        out += item to shelf.title
                        added = true
                    }
                }
                if (!added) break
                index++
            }
            out
        }
    }
    // The poster rail already shows those picks; the shelves beneath must not
    // repeat them a second time.
    val feedState = remember(displayedState, quickItems, spotifyStyle) {
        if (!spotifyStyle || displayedState !is UiState.Success) {
            displayedState
        } else {
            val railKeys = quickItems.mapTo(HashSet()) { it.first.identityKey() }
            UiState.Success(
                displayedState.data.mapNotNull { shelf ->
                    val rest = shelf.items.filterNot { it.identityKey() in railKeys }
                    shelf.copy(items = rest).takeIf { rest.isNotEmpty() }
                },
            )
        }
    }
    // Top Picks' pictures and motion wait for the feed — see LocalArtworkImages.
    val feedReady = state !is UiState.Loading
    CompositionLocalProvider(
        LocalArtworkMotion provides (artworkMotion && feedReady),
        LocalArtworkImages provides feedReady,
    ) {
    // The loops also hold still while the feed is being scrolled — see
    // LocalArtworkScrolling for why that is asked rather than provided.
    PausedWhileScrolling(listState) {
    BoxWithConstraints(modifier = modifier) {
        val viewportWidth = maxWidth
    PullToRefresh(
        refreshing = refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Only the legacy wordmark is lifted; the Spotify greeting must
            // stay below the measured frosted bar.
            contentPadding = if (title != null && !spotifyStyle) {
                PaddingValues(
                    top = (contentPadding.calculateTopPadding() - HOME_TITLE_LIFT).coerceAtLeast(0.dp),
                    bottom = contentPadding.calculateBottomPadding(),
                )
            } else {
                contentPadding
            },
        ) {
            if (title != null) {
                item {
                    if (spotifyStyle) {
                        SpotifyHomeHeader(
                            title = greeting ?: title,
                            labels = homeFilterLabels,
                            selected = filterIndex,
                            onSelected = { selectedHomeFilter = it },
                            personalizationHint = personalizationHint,
                            waveLabel = waveLabel,
                            waveStatus = waveStatus,
                            waveArtwork = currentSong?.thumbnailUrl,
                            waveGlowColors = waveGlowColors,
                            waveSystemAccent = waveSystemAccent,
                            waveEnergy = waveEnergy,
                            isPlaying = isWavePlaying,
                            isWaveStation = isWaveStation,
                            onWaveToggle = onWaveToggle,
                            onWaveClick = onWaveClick,
                        )
                    } else {
                        HomeTitle(title)
                    }
                }
            }
            if (!signedIn && onSignIn != null) {
                item {
                    // Read in this item, so a scroll starting or ending
                    // recomposes the banner alone.
                    androidx.compose.foundation.layout.Box(Modifier.animateItem()) {
                        SignInBanner(
                            onSignIn = onSignIn,
                            modifier = Modifier.padding(bottom = 8.dp),
                            motion = LocalArtworkMotion.current && !listState.isScrollInProgress,
                        )
                    }
                }
            }
            if (spotifyStyle) {
                item(key = "spotify-quick-grid") {
                    androidx.compose.foundation.layout.Box(Modifier.animateItem()) {
                        if (quickItems.isNotEmpty()) {
                            SpotifyPosterRail(
                                items = quickItems,
                                currentSong = currentSong,
                                isPlaying = isPlaying,
                                onClick = onItemClick,
                                onLongPress = onItemLongPress,
                            )
                        } else if (state is UiState.Loading) {
                            // Only while there is still a request behind it. An
                            // empty feed drew this placeholder grid forever,
                            // above a message saying there was nothing to play.
                            SpotifyPosterRailPlaceholder()
                        }
                    }
                }
            }
            if (onTopPickClick != null && (!spotifyStyle || filterIndex != 1)) {
                when {
                    !topPicks.isNullOrEmpty() -> item(key = "top-picks") {
                        Box(feedItem()) {
                            TopPicksShelf(
                                picks = topPicks,
                                listenerName = listenerName,
                                onClick = onTopPickClick,
                                onLongPress = onTopPickLongPress,
                                viewportWidth = viewportWidth,
                            )
                        }
                    }
                    topPicks == null && topPicksLoading -> topPicksSkeleton(viewportWidth = viewportWidth)
                }
            }
            when (feedState) {
                is UiState.Loading -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton()
                        // Recents owns the leading layout while its request is
                        // pending, so the feed behind it starts with ordinary
                        // shelf placeholders rather than another hero card.
                        feedSkeleton(firstIsHero = false)
                    } else {
                        feedSkeleton(firstIsHero = leadHero)
                    }
                }
                is UiState.Error -> item(key = "home-error") {
                    Box(feedItem()) {
                        MessageState(
                            feedState.message,
                            actionLabel = stringResource(Res.string.retry),
                            onAction = onRetry,
                        )
                    }
                }
                is UiState.Success -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton()
                    }
                    // An answer that carried nothing is still an answer: the
                    // home feed is empty for a listener with no account and
                    // nothing listened to yet, and drawing nothing under the
                    // filter chips looks like a page that failed to arrive.
                    if (feedState.data.isEmpty() && quickItems.isEmpty() && !recentlyPlayedLoading) {
                        item(key = "home-empty") {
                            Box(feedItem()) {
                                MessageState(
                                    stringResource(Res.string.home_empty),
                                    actionLabel = stringResource(Res.string.retry),
                                    onAction = onRetry,
                                )
                            }
                        }
                    }
                    // The loading skeleton already owns the hero slot. Until
                    // Recently Played lands, every real shelf must retain its
                    // compact-card layout instead of briefly becoming a hero.
                    itemsIndexedShelves(
                        shelves = feedState.data,
                        onMoodClick = onMoodClick,
                        onMoodsShowAll = onMoodsShowAll,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        firstIsHero = leadHero && !recentlyPlayedLoading,
                        viewportWidth = viewportWidth,
                    )
                    if (loadingMore) feedMoreSkeleton()
                }
            }
        }
    }
    }

    }
    }

    if (onLoadMore != null && state is UiState.Success) {
        val loadMore by rememberUpdatedState(onLoadMore)
        // Re-checked on every layout change, rather than on the rising edge of
        // "the tail is in view". A page that appends only a shelf or two leaves
        // the list still near its end, so an edge-triggered effect would never
        // fire a second time: the feed dead-ended at the bottom with no
        // skeleton and no request in flight to explain it. Restarting on
        // [loadingMore] re-checks the moment a page settles, so the next one is
        // asked for while the tail is still on screen to show it loading.
        LaunchedEffect(listState, loadingMore) {
            snapshotFlow {
                val layout = listState.layoutInfo
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) to layout.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (!loadingMore && total > 0 && lastVisible >= total - 3) loadMore()
            }
        }
    }
}

/**
 * Recents mirrors the artist page's top-tracks pager. Any other lead shelf keeps
 * Apple's full-bleed treatment, while the remaining shelves use square cards.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedShelves(
    shelves: List<HomeShelf>,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
    firstIsHero: Boolean = true,
    onMoodClick: ((TopPickMood, String) -> Unit)? = null,
    onMoodsShowAll: () -> Unit = {},
    viewportWidth: Dp? = null,
) {
    shelves.forEachIndexed { index, shelf ->
        // Find Your Mood follows the lead shelf, as on Apple Music's Home.
        if (index == 1 && onMoodClick != null) {
            item(key = "find-your-mood") {
                Box(feedItem()) { FindYourMoodShelf(onMoodClick, onMoodsShowAll) }
            }
        }
        item(key = shelf.title + index) {
            val openItem = remember(onItemClick, shelf.title) { { item: ShelfItem -> onItemClick(item, shelf.title) } }
            // The section arrives, moves and leaves with the rest of the feed
            // rather than appearing between two frames — see [feedItem].
            Box(feedItem()) {
                // Listen again and Quick picks are lists on the web player, as
                // Recents is here: one pager for all three.
                if (shelf.layout == ShelfLayout.LIST ||
                    (index == 0 && shelf.title.equals(RECENTS_TITLE, ignoreCase = true))
                ) {
                    RecentShelf(
                        shelf = shelf,
                        onItemClick = openItem,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        viewportWidth = viewportWidth,
                    )
                } else if (index == 0 && firstIsHero && shelf.layout == ShelfLayout.CARDS) {
                    HeroShelf(
                        shelf = shelf,
                        onItemClick = openItem,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        viewportWidth = viewportWidth,
                    )
                } else if (shelf.layout == ShelfLayout.CARDS && shelf.items.size >= 3) {
                    MixedShelf(
                        shelf = shelf,
                        onItemClick = openItem,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                    )
                } else {
                    Shelf(
                        shelf = shelf,
                        onItemClick = openItem,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                    )
                }
            }
        }
    }
}

/** The same four-rows-per-page treatment used by an artist's Top songs. */
@Composable
private fun MixedShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
) {
    val items = remember(shelf.items) { shelf.items.take(3) }
    if (items.size < 2) {
        Shelf(
            shelf = shelf,
            onItemClick = onItemClick,
            onItemLongPress = onItemLongPress,
            currentSong = currentSong,
            isPlaying = isPlaying,
        )
        return
    }
    val isCurrentItem = remember(shelf.items, currentSong) { shelf.items.playingItemMatcher(currentSong) }
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(
            localizeShelfTitle(shelf.title),
            localizeShelfSubtitle(shelf.subtitle),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER),
            verticalAlignment = Alignment.Top,
        ) {
            val big = items[0]
            ShelfCard(
                item = big,
                onClick = { onItemClick(big) },
                onLongPress = onItemLongPress?.let { handler -> { handler(big) } },
                isCurrent = isCurrentItem(big),
                isPlaying = isCurrentItem(big) && isPlaying,
                modifier = Modifier.width(176.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items.drop(1).forEach { item ->
                    CompactShelfTile(
                        item = item,
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { handler -> { handler(item) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactShelfTile(
    item: ShelfItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (item.thumbnailUrl != null) {
                AsyncImage(
                    model = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.LibraryMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.W700),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The same four-rows-per-page treatment used by an artist's Top songs. */
@Composable
private fun RecentShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
    viewportWidth: Dp? = null,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        RecentSectionHeader(title = localizeShelfTitle(shelf.title), subtitle = localizeShelfSubtitle(shelf.subtitle))
        val isCurrentItem = remember(shelf.items, currentSong) { shelf.items.playingItemMatcher(currentSong) }
        // A new list of lists on every recomposition of this shelf was pure
        // garbage: the slice only changes when the shelf itself does.
        val columns = remember(shelf.items) { shelf.items.chunked(RECENT_TRACKS_PER_COLUMN) }
        val renderRow: @Composable (Dp) -> Unit = { availableWidth ->
            val columnWidth = trackColumnWidth(availableWidth)
            ShelfRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(columns, key = { it.firstOrNull()?.shelfKey() ?: it.hashCode() }) { column ->
                    Column(Modifier.width(columnWidth)) {
                        column.forEach { item ->
                            // One lookup per row: the matcher walks the whole
                            // shelf, and it was being asked the same question
                            // twice for every row drawn.
                            val current = isCurrentItem(item)
                            RecentTrackRow(
                                item = item,
                                onClick = { onItemClick(item) },
                                onLongPress = onItemLongPress?.let { { it(item) } },
                                isCurrent = current,
                                isPlaying = current && isPlaying,
                            )
                        }
                    }
                }
            }
        }
        if (viewportWidth != null) {
            renderRow(viewportWidth)
        } else {
            BoxWithConstraints { renderRow(maxWidth) }
        }
    }
}

@Composable
private fun RecentSectionHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp)
            .fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.W700),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RecentTrackRow(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean,
    isPlaying: Boolean,
) {
    CompactTrackRow(
        title = item.title,
        subtitle = item.subtitle,
        thumbnailUrl = item.thumbnailUrl,
        onClick = onClick,
        onLongPress = onLongPress,
        isCurrent = isCurrent,
        isPlaying = isPlaying,
        isVideo = item.isVideo,
        sources = item.sources,
    )
}

/**
 * One row of Recents' four-to-a-column pager. Public so the desktop artist page
 * can list its top songs the same way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTrackRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** A music video: its thumbnail at 16:9 rather than squared off. */
    isVideo: Boolean = false,
    sources: Set<com.rentalx.playa.data.model.HomeSource> = emptySet(),
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.trackArtSize(48.dp, isVideo)) {
            AsyncImage(
                model = thumbnailUrl.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RowArtShape)
                    .thumbnailBorder(RowArtShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            HomeSourceBadges(sources)
        }
        if (onLongPress != null) {
            RowMoreButton(onClick = onLongPress)
        }
    }
}

/**
 * Listen now's large heading, with the wordmark stacked above it.
 *
 * Only the home tab carries it — the top bar no longer shows the logo, so this
 * is where the app's mark lives. Its height is taken from the heading's own
 * font size rather than a fixed dp, so the two keep their proportion under the
 * system font scale.
 */
@Composable
private fun HomeTitle(title: String, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.displayLarge
    val logoHeight = with(LocalDensity.current) { (style.fontSize * LOGO_TO_FONT).toDp() }
    Column(modifier = modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp)) {
        Icon(
            painter = painterResource(Res.drawable.ic_rx_mark),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .padding(bottom = 14.dp)
                .height(logoHeight),
        )
        // "Listen now" is hidden for now; the wordmark above stays.
        // Text(
        //     text = title,
        //     style = style,
        //     color = MaterialTheme.colorScheme.onBackground,
        // )
    }
}

/** The wordmark's height against the heading's font size. */
private const val LOGO_TO_FONT = 0.9f


/**
 * Shared by the home feed, Explore and Library so headings line up across tabs.
 *
 * [onShowAll] is only ever set on Library, whose rows stop at five cards
 * rather than running the shelf's whole length — see [LibraryGridShelf].
 * Home and Explore never pass it, so their heading is unchanged.
 */
@Composable
internal fun SectionHeader(title: String, subtitle: String = "", onShowAll: (() -> Unit)? = null) {
    val displayTitle = localizeShelfTitle(title)
    val displaySubtitle = localizeShelfSubtitle(subtitle)
    Row(
        modifier = Modifier
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.W700),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (displaySubtitle.isNotBlank()) {
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onShowAll != null) {
            Text(
                text = stringResource(Res.string.show_all),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onShowAll)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }
    }
}
@Composable
internal fun localizeShelfTitle(title: String): String {
    val trimmed = title.trim()
    return when {
        trimmed.equals("Recents", ignoreCase = true) ||
            trimmed.equals("Recently played", ignoreCase = true) ||
            trimmed.equals("Gần đây", ignoreCase = true) ||
            trimmed.equals("最近", ignoreCase = true) ->
            stringResource(Res.string.shelf_recents)
        trimmed.equals("Playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát", ignoreCase = true) ||
            trimmed.equals("再生リスト", ignoreCase = true) ->
            stringResource(Res.string.playlists)
        trimmed.equals("Albums", ignoreCase = true) ||
            trimmed.equals("Album", ignoreCase = true) ||
            trimmed.equals("アルバム", ignoreCase = true) ->
            stringResource(Res.string.albums)
        trimmed.equals("Artists", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ", ignoreCase = true) ||
            trimmed.equals("アーティスト", ignoreCase = true) ->
            stringResource(Res.string.artists)
        trimmed.equals("Subscriptions", ignoreCase = true) ||
            trimmed.equals("Đã đăng ký", ignoreCase = true) ||
            trimmed.equals("登録チャンネル", ignoreCase = true) ->
            stringResource(Res.string.subscriptions)
        trimmed.equals("Trending community playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát cộng đồng thịnh hành", ignoreCase = true) ||
            trimmed.equals("Danh sách phát thịnh hành trong cộng đồng người dùng", ignoreCase = true) ||
            trimmed.equals("急上昇のコミュニティ再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending_community_playlists)
        trimmed.equals("Featured playlists for you", ignoreCase = true) ||
            trimmed.equals("Danh sách phát đề xuất cho bạn", ignoreCase = true) ||
            trimmed.equals("Danh sách phát nổi bật dành cho bạn", ignoreCase = true) ||
            trimmed.equals("おすすめの再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_featured_playlists_for_you)
        trimmed.equals("Quick picks", ignoreCase = true) ||
            trimmed.equals("Lựa chọn nhanh", ignoreCase = true) ||
            trimmed.equals("Chọn nhanh đài phát", ignoreCase = true) ||
            trimmed.equals("クイック ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_quick_picks)
        trimmed.equals("Listen again", ignoreCase = true) ||
            trimmed.equals("Nghe lại", ignoreCase = true) ||
            trimmed.equals("もう一度聴く", ignoreCase = true) ->
            stringResource(Res.string.shelf_listen_again)
        trimmed.equals("Mixed for you", ignoreCase = true) ||
            trimmed.equals("Dành riêng cho bạn", ignoreCase = true) ||
            trimmed.equals("ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_mixed_for_you)
        trimmed.startsWith("Similar to", ignoreCase = true) -> {
            val rest = trimmed.substring(10).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.startsWith("Tương tự như", ignoreCase = true) -> {
            val rest = trimmed.substring(12).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.equals("Forgotten favorites", ignoreCase = true) ||
            trimmed.equals("Giai điệu quen thuộc", ignoreCase = true) ||
            trimmed.equals("よく聴いたお気に入りの曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_forgotten_favorites)
        trimmed.equals("Recommended music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc đề xuất", ignoreCase = true) ||
            trimmed.equals("おすすめのミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_recommended_music_videos)
        trimmed.equals("From your library", ignoreCase = true) ||
            trimmed.equals("Từ thư viện của bạn", ignoreCase = true) ||
            trimmed.equals("ライブラリから", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_your_library)
        trimmed.equals("Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
            trimmed.equals("チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_charts)
        trimmed.equals("New releases", ignoreCase = true) ||
            trimmed.equals("Bản phát hành mới", ignoreCase = true) ||
            trimmed.equals("最新リリース", ignoreCase = true) ->
            stringResource(Res.string.shelf_new_releases)
        trimmed.equals("Top music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc hàng đầu", ignoreCase = true) ||
            trimmed.equals("人気のミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_music_videos)
        trimmed.equals("For you", ignoreCase = true) ||
            trimmed.equals("Dành cho bạn", ignoreCase = true) ||
            trimmed.equals("あなたへのおすすめ", ignoreCase = true) ->
            stringResource(Res.string.shelf_for_you)
        trimmed.equals("Hits today", ignoreCase = true) ||
            trimmed.equals("Today's Hits", ignoreCase = true) ||
            trimmed.equals("Bản hit hôm nay", ignoreCase = true) ||
            trimmed.equals("今日のヒット曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_hits_today)
        trimmed.equals("Artists on the rise", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ đang lên", ignoreCase = true) ->
            stringResource(Res.string.shelf_artists_on_the_rise)
        trimmed.equals("Concerts", ignoreCase = true) ||
            trimmed.equals("Buổi hòa nhạc", ignoreCase = true) ||
            trimmed.equals("コンサート", ignoreCase = true) ->
            stringResource(Res.string.shelf_concerts)
        trimmed.startsWith("Shorts", ignoreCase = true) ||
            trimmed.equals("Shorts nổi bật", ignoreCase = true) ||
            trimmed.equals("ショート", ignoreCase = true) ->
            stringResource(Res.string.shelf_shorts)
        trimmed.equals("Trending", ignoreCase = true) ||
            trimmed.equals("Thịnh hành", ignoreCase = true) ||
            trimmed.equals("急上昇", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending)
        else -> title
    }
}
@Composable
internal fun localizeShelfSubtitle(subtitle: String): String {
    val trimmed = subtitle.trim()
    return when {
        trimmed.equals("TOP TUNES RIGHT NOW", ignoreCase = true) ||
            trimmed.equals("Top tunes right now", ignoreCase = true) ||
            trimmed.equals("Giai điệu hàng đầu hiện nay", ignoreCase = true) ||
            trimmed.equals("注目の曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_tunes_right_now)
        trimmed.equals("From the community", ignoreCase = true) ||
            trimmed.equals("Từ cộng đồng", ignoreCase = true) ||
            trimmed.equals("コミュニティより", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_the_community)
        trimmed.equals("YouTube Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng YouTube", ignoreCase = true) ||
            trimmed.equals("YouTube チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_youtube_charts)
        else -> subtitle
    }
}

@Composable
internal fun localizeCardSubtitle(subtitle: String): String {
    if (subtitle.isBlank()) return subtitle
    val delimiter = " • "
    val lowerAll = subtitle.lowercase(Locale.ROOT)
    val maybeTranslatable = lowerAll.contains(delimiter) ||
        lowerAll == "song" || lowerAll == "titre" || lowerAll == "bài hát" || lowerAll == "曲" ||
        lowerAll == "single" || lowerAll == "đĩa đơn" || lowerAll == "シングル" ||
        lowerAll == "chart" || lowerAll == "bảng xếp hạng" || lowerAll == "チャート" ||
        lowerAll == "playlist" || lowerAll == "danh sách phát" || lowerAll == "再生リスト" ||
        lowerAll.endsWith(" views") || lowerAll.endsWith(" view") || lowerAll.endsWith(" lượt xem") ||
        lowerAll.endsWith(" plays") || lowerAll.endsWith(" play") || lowerAll.endsWith(" lượt phát") ||
        lowerAll.endsWith(" songs") || lowerAll.endsWith(" song") || lowerAll.endsWith(" bài hát") ||
        lowerAll.endsWith("視聴") || lowerAll.endsWith("再生") || lowerAll.endsWith("曲")
    if (!maybeTranslatable) return subtitle

    val parts = if (subtitle.contains(delimiter)) subtitle.split(delimiter) else listOf(subtitle)
    val localizedParts = parts.map { part ->
        val trimmed = part.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        when {
            trimmed.equals("Song", ignoreCase = true) || trimmed.equals("Titre", ignoreCase = true) ||
                trimmed.equals("Bài hát", ignoreCase = true) || trimmed.equals("曲", ignoreCase = true) ->
                stringResource(Res.string.shelf_song_item)
            trimmed.equals("Single", ignoreCase = true) || trimmed.equals("Đĩa đơn", ignoreCase = true) ||
                trimmed.equals("シングル", ignoreCase = true) ->
                stringResource(Res.string.shelf_single)
            trimmed.equals("Chart", ignoreCase = true) || trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
                trimmed.equals("チャート", ignoreCase = true) ->
                stringResource(Res.string.shelf_chart)
            trimmed.equals("Playlist", ignoreCase = true) || trimmed.equals("Danh sách phát", ignoreCase = true) ||
                trimmed.equals("再生リスト", ignoreCase = true) ->
                stringResource(Res.string.playlist)
            lower.endsWith(" views") || lower.endsWith(" view") || lower.endsWith(" lượt xem") ||
                lower.endsWith(" 回視聴") || lower.endsWith("回視聴") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_views_format, count) else part
            }
            lower.endsWith(" plays") || lower.endsWith(" play") || lower.endsWith(" lượt phát") ||
                lower.endsWith(" 回再生") || lower.endsWith("回再生") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_plays_format, count) else part
            }
            lower.endsWith(" songs") || lower.endsWith(" song") || lower.endsWith(" bài hát") ||
                lower.endsWith(" 曲") || lower.endsWith("曲") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_songs_format, count) else part
            }
            else -> part
        }
    }
    return localizedParts.joinToString(delimiter)
}

@Composable
private fun HeroShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    viewportWidth: Dp? = null,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(shelf.title, shelf.subtitle)
        val isCurrentItem = remember(shelf.items, currentSong) { shelf.items.playingItemMatcher(currentSong) }
        // Measured rather than taken as a share of the parent, because the card
        // has a ceiling as well as a fraction — see [heroCardWidth]. A fixed
        // width is also the only one of the two the aspect ratio below can turn
        // into a height, so the card keeps its shape however it was arrived at.
        val renderRow: @Composable (Dp) -> Unit = { availableWidth ->
            val cardWidth = heroCardWidth(availableWidth)
            ShelfRow(
                state = rememberLazyListState(),
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(shelf.items, key = { it.shelfKey() }) { item ->
                    HeroCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        modifier = Modifier.width(cardWidth),
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                    )
                }
            }
        }
        if (viewportWidth != null) {
            renderRow(viewportWidth)
        } else {
            BoxWithConstraints { renderRow(maxWidth) }
        }
    }
}

/** Big card: artwork with the caption laid over a scrim, as on Listen Now. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Box(
        modifier = modifier
            .aspectRatio(HERO_CARD_RATIO)
            .clip(HeroCardShape)
            .thumbnailBorder(HeroCardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        AsyncImage(
            model = item.thumbnailUrl.artworkAt(HEADER_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                    ),
                )
                .padding(start = 16.dp, end = 16.dp, top = 34.dp, bottom = 14.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                val displaySubtitle = localizeCardSubtitle(item.subtitle)
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * [leadingCard] rides at the head of the row, ahead of the content — the
 * Library tab's "New playlist" tile, which belongs among the playlists rather
 * than in a bar somewhere above them. [onItemLongPress] opens the album /
 * playlist menu, and is null only where a card points at something with no
 * track list behind it to act on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Shelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    leadingCard: (@Composable () -> Unit)? = null,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(shelf.title, shelf.subtitle)
        val isCurrentItem = remember(shelf.items, currentSong) { shelf.items.playingItemMatcher(currentSong) }
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            leadingCard?.let { card -> item(key = "leading") { card() } }
            items(shelf.items, key = { it.shelfKey() }) { item ->
                if (shelf.layout == ShelfLayout.VIDEO) {
                    VideoShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                    )
                } else {
                    ShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                    )
                }
            }
        }
    }
}

/**
 * A music video, as the web player lays one out: the thumbnail at its own
 * 16:9 rather than cropped into a square, the title and credit under it. About
 * as tall as the square cards, so a video shelf sits in the feed's rhythm.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier.width(VIDEO_CARD_WIDTH),
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    titleColor: Color = MaterialTheme.colorScheme.onBackground,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    placeholderColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(VIDEO_ASPECT)
                .clip(shelfArtShape())
                .thumbnailBorder(shelfArtShape())
                .background(placeholderColor),
        ) {
            AsyncImage(
                // Video stills are not resizable googleusercontent art; the
                // largest the row listed is already about card size.
                model = item.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = localizeCardSubtitle(item.subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = subtitleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A music video's frame. */
const val VIDEO_ASPECT = 16f / 9f

/**
 * Whether a card is a playlist rather than an album, an artist page or a track.
 *
 * YouTube addresses playlists as `VL…` and radios as `RD…`; this app's own
 * collections use a `scheme:` prefix. Everything else with a browse id is an
 * album (`MPRE`), a single (`OLAK`) or an artist (`UC`), none of which belongs
 * under a chip that says "Playlists".
 */
private fun ShelfItem.isPlaylistCard(): Boolean {
    val id = browseId ?: return false
    return id.startsWith("VL") || id.startsWith("RD") ||
        id.startsWith("local:") || id.startsWith("spotify:") ||
        id.startsWith("yandex:") || id.startsWith("soundcloud:")
}

private fun ShelfItem.identityKey(): String =
    videoId?.takeIf { it.isNotBlank() }
        ?: browseId?.takeIf { it.isNotBlank() }
        ?: "${title.trim().lowercase(Locale.ROOT)}|${subtitle.trim().lowercase(Locale.ROOT)}"

/** Playlist cards advertising a neural/AI generation in the title or channel. */
private val NEURAL_PLAYLIST_MARKERS = Regex(
    """(?<![\p{L}\p{N}])(?:нейросет\p{L}*|нейро(?:слоп|плейлист|музык\p{L}*)|suno|udio|musicgen|ai[ -]?(?:playlist|music|generated|mix)|ai-generated|\(ai\)|\[ai\])(?![\p{L}\p{N}])|""" +
        """(?<![\p{L}\p{N}])(?:ии|ai)[ -]?(?:плейлист|подборк|микс)\p{L}*""",
    RegexOption.IGNORE_CASE,
)

private fun ShelfItem.isNeuralPlaylistSlop(): Boolean =
    NEURAL_PLAYLIST_MARKERS.containsMatchIn(title) ||
        NEURAL_PLAYLIST_MARKERS.containsMatchIn(subtitle)

/** Wide enough that a 16:9 card stands about as tall as a square [SHELF_CARD_WIDTH] one. */
val VIDEO_CARD_WIDTH = 248.dp

/**
 * A card that isn't a thing yet — the dashed "New playlist" tile at the head
 * of the Library's playlist row, sized to sit in line with the covers beside
 * it rather than as a button bolted above them.
 */
@Composable
internal fun NewShelfCard(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** A full-colour mark drawn in place of [icon], for a card that stands for a brand. */
    logo: DrawableResource? = null,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shelfArtShape())
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                // The mark is a disc with the bars cut out, so tinting it
                // leaves the bars clear: white on dark, black on light.
                Icon(
                    painter = painterResource(logo),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A device-folder card: mesh gradient in the folder's colours with its glyph
 * on top. One composable for local music, WebDAV and SMB rather than three
 * copies of the same box.
 */
@Composable
private fun ServiceCard(colors: List<Color>, trackKey: String, icon: ImageVector) {
    val palette = remember { MeshPalette(colors) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shelfArtShape()),
        contentAlignment = Alignment.Center,
    ) {
        MeshGradientBackground(
            palette = palette,
            trackKey = trackKey,
            continuous = false,
            blurRadius = 24.dp,
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

/**
 * Corner radius of a shelf's artwork.
 *
 * The classic skin keeps the tight 12 dp the cards were drawn with; the
 * Material 3 skin rounds them to 20 dp, which is what gives a row of cards the
 * softer shape the appearance it follows is known for.
 */
@Composable
private fun shelfArtShape() = ShelfArtShape

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** Set on a Library playlist card that's in [AppSettings.pinnedPlaylists][com.rentalx.playa.data.settings.AppSettings.pinnedPlaylists]. */
    isPinned: Boolean = false,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        when (item.browseId) {
            "local:downloads" -> {
                val palette = remember { MeshPalette(listOf(Color(0xFF1E3C72), Color(0xFF2A5298))) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(shelfArtShape()),
                    contentAlignment = Alignment.Center,
                ) {
                    MeshGradientBackground(
                        palette = palette,
                        trackKey = "local:downloads",
                        continuous = false,
                        blurRadius = 24.dp,
                    )
                    Icon(
                        imageVector = PlayaIcons.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            "local:all" -> ServiceCard(
                colors = listOf(Color(0xFF134E5E), Color(0xFF71B280)),
                trackKey = "local:all",
                icon = Icons.Rounded.LibraryMusic,
            )
            "local:cache" -> ServiceCard(
                colors = listOf(Color(0xFF42275A), Color(0xFF734B6D)),
                trackKey = "local:cache",
                icon = Icons.Rounded.Cached,
            )
            "local:webdav" -> ServiceCard(
                colors = listOf(Color(0xFF3A1C71), Color(0xFFD76D77)),
                trackKey = "local:webdav",
                icon = Icons.Rounded.Folder,
            )
            "local:smb" -> ServiceCard(
                colors = listOf(Color(0xFF0F2027), Color(0xFF2C5364)),
                trackKey = "local:smb",
                icon = Icons.Rounded.Storage,
            )
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(shelfArtShape())
                        .thumbnailBorder(shelfArtShape())
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    AsyncImage(
                        model = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPinned) {
                Icon(
                    imageVector = PlayaIcons.Pin,
                    contentDescription = stringResource(Res.string.pinned),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        HomeSourceBadges(item.sources, Modifier.padding(top = 4.dp))
        val displaySubtitle = localizeCardSubtitle(item.subtitle)
        Text(
            text = displaySubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
