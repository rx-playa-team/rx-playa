package com.rentalx.playa.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import com.rentalx.playa.AppIcon
import com.rentalx.playa.IconFamily
import com.rentalx.playa.R
import com.rentalx.playa.data.LocalMediaRepository
import com.rentalx.playa.data.lyrics.translationLanguageName
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.settings.DownloadQuality
import com.rentalx.playa.data.settings.ThemeMode
import com.rentalx.playa.download.DownloadFolder
import com.rentalx.playa.ui.components.GlassQualityMode
import com.rentalx.playa.ui.components.IosSwitch
import com.rentalx.playa.ui.icons.SfIcons
import com.rentalx.playa.ui.player.fullBleedArtworkAvailable
import com.rentalx.playa.ui.theme.AppAccent
import java.util.Locale
import kotlin.math.roundToInt

private const val CACHE_WARNING_MB = 2048
private const val CACHE_UNLIMITED_STOP_MB = 10 * 1024 + 512

/** Category 3: Live Preview, Theme, Accent/Material You, Liquid Glass, Font, Icons, Canvas & Lyrics. */
@Composable
internal fun AppearanceAndGlassSection(
    search: SettingsSearch,
    windowWidth: Dp,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onEditSignatureApi: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
) {
    val context = LocalContext.current
    val glassEnabled by AppSettings.liquidGlassEnabled.collectAsStateWithLifecycle()
    val glassQuality by AppSettings.glassQualityMode.collectAsStateWithLifecycle()
    val accentKey by AppSettings.accentKey.collectAsStateWithLifecycle()
    val reduceMotion by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val materialYou by AppSettings.materialYou.collectAsStateWithLifecycle()
    val customAccent by AppSettings.customAccent.collectAsStateWithLifecycle()
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val appFont by AppSettings.appFont.collectAsStateWithLifecycle()
    val fullBleedArtwork by AppSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val legacyMeshGradient by AppSettings.legacyMeshGradient.collectAsStateWithLifecycle()
    val animatedCanvas by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val canvasOverCellular by AppSettings.canvasOverCellular.collectAsStateWithLifecycle()
    val signatureApiEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    val signatureApiUrl by AppSettings.signatureApiUrl.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val lyricsPreferUser by AppSettings.lyricsPreferUser.collectAsStateWithLifecycle()
    val lyricsBlur by AppSettings.lyricsBlur.collectAsStateWithLifecycle()
    val lyricsSources by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val translationLanguage by AppSettings.translationLanguage.collectAsStateWithLifecycle()
    val followIcon by AppSettings.accentFollowsIcon.collectAsStateWithLifecycle()

    SearchableSettingsGroup(
        search,
        header = stringResource(R.string.appearance),
        hideHeaderInPage = true,
    ) {
        val themeTitle = stringResource(R.string.theme)
        row(themeTitle, "dark mode", "light mode", "oled", "system") {
            SettingsRow(icon = Icons.Rounded.Brightness4, title = themeTitle)
            SegmentedControl(
                options = ThemeMode.entries.map { it.localizedLabel() },
                selectedIndex = ThemeMode.entries.indexOf(theme),
                onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
            )
        }
        val glassTitle = stringResource(R.string.liquid_glass_title)
        row(glassTitle, "glass", "frost", "blur", "refract") {
            SettingsRow(
                icon = SfIcons.BlurOn,
                title = glassTitle,
                subtitle = stringResource(R.string.liquid_glass_subtitle),
                trailing = {
                    IosSwitch(
                        checked = glassEnabled,
                        onCheckedChange = AppSettings::setLiquidGlassEnabled,
                    )
                },
                onClick = { AppSettings.setLiquidGlassEnabled(!glassEnabled) },
            )
        }
        val accentTitle = stringResource(R.string.accent_colour)
        row(accentTitle, "colour", "color", "accent", "theme") {
            SettingsRow(icon = SfIcons.Appearance, title = accentTitle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppAccent.entries.forEach { option ->
                    val selected = !materialYou && customAccent == null && !followIcon &&
                        option.key == accentKey
                    val selection by animateFloatAsState(
                        targetValue = if (selected) 1.14f else 1f,
                        animationSpec = tween(if (reduceMotion) 0 else 190),
                        label = "accentSelection",
                    )
                    val swatch = if (option == AppAccent.DEFAULT) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        option.color
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .graphicsLayer {
                                scaleX = selection
                                scaleY = selection
                            }
                            .clip(RoundedCornerShape(50))
                            .background(swatch)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(50),
                            )
                            .clickable(onClickLabel = option.display) {
                                AppSettings.setMaterialYou(false)
                                AppSettings.setAccentFollowsIcon(false)
                                AppSettings.setCustomAccent(null)
                                AppSettings.setAccentKey(option.key)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (option == AppAccent.DEFAULT) {
                            Text(
                                text = "A",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.surface,
                            )
                        }
                    }
                }
            }
        }
        val youTitle = stringResource(R.string.material_you_title)
        row(youTitle, "wallpaper", "monet", "dynamic", "material you") {
            SettingsRow(
                icon = SfIcons.Appearance,
                title = youTitle,
                subtitle = stringResource(R.string.material_you_subtitle),
                trailing = {
                    IosSwitch(checked = materialYou, onCheckedChange = AppSettings::setMaterialYou)
                },
                onClick = { AppSettings.setMaterialYou(!materialYou) },
            )
        }
        val customTitle = stringResource(R.string.custom_accent_title)
        row(customTitle, "accent", "hue", "custom colour") {
            SettingsRow(
                icon = SfIcons.Appearance,
                title = customTitle,
                subtitle = stringResource(R.string.custom_accent_hint),
                trailing = {
                    TextButton(onClick = { AppSettings.setCustomAccent(null) }) {
                        Text(stringResource(R.string.custom_accent_reset))
                    }
                },
            )
            AccentHuePicker(
                initial = customAccent?.let { Color(it) } ?: MaterialTheme.colorScheme.primary,
                onChange = {
                    AppSettings.setMaterialYou(false)
                    AppSettings.setAccentFollowsIcon(false)
                    AppSettings.setCustomAccent(it.toArgb().toLong() and 0xFFFFFFFFL)
                },
            )
        }
        val fontTitle = stringResource(R.string.font)
        row(fontTitle, "typeface", "sf pro", "system", "legacy") {
            SettingsRow(
                icon = SfIcons.Font,
                title = fontTitle,
                subtitle = appFont.description(),
                value = appFont.localizedLabel(),
                onClick = { onOpenChoice(SettingsChoiceKind.FONT) },
            )
        }
        if (fullBleedArtworkAvailable(windowWidth)) {
            val fullScreenCoverArtTitle = stringResource(R.string.full_screen_cover_art)
            row(fullScreenCoverArtTitle, "artwork", "player") {
                SettingsRow(
                    icon = SfIcons.Fullscreen,
                    title = fullScreenCoverArtTitle,
                    subtitle = stringResource(R.string.full_screen_cover_art_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = fullBleedArtwork,
                            onCheckedChange = AppSettings::setFullBleedArtwork,
                        )
                    },
                    onClick = { AppSettings.setFullBleedArtwork(!fullBleedArtwork) },
                )
            }
        }
        val legacyMeshGradientTitle = stringResource(R.string.legacy_mesh_gradient)
        row(legacyMeshGradientTitle, "background", "player") {
            SettingsRow(
                icon = SfIcons.Gradient,
                title = legacyMeshGradientTitle,
                subtitle = stringResource(R.string.legacy_mesh_gradient_subtitle),
                trailing = {
                    IosSwitch(
                        checked = legacyMeshGradient,
                        onCheckedChange = AppSettings::setLegacyMeshGradient,
                    )
                },
                onClick = { AppSettings.setLegacyMeshGradient(!legacyMeshGradient) },
            )
        }
        val animatedCoverArtTitle = stringResource(R.string.animated_cover_art)
        row(animatedCoverArtTitle, "canvas", "video", "spotify") {
            SettingsRow(
                icon = SfIcons.Animation,
                title = animatedCoverArtTitle,
                subtitle = stringResource(R.string.animated_cover_art_subtitle),
                trailing = {
                    IosSwitch(
                        checked = animatedCanvas,
                        onCheckedChange = AppSettings::setAnimatedCanvas,
                    )
                },
                onClick = { AppSettings.setAnimatedCanvas(!animatedCanvas) },
            )
        }
        if (animatedCanvas) {
            val coverCellularTitle = stringResource(R.string.animated_cover_cellular)
            row(coverCellularTitle, "canvas", "cellular", divided = false) {
                SettingsSubRow(
                    title = coverCellularTitle,
                    checked = canvasOverCellular,
                    onCheckedChange = AppSettings::setCanvasOverCellular,
                )
            }
            val spotifyCanvasTitle = stringResource(R.string.integrate_spotify_canvas)
            row(spotifyCanvasTitle, "spotify", "canvas", divided = false) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onSpotifyCanvasAuth)
                        .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = spotifyCanvasTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Chevron()
                }
            }
        }
        val artistSignaturesTitle = stringResource(R.string.artist_signatures)
        row(artistSignaturesTitle, "signature", "artist", "logo") {
            SettingsRow(
                icon = SfIcons.Draw,
                title = artistSignaturesTitle,
                subtitle = stringResource(R.string.artist_signatures_subtitle),
                trailing = {
                    IosSwitch(
                        checked = signatureApiEnabled,
                        onCheckedChange = AppSettings::setSignatureApiEnabled,
                    )
                },
                onClick = { AppSettings.setSignatureApiEnabled(!signatureApiEnabled) },
            )
        }
        if (signatureApiEnabled) {
            val signatureUrlTitle = stringResource(R.string.artist_signatures_url)
            row(signatureUrlTitle, "signature", "api", "url", divided = false) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onEditSignatureApi)
                        .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = signatureUrlTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = signatureApiUrl.ifBlank { stringResource(R.string.artist_signatures_unconfigured) },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Chevron()
                }
            }
        }
        val syncedLyricsTitle = stringResource(R.string.synced_lyrics)
        row(syncedLyricsTitle, "lyrics", "translation", "lrclib", "musixmatch") {
            SettingsRow(
                icon = SfIcons.Notes,
                title = syncedLyricsTitle,
                subtitle = stringResource(R.string.synced_lyrics_subtitle),
                trailing = {
                    IosSwitch(
                        checked = syncedLyrics,
                        onCheckedChange = AppSettings::setSyncedLyrics,
                    )
                },
                onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
            )
        }
        if (syncedLyrics) {
            val preferUserLyricsTitle = stringResource(R.string.lyrics_prefer_user)
            row(preferUserLyricsTitle, "lyrics", "own", "user") {
                SettingsRow(
                    icon = SfIcons.Notes,
                    title = preferUserLyricsTitle,
                    subtitle = stringResource(R.string.lyrics_prefer_user_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lyricsPreferUser,
                            onCheckedChange = AppSettings::setLyricsPreferUser,
                        )
                    },
                    onClick = { AppSettings.setLyricsPreferUser(!lyricsPreferUser) },
                )
            }
            val lyricsBlurTitle = stringResource(R.string.blur_unfocused_lyrics)
            row(lyricsBlurTitle, "lyrics", "blur") {
                SettingsRow(
                    icon = SfIcons.BlurOn,
                    title = lyricsBlurTitle,
                    subtitle = stringResource(R.string.blur_unfocused_lyrics_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = lyricsBlur,
                            onCheckedChange = AppSettings::setLyricsBlur,
                        )
                    },
                    onClick = { AppSettings.setLyricsBlur(!lyricsBlur) },
                )
            }
            val lyricsSourcesTitle = stringResource(R.string.lyrics_sources)
            row(lyricsSourcesTitle, "lyrics", "lrclib", "musixmatch") {
                SettingsRow(
                    icon = SfIcons.Language,
                    title = lyricsSourcesTitle,
                    subtitle = lyricsSources
                        .sortedBy { it.ordinal }
                        .joinToString(", ") { it.label }
                        .ifEmpty { stringResource(R.string.no_lyrics_sources_enabled) },
                    trailing = { Chevron() },
                    onClick = onLyricsSources,
                )
            }
            val translationLanguageTitle = stringResource(R.string.translation_language)
            row(translationLanguageTitle, "lyrics", "translate") {
                SettingsRow(
                    icon = SfIcons.Translate,
                    title = translationLanguageTitle,
                    subtitle = if (translationLanguage.isBlank()) {
                        stringResource(R.string.translation_language_subtitle)
                    } else {
                        translationLanguageName(
                            translationLanguage,
                            AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault(),
                        )
                    },
                    trailing = { Chevron() },
                    onClick = onTranslationLanguage,
                )
            }
        }
        val appIconTitle = stringResource(R.string.app_icon)
        row(appIconTitle, "icon", "launcher", "logo") {
            var selectedIcon by remember { mutableStateOf(AppIcon.current(context)) }
            var openFamily by remember { mutableStateOf(selectedIcon.family) }
            SettingsRow(icon = SfIcons.Apps, title = appIconTitle)
            IconFamily.entries.forEach { family ->
                val icons = AppIcon.inFamily(family)
                if (icons.isEmpty()) return@forEach
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = ROW_INSET, end = ROW_INSET, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(family.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = ROW_INSET, end = ROW_INSET, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    icons.forEach { option ->
                        IconTile(
                            option = option,
                            selected = option == selectedIcon,
                            open = option.family == openFamily,
                            onClick = {
                                openFamily = option.family
                                selectedIcon = option
                                AppIcon.apply(context, option)
                                AppSettings.setIconAccent(option.accent)
                            },
                        )
                    }
                }
            }
        }
        val iconAccentTitle = stringResource(R.string.app_icon_accent_title)
        row(iconAccentTitle, "icon", "accent", "colour", "color", divided = false) {
            SettingsRow(
                icon = SfIcons.Appearance,
                title = iconAccentTitle,
                subtitle = stringResource(R.string.app_icon_accent_subtitle),
                trailing = {
                    IosSwitch(
                        checked = followIcon,
                        onCheckedChange = AppSettings::setAccentFollowsIcon,
                    )
                },
                onClick = { AppSettings.setAccentFollowsIcon(!followIcon) },
            )
        }
    }
}

/** Category 4: Offline downloads, folders, local music library, and audio/image cache. */
@Composable
internal fun DownloadsAndLocalSection(
    search: SettingsSearch,
    downloadFolderStatus: String?,
    downloadFolderUsedBytes: Long?,
    onClearDownloadFolderStatus: () -> Unit,
    downloadFolderPicker: ActivityResultLauncher<android.net.Uri?>,
    localMusicFolderPicker: ActivityResultLauncher<android.net.Uri?>,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onRequestClearSongCache: () -> Unit,
) {
    val context = LocalContext.current
    val offlineMode by AppSettings.offlineMode.collectAsStateWithLifecycle()
    val downloadQuality by AppSettings.downloadQuality.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by AppSettings.wifiOnlyDownloads.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val downloadTreeUri by AppSettings.downloadTreeUri.collectAsStateWithLifecycle()
    val downloadFolderFellBack by DownloadFolder.fellBack.collectAsStateWithLifecycle()
    val exportDownloads by AppSettings.exportDownloads.collectAsStateWithLifecycle()
    val syncDownloadedPlaylists by AppSettings.syncDownloadedPlaylists.collectAsStateWithLifecycle()
    val localMusicFolderUri by AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    val filterNonMusicAudio by AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    val showCacheFolder by AppSettings.showCacheFolder.collectAsStateWithLifecycle()
    val cacheLimitBytes by AppSettings.audioCacheLimitBytes.collectAsStateWithLifecycle()
    val cacheUnlimited = cacheLimitBytes == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
    val cacheLimitMb = if (cacheUnlimited) CACHE_UNLIMITED_STOP_MB else (cacheLimitBytes / (1024 * 1024)).toInt()
    val unlimitedLabel = stringResource(R.string.song_cache_unlimited)
    val cacheLimitLabel = if (cacheUnlimited) unlimitedLabel else formatCacheSize(cacheLimitMb)

    SearchableSettingsGroup(search, header = stringResource(R.string.downloads)) {
        val offlineModeTitle = stringResource(R.string.offline_mode)
        row(offlineModeTitle, "offline", "network", "no connection") {
            SettingsRow(
                icon = SfIcons.CloudOff,
                title = offlineModeTitle,
                subtitle = stringResource(R.string.offline_mode_subtitle),
                trailing = {
                    IosSwitch(
                        checked = offlineMode,
                        onCheckedChange = AppSettings::setOfflineMode,
                    )
                },
                onClick = { AppSettings.setOfflineMode(!offlineMode) },
            )
        }
        val downloadQualityTitle = stringResource(R.string.download_quality)
        row(downloadQualityTitle, "offline", "lossless") {
            SettingsRow(
                icon = SfIcons.Download,
                title = downloadQualityTitle,
                subtitle = stringResource(R.string.download_quality_subtitle, downloadQuality.perTrack),
                value = downloadQuality.localizedLabel(),
                valueBelowTitle = true,
                onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_QUALITY) },
            )
        }
        val downloadWifiOnlyTitle = stringResource(R.string.download_wifi_only)
        row(downloadWifiOnlyTitle, "wi-fi", "cellular", divided = false) {
            SettingsSubRow(
                title = downloadWifiOnlyTitle,
                checked = wifiOnlyDownloads,
                onCheckedChange = AppSettings::setWifiOnlyDownloads,
                badge = stringResource(R.string.blocking).takeIf { wifiOnlyDownloads && metered == true },
            )
        }
        val downloadFolderTitle = stringResource(R.string.download_folder)
        val downloadFolderPath = LocalMediaRepository.selectedFolderLabel(downloadTreeUri)
            ?: if (exportDownloads) DownloadFolder.defaultLabel else stringResource(R.string.download_folder_app_storage)
        val downloadFolderNotice = downloadFolderStatus
            ?: if (downloadFolderFellBack) stringResource(R.string.download_folder_lost, DownloadFolder.defaultLabel) else null
        val downloadFolderUsage = downloadFolderUsedBytes?.let { bytes ->
            stringResource(R.string.download_folder_usage, formatDownloadSize(bytes))
        }
        row(downloadFolderTitle, "folder", "storage", "sd card", "downloads") {
            SettingsRow(
                icon = SfIcons.Folder,
                title = downloadFolderTitle,
                subtitle = buildString {
                    append(downloadFolderPath)
                    if (downloadFolderUsage != null) append('\n').append(downloadFolderUsage)
                    if (downloadFolderNotice != null) append('\n').append(downloadFolderNotice)
                    if (downloadTreeUri.isNotBlank()) {
                        append('\n').append(stringResource(R.string.download_folder_existing_note))
                    }
                },
                onClick = { downloadFolderPicker.launch(null) },
            )
        }
        if (downloadTreeUri.isNotBlank()) {
            val downloadFolderResetTitle = stringResource(R.string.download_folder_reset)
            row(downloadFolderResetTitle, "default", "folder", "music") {
                SettingsRow(
                    icon = SfIcons.LibraryMusic,
                    title = downloadFolderResetTitle,
                    subtitle = stringResource(R.string.download_folder_reset_subtitle, DownloadFolder.defaultLabel),
                    onClick = {
                        DownloadFolder.reset(context)
                        onClearDownloadFolderStatus()
                    },
                )
            }
        }
        val exportDownloadsTitle = stringResource(R.string.export_compatible_downloads)
        row(exportDownloadsTitle, "music folder") {
            SettingsRow(
                icon = SfIcons.Folder,
                title = exportDownloadsTitle,
                subtitle = DownloadFolder.defaultLabel.takeIf { exportDownloads },
                trailing = {
                    IosSwitch(
                        checked = exportDownloads,
                        onCheckedChange = AppSettings::setExportDownloads,
                    )
                },
                onClick = { AppSettings.setExportDownloads(!exportDownloads) },
            )
        }
        val syncPlaylistsTitle = stringResource(R.string.sync_downloaded_playlists)
        row(syncPlaylistsTitle, "playlist", "new songs", "background", "automatic") {
            SettingsRow(
                icon = SfIcons.Download,
                title = syncPlaylistsTitle,
                subtitle = stringResource(R.string.sync_downloaded_playlists_subtitle),
                trailing = {
                    IosSwitch(
                        checked = syncDownloadedPlaylists,
                        onCheckedChange = AppSettings::setSyncDownloadedPlaylists,
                    )
                },
                onClick = { AppSettings.setSyncDownloadedPlaylists(!syncDownloadedPlaylists) },
            )
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.local_music)) {
        val localMusicFolderTitle = stringResource(R.string.local_music_folder)
        row(localMusicFolderTitle, "folder", "offline", "files") {
            SettingsRow(
                icon = SfIcons.Folder,
                title = localMusicFolderTitle,
                subtitle = LocalMediaRepository.selectedFolderLabel(localMusicFolderUri)
                    ?: stringResource(R.string.all_audio_folders),
                onClick = { localMusicFolderPicker.launch(null) },
            )
        }
        if (localMusicFolderUri.isNotBlank()) {
            val useAllAudioFoldersTitle = stringResource(R.string.use_all_audio_folders)
            row(useAllAudioFoldersTitle, "folder") {
                SettingsRow(
                    icon = SfIcons.LibraryMusic,
                    title = useAllAudioFoldersTitle,
                    subtitle = stringResource(R.string.use_all_audio_folders_subtitle),
                    onClick = { AppSettings.setLocalMusicFolderUri("") },
                )
            }
        }
        val filterNonMusicAudioTitle = stringResource(R.string.filter_non_music_audio)
        row(filterNonMusicAudioTitle, "podcast", "recording") {
            SettingsRow(
                icon = SfIcons.FilterAlt,
                title = filterNonMusicAudioTitle,
                subtitle = stringResource(R.string.filter_non_music_audio_subtitle),
                trailing = {
                    IosSwitch(
                        checked = filterNonMusicAudio,
                        onCheckedChange = AppSettings::setFilterNonMusicAudio,
                    )
                },
                onClick = { AppSettings.setFilterNonMusicAudio(!filterNonMusicAudio) },
            )
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.storage)) {
        val showCacheFolderTitle = stringResource(R.string.show_cache_folder)
        row(showCacheFolderTitle, "cache", "cached songs", "library", "folder") {
            SettingsRow(
                icon = SfIcons.Cached,
                title = showCacheFolderTitle,
                subtitle = stringResource(R.string.show_cache_folder_subtitle),
                trailing = {
                    IosSwitch(
                        checked = showCacheFolder,
                        onCheckedChange = AppSettings::setShowCacheFolder,
                    )
                },
                onClick = { AppSettings.setShowCacheFolder(!showCacheFolder) },
            )
        }
        val songCacheLimitTitle = stringResource(R.string.song_cache_limit)
        row(songCacheLimitTitle, "cache", "space", "unlimited") {
            SliderRow(
                icon = SfIcons.Storage,
                title = songCacheLimitTitle,
                subtitle = when {
                    cacheUnlimited -> stringResource(R.string.song_cache_unlimited_subtitle)
                    cacheLimitMb > CACHE_WARNING_MB ->
                        stringResource(R.string.song_cache_large_subtitle, cacheLimitLabel)
                    else -> stringResource(R.string.song_cache_limit_subtitle)
                },
                value = cacheLimitLabel,
                sliderValue = cacheLimitMb.toFloat(),
                onSliderValue = { AppSettings.setAudioCacheLimitBytes(it.roundToInt().toLong() * 1024 * 1024) },
                valueRange = (AppSettings.DEFAULT_CACHE_LIMIT_BYTES / (1024 * 1024)).toFloat()..
                    CACHE_UNLIMITED_STOP_MB.toFloat(),
                steps = 19,
            )
        }
        val clearSongCacheTitle = stringResource(R.string.clear_song_cache)
        row(clearSongCacheTitle, "cache", "free space") {
            SettingsRow(
                icon = SfIcons.DeleteSweep,
                title = clearSongCacheTitle,
                subtitle = stringResource(R.string.clear_song_cache_subtitle),
                onClick = onRequestClearSongCache,
            )
        }
        val clearImageCacheTitle = stringResource(R.string.clear_image_cache)
        row(clearImageCacheTitle, "cache", "artwork", "free space") {
            SettingsRow(
                icon = SfIcons.DeleteSweep,
                title = clearImageCacheTitle,
                subtitle = stringResource(R.string.clear_image_cache_subtitle),
                onClick = {
                    val loader = SingletonImageLoader.get(context)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                    Toast.makeText(context, context.getString(R.string.image_cache_cleared), Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

@Composable
private fun AccentHuePicker(initial: Color, onChange: (Color) -> Unit) {
    var hue by remember(initial) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(initial.toArgb(), hsv)
        mutableFloatStateOf(hsv[0])
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.hsl(hue, 0.72f, 0.52f)),
        )
        Slider(
            value = hue,
            onValueChange = { hue = it },
            onValueChangeFinished = { onChange(Color.hsl(hue, 0.72f, 0.52f)) },
            valueRange = 0f..360f,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(),
        )
    }
}

@Composable
private fun IconTile(
    option: AppIcon,
    selected: Boolean,
    open: Boolean,
    onClick: () -> Unit,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        modifier = Modifier
            .width(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val context = LocalContext.current
        val density = LocalDensity.current
        val res = option.previewRes ?: option.iconRes
        val bitmap = remember(res, density) {
            val drawable = ContextCompat.getDrawable(context, res) ?: return@remember null
            val px = with(density) { 68.dp.roundToPx() }
            val image = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(image)
            drawable.setBounds(0, 0, px, px)
            drawable.draw(canvas)
            image.asImageBitmap()
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(68.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .border(2.dp, border, RoundedCornerShape(22.dp)),
            )
        }
        Text(
            text = stringResource(option.labelRes),
            textAlign = TextAlign.Center,
            maxLines = 2,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
