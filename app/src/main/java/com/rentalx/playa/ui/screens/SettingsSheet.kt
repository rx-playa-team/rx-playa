package com.rentalx.playa.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentalx.playa.R
import com.rentalx.playa.data.model.Account
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.settings.BitPerfectMode
import com.rentalx.playa.data.stats.Backup
import com.rentalx.playa.download.DownloadFolder
import com.rentalx.playa.download.Downloads
import com.rentalx.playa.playback.AudioCache
import com.rentalx.playa.ui.components.MessageState
import com.rentalx.playa.ui.components.SearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modular, lazy-rendered Settings coordinator built around six focused sections
 * and a cross-category instant search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onAccountScrobbling: () -> Unit,
    /** Opens the local (guest) profile editor, when one is in use. */
    onEditGuestProfile: () -> Unit = {},
    /** Whether the listener is on a local profile rather than a YouTube account. */
    guestProfile: Boolean = false,
    onEqualizer: () -> Unit,
    onOpenReplay: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onAppLanguage: () -> Unit,
    onEditSignatureApi: () -> Unit,
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    onConfirmFixedVolume: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    section: SettingsCategory? = null,
    onOpenSection: (SettingsCategory) -> Unit = {},
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var confirmImport by remember { mutableStateOf(false) }
    var confirmFullExport by remember { mutableStateOf(false) }
    var exportFull by remember { mutableStateOf(false) }
    var confirmClearSongCache by remember { mutableStateOf(false) }
    var downloadFolderStatus by remember { mutableStateOf<String?>(null) }
    var downloadFolderUsedBytes by remember { mutableStateOf<Long?>(null) }
    var showPerformanceWarning by remember { mutableStateOf(false) }
    var showPerformanceConfirmation by remember { mutableStateOf(false) }

    val downloadTreeUri by AppSettings.downloadTreeUri.collectAsStateWithLifecycle()
    val savedDownloads by Downloads.saved.collectAsStateWithLifecycle()

    LaunchedEffect(downloadTreeUri, savedDownloads.size) {
        downloadFolderUsedBytes = withContext(Dispatchers.IO) {
            DownloadFolder.usageBytes(context, DownloadFolder.current(context))
        }
    }

    val batterySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        showPerformanceConfirmation = true
    }
    val localMusicFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { folder ->
        if (folder == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                folder,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        AppSettings.setLocalMusicFolderUri(folder.toString())
    }
    val downloadFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { folder ->
        if (folder == null) return@rememberLauncherForActivityResult
        downloadFolderStatus = if (DownloadFolder.select(context, folder)) null
        else context.getString(R.string.download_folder_unwritable)
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { target ->
        if (target == null) {
            exportFull = false
            return@rememberLauncherForActivityResult
        }
        val full = exportFull
        exportFull = false
        scope.launch {
            exportStatus = Backup.exportTo(context, target, includeAccounts = full).fold(
                onSuccess = { months ->
                    context.getString(R.string.export_succeeded, context.countOfMonths(months))
                },
                onFailure = {
                    context.getString(R.string.export_failed, it.message ?: context.getString(R.string.unknown_error))
                },
            )
        }
    }
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { source ->
        if (source == null) return@rememberLauncherForActivityResult
        scope.launch {
            importStatus = Backup.importFrom(context, source).fold(
                onSuccess = {
                    context.getString(R.string.import_succeeded, context.countOfMonths(it.months), it.from)
                },
                onFailure = {
                    context.getString(R.string.import_failed, it.message ?: context.getString(R.string.unknown_error))
                },
            )
        }
    }

    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    val search = SettingsSearch(if (section == null) searchQuery else "", inPage = section != null)
    val searching = section == null && searchQuery.isNotBlank()
    fun shows(category: SettingsCategory) = section == category || searching

    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState(0, 0) }
    var isFirstSearchComposition by remember { mutableStateOf(true) }
    LaunchedEffect(searchQuery) {
        if (isFirstSearchComposition) {
            isFirstSearchComposition = false
        } else {
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
    ) {
        item(key = "settings_title") {
            SettingsPageTitle(stringResource(section?.title ?: R.string.settings))
        }

        if (section == null) {
            item(key = "settings_search") {
                SearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSubmit = {},
                    placeholder = stringResource(R.string.settings_search_hint),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
            if (!searching) {
                item(key = "settings_account_card") {
                    AccountCard(
                        signedIn = signedIn,
                        account = account,
                        onSignIn = onSignIn,
                        // A local profile is somebody's profile, not an invitation
                        // to sign in: tapping it opens the editor that names and
                        // pictures it. The Google sheet belonged to this card only
                        // because the card was never told a local profile existed.
                        onClick = if (!signedIn && guestProfile) onEditGuestProfile else onAccountScrobbling,
                        guest = guestProfile,
                    )
                }
                item(key = "settings_categories") {
                    SettingsCategoryList(onOpen = onOpenSection)
                }
            }
        }

        if (searching) {
            item(key = "search_results") {
                Column(Modifier.fillMaxWidth()) {
                    AccountAndServicesSection(
                        search = search,
                        signedIn = signedIn,
                        account = account,
                        onAccountScrobbling = onAccountScrobbling,
                        onSources = onSources,
                        onListenTogether = onListenTogether,
                        onOpenReplay = onOpenReplay,
                        onOpenChoice = onOpenChoice,
                    )
                    AudioAndWaveSection(
                        search = search,
                        onEqualizer = onEqualizer,
                        onOpenChoice = onOpenChoice,
                        onConfirmFixedVolume = onConfirmFixedVolume,
                    )
                    AppearanceAndGlassSection(
                        search = search,
                        windowWidth = windowWidth,
                        onOpenChoice = onOpenChoice,
                        onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                        onEditSignatureApi = onEditSignatureApi,
                        onLyricsSources = onLyricsSources,
                        onTranslationLanguage = onTranslationLanguage,
                    )
                    DownloadsAndLocalSection(
                        search = search,
                        downloadFolderStatus = downloadFolderStatus,
                        downloadFolderUsedBytes = downloadFolderUsedBytes,
                        onClearDownloadFolderStatus = { downloadFolderStatus = null },
                        downloadFolderPicker = downloadFolderPicker,
                        localMusicFolderPicker = localMusicFolderPicker,
                        onOpenChoice = onOpenChoice,
                        onRequestClearSongCache = { confirmClearSongCache = true },
                    )
                    PerformanceAndNetworkSection(
                        search = search,
                        onRequestHighPerformance = { showPerformanceWarning = true },
                    )
                    SystemAndAboutSection(
                        search = search,
                        version = version,
                        exportStatus = exportStatus,
                        importStatus = importStatus,
                        onAppLanguage = onAppLanguage,
                        onExportBackup = {
                            exportFull = false
                            exportPicker.launch(Backup.suggestedName())
                        },
                        onExportFullBackup = { confirmFullExport = true },
                        onRequestImportBackup = { confirmImport = true },
                    )
                    if (!search.anyMatch) {
                        MessageState(stringResource(R.string.settings_search_empty, searchQuery))
                    }
                }
            }
        } else {
            if (shows(SettingsCategory.ACCOUNT_SERVICES)) {
                item(key = "cat_account_services") {
                    AccountAndServicesSection(
                        search = search,
                        signedIn = signedIn,
                        account = account,
                        onAccountScrobbling = onAccountScrobbling,
                        onSources = onSources,
                        onListenTogether = onListenTogether,
                        onOpenReplay = onOpenReplay,
                        onOpenChoice = onOpenChoice,
                    )
                }
            }

            if (shows(SettingsCategory.AUDIO_WAVE)) {
                item(key = "cat_audio_wave") {
                    AudioAndWaveSection(
                        search = search,
                        onEqualizer = onEqualizer,
                        onOpenChoice = onOpenChoice,
                        onConfirmFixedVolume = onConfirmFixedVolume,
                    )
                }
            }

            if (shows(SettingsCategory.APPEARANCE_GLASS)) {
                item(key = "cat_appearance_glass") {
                    AppearanceAndGlassSection(
                        search = search,
                        windowWidth = windowWidth,
                        onOpenChoice = onOpenChoice,
                        onSpotifyCanvasAuth = onSpotifyCanvasAuth,
                        onEditSignatureApi = onEditSignatureApi,
                        onLyricsSources = onLyricsSources,
                        onTranslationLanguage = onTranslationLanguage,
                    )
                }
            }

            if (shows(SettingsCategory.DOWNLOADS_LOCAL)) {
                item(key = "cat_downloads_local") {
                    DownloadsAndLocalSection(
                        search = search,
                        downloadFolderStatus = downloadFolderStatus,
                        downloadFolderUsedBytes = downloadFolderUsedBytes,
                        onClearDownloadFolderStatus = { downloadFolderStatus = null },
                        downloadFolderPicker = downloadFolderPicker,
                        localMusicFolderPicker = localMusicFolderPicker,
                        onOpenChoice = onOpenChoice,
                        onRequestClearSongCache = { confirmClearSongCache = true },
                    )
                }
            }

            if (shows(SettingsCategory.PERFORMANCE_NETWORK)) {
                item(key = "cat_performance_network") {
                    PerformanceAndNetworkSection(
                        search = search,
                        onRequestHighPerformance = { showPerformanceWarning = true },
                    )
                }
            }

            if (shows(SettingsCategory.SYSTEM_ABOUT)) {
                item(key = "cat_system_about") {
                    SystemAndAboutSection(
                        search = search,
                        version = version,
                        exportStatus = exportStatus,
                        importStatus = importStatus,
                        onAppLanguage = onAppLanguage,
                        onExportBackup = {
                            exportFull = false
                            exportPicker.launch(Backup.suggestedName())
                        },
                        onExportFullBackup = { confirmFullExport = true },
                        onRequestImportBackup = { confirmImport = true },
                    )
                }
            }
        }

        if (section == null && searchQuery.isBlank()) {
            item(key = "settings_author") { AuthorCard() }
            item(key = "settings_colophon") {
                Text(
                    text = "RX Playa $version\nYouTube Music & Listen Together",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp, bottom = 12.dp),
                )
            }
        }
    }

    if (confirmClearSongCache) {
        AlertDialog(
            onDismissRequest = { confirmClearSongCache = false },
            title = { Text(stringResource(R.string.clear_song_cache_title)) },
            text = { Text(stringResource(R.string.clear_song_cache_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearSongCache = false
                    AudioCache.clear {
                        Toast.makeText(context, context.getString(R.string.song_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSongCache = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmFullExport) {
        AlertDialog(
            onDismissRequest = { confirmFullExport = false },
            title = { Text(stringResource(R.string.full_export_confirm_title)) },
            text = { Text(stringResource(R.string.full_export_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmFullExport = false
                    exportFull = true
                    exportPicker.launch(Backup.suggestedFullName())
                }) { Text(stringResource(R.string.full_export_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmFullExport = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text(stringResource(R.string.import_backup_title)) },
            text = { Text(stringResource(R.string.import_backup_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    importPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                }) { Text(stringResource(R.string.choose_file)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmImport = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (showPerformanceWarning) {
        AlertDialog(
            onDismissRequest = { showPerformanceWarning = false },
            title = { Text(stringResource(R.string.high_performance_before_enabling)) },
            text = { Text(stringResource(R.string.high_performance_battery_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceWarning = false
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }.takeIf {
                            it.resolveActivity(context.packageManager) != null
                        } ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        val settingsIntent = intent.takeIf {
                            it.resolveActivity(context.packageManager) != null
                        } ?: Intent(Settings.ACTION_SETTINGS)
                        batterySettingsLauncher.launch(settingsIntent)
                    },
                ) { Text(stringResource(R.string.open_battery_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceWarning = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (showPerformanceConfirmation) {
        AlertDialog(
            onDismissRequest = { showPerformanceConfirmation = false },
            title = { Text(stringResource(R.string.enable_high_performance_title)) },
            text = { Text(stringResource(R.string.enable_high_performance_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceConfirmation = false
                        AppSettings.setHighPerformanceMode(true)
                    },
                ) { Text(stringResource(R.string.enable)) }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceConfirmation = false }) { Text(stringResource(R.string.not_yet)) }
            },
        )
    }
}
