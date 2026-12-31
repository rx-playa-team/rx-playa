package com.rentalx.playa.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentalx.playa.R
import com.rentalx.playa.data.AppUpdateChecker
import com.rentalx.playa.data.net.RootZapret
import com.rentalx.playa.data.net.VlessStore
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.stats.Backup
import com.rentalx.playa.net.Vless
import com.rentalx.playa.ui.components.ChannelChangeDialog
import com.rentalx.playa.ui.components.GlassCapabilities
import com.rentalx.playa.ui.components.GlassQualityMode
import com.rentalx.playa.ui.components.IosSwitch
import com.rentalx.playa.ui.components.languageDisplayNameRes
import com.rentalx.playa.ui.icons.SfIcons
import com.rentalx.playa.ui.performance.resolvePerformanceRefreshRate
import com.rentalx.playa.ui.performance.supportedPerformanceRefreshRates
import kotlinx.coroutines.launch
import java.util.Locale

/** Category 5: Refresh rate, Glass Engine tier, Reduce Motion/Blur, Alignment, VLESS & Zapret. */
@Composable
internal fun PerformanceAndNetworkSection(
    search: SettingsSearch,
    onRequestHighPerformance: () -> Unit,
) {
    val context = LocalContext.current
    val highPerformanceMode by AppSettings.highPerformanceMode.collectAsStateWithLifecycle()
    val performanceRefreshRate by AppSettings.performanceRefreshRate.collectAsStateWithLifecycle()
    val glassEnabled by AppSettings.liquidGlassEnabled.collectAsStateWithLifecycle()
    val glassQuality by AppSettings.glassQualityMode.collectAsStateWithLifecycle()
    val detectedTier by GlassCapabilities.detectedTier.collectAsStateWithLifecycle()
    val glassAssessment by GlassCapabilities.assessment.collectAsStateWithLifecycle()
    val guardReason by GlassCapabilities.runtimeGuardReason.collectAsStateWithLifecycle()
    val gpuRenderer by GlassCapabilities.gpuRenderer.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val smartVersionAlignment by AppSettings.smartVersionAlignment.collectAsStateWithLifecycle()

    val currentDisplay = LocalView.current.display
    val supportedRefreshRates = remember(currentDisplay) { currentDisplay.supportedPerformanceRefreshRates() }
    val selectedPerformanceRefreshRate = remember(currentDisplay, performanceRefreshRate) {
        currentDisplay.resolvePerformanceRefreshRate(performanceRefreshRate)
    }
    LaunchedEffect(selectedPerformanceRefreshRate, performanceRefreshRate) {
        if (selectedPerformanceRefreshRate != performanceRefreshRate) {
            AppSettings.setPerformanceRefreshRate(selectedPerformanceRefreshRate)
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.performance)) {
        val highPerformanceModeTitle = stringResource(R.string.high_performance_mode)
        row(highPerformanceModeTitle, "frame rate", "refresh rate", "hz", "battery", "smooth") {
            SettingsRow(
                icon = SfIcons.Performance,
                title = highPerformanceModeTitle,
                subtitle = if (highPerformanceMode) {
                    stringResource(R.string.high_performance_active, selectedPerformanceRefreshRate)
                } else {
                    stringResource(R.string.high_performance_subtitle)
                },
                trailing = {
                    IosSwitch(
                        checked = highPerformanceMode,
                        onCheckedChange = { enabled ->
                            if (enabled) onRequestHighPerformance() else AppSettings.setHighPerformanceMode(false)
                        },
                    )
                },
                onClick = {
                    if (highPerformanceMode) AppSettings.setHighPerformanceMode(false) else onRequestHighPerformance()
                },
            )
        }
        if (highPerformanceMode) {
            val refreshRateTitle = stringResource(R.string.refresh_rate)
            row(refreshRateTitle, "hz", "frame rate") {
                SettingsRow(icon = SfIcons.FrameRate, title = refreshRateTitle)
                SegmentedControl(
                    options = supportedRefreshRates.map { "$it Hz" },
                    selectedIndex = supportedRefreshRates.indexOf(selectedPerformanceRefreshRate),
                    onSelect = { AppSettings.setPerformanceRefreshRate(supportedRefreshRates[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
        }
        val glassQualityTitle = stringResource(R.string.glass_quality_title)
        val gpuLabel = gpuRenderer ?: stringResource(R.string.glass_gpu_unknown)
        val detailLabel = "${glassAssessment.score}/100 · $gpuLabel"
        val activeTier = GlassCapabilities.resolveTier(
            mode = glassQuality,
            glassEnabled = glassEnabled,
            reduceDynamicBlur = reduceDynamicBlur,
            hardwareTier = detectedTier,
            guardReason = guardReason,
        )
        val baseSubtitle = when (activeTier) {
            com.rentalx.playa.ui.components.GlassTier.FULL -> stringResource(R.string.glass_quality_tier_full, detailLabel)
            com.rentalx.playa.ui.components.GlassTier.LITE -> stringResource(R.string.glass_quality_tier_lite, detailLabel)
            com.rentalx.playa.ui.components.GlassTier.FALLBACK -> stringResource(R.string.glass_quality_tier_fallback, detailLabel)
        }
        val guardSuffix = if (glassQuality == GlassQualityMode.AUTO && glassEnabled && !reduceDynamicBlur) {
            when (guardReason) {
                com.rentalx.playa.ui.components.RuntimeGuardReason.POWER_SAVE ->
                    " · ${stringResource(R.string.glass_guard_power_save)}"
                com.rentalx.playa.ui.components.RuntimeGuardReason.THERMAL ->
                    " · ${stringResource(R.string.glass_guard_thermal)}"
                com.rentalx.playa.ui.components.RuntimeGuardReason.JANK ->
                    " · ${stringResource(R.string.glass_guard_jank)}"
                com.rentalx.playa.ui.components.RuntimeGuardReason.NONE -> ""
            }
        } else {
            ""
        }
        val tierSubtitle = baseSubtitle + guardSuffix
        row(glassQualityTitle, "glass", "gpu", "budget", "lite", "blur", "fps") {
            SettingsRow(
                icon = SfIcons.BlurOn,
                title = glassQualityTitle,
                subtitle = tierSubtitle,
            )
            val modes = GlassQualityMode.entries
            SegmentedControl(
                options = listOf(
                    stringResource(R.string.glass_quality_auto),
                    stringResource(R.string.glass_quality_full),
                    stringResource(R.string.glass_quality_lite),
                    stringResource(R.string.glass_quality_off),
                ),
                selectedIndex = modes.indexOf(glassQuality).coerceAtLeast(0),
                enabled = !reduceDynamicBlur,
                onSelect = {
                    val chosen = modes[it]
                    AppSettings.setGlassQualityMode(chosen)
                    if (chosen != GlassQualityMode.OFF && !glassEnabled) {
                        AppSettings.setLiquidGlassEnabled(true)
                    }
                },
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
            )
        }
        val reduceDynamicBlurTitle = stringResource(R.string.reduce_dynamic_blur)
        row(reduceDynamicBlurTitle, "blur", "performance", "fps") {
            SettingsRow(
                icon = SfIcons.BlurOff,
                title = reduceDynamicBlurTitle,
                subtitle = stringResource(R.string.reduce_dynamic_blur_subtitle),
                trailing = {
                    IosSwitch(
                        checked = reduceDynamicBlur,
                        onCheckedChange = AppSettings::setReduceDynamicBlur,
                    )
                },
                onClick = { AppSettings.setReduceDynamicBlur(!reduceDynamicBlur) },
            )
        }
        val reduceAnimationTitle = stringResource(R.string.reduce_animation)
        row(reduceAnimationTitle, "motion", "animation", "fps") {
            SettingsRow(
                icon = SfIcons.MotionPhotosOff,
                title = reduceAnimationTitle,
                subtitle = stringResource(R.string.reduce_animation_subtitle),
                trailing = {
                    IosSwitch(
                        checked = reduceAnimation,
                        onCheckedChange = AppSettings::setReduceAnimation,
                    )
                },
                onClick = { AppSettings.setReduceAnimation(!reduceAnimation) },
            )
        }
        val smartAlignmentTitle = stringResource(R.string.smart_version_alignment)
        row(smartAlignmentTitle, "alignment", "sync", "waveform", "video", "audio", "skit", "intro") {
            SettingsRow(
                icon = SfIcons.GraphicEq,
                title = smartAlignmentTitle,
                subtitle = stringResource(R.string.smart_version_alignment_subtitle),
                trailing = {
                    IosSwitch(
                        checked = smartVersionAlignment,
                        onCheckedChange = AppSettings::setSmartVersionAlignment,
                    )
                },
                onClick = { AppSettings.setSmartVersionAlignment(!smartVersionAlignment) },
            )
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.advanced_options)) {
        val vlessTitle = stringResource(R.string.vless_title)
        row(vlessTitle, "vless", "proxy", "vpn", "key", "youtube") {
            val vlessLink by VlessStore.link.collectAsStateWithLifecycle()
            val vlessEnabled by VlessStore.enabled.collectAsStateWithLifecycle()
            val probeScope = rememberCoroutineScope()
            var showVlessDialog by remember { mutableStateOf(false) }
            var vlessProbe by remember { mutableStateOf<String?>(null) }
            var vlessDraft by remember { mutableStateOf("") }
            var vlessError by remember { mutableStateOf<String?>(null) }
            val vlessLabel = remember(vlessLink) { Vless.parse(vlessLink).getOrNull()?.label }
            val vlessSubtitle = when {
                vlessLabel == null -> stringResource(R.string.vless_subtitle)
                vlessEnabled -> stringResource(R.string.vless_state_on, vlessLabel)
                else -> stringResource(R.string.vless_state_saved, vlessLabel)
            }
            SettingsRow(
                icon = SfIcons.Dns,
                title = vlessTitle,
                subtitle = vlessSubtitle,
                trailing = {
                    IosSwitch(
                        checked = vlessEnabled,
                        onCheckedChange = { wanted ->
                            if (wanted && vlessLabel == null) {
                                vlessDraft = ""
                                vlessError = null
                                showVlessDialog = true
                            } else {
                                VlessStore.setEnabled(wanted)
                            }
                        },
                    )
                },
                onClick = {
                    vlessDraft = ""
                    vlessError = null
                    showVlessDialog = true
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = ROW_INSET, end = ROW_INSET, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = {
                        vlessDraft = ""
                        vlessError = null
                        showVlessDialog = true
                    },
                ) { Text(stringResource(R.string.vless_add)) }
                if (vlessLabel != null) {
                    TextButton(
                        onClick = {
                            vlessDraft = ""
                            vlessError = null
                            probeScope.launch {
                                vlessProbe = "…"
                                vlessProbe = VlessStore.testConnection().fold(
                                    onSuccess = { millis -> context.getString(R.string.vless_probe_ok, millis) },
                                    onFailure = {
                                        context.getString(
                                            R.string.vless_probe_error,
                                            it.message ?: it::class.simpleName.orEmpty(),
                                        )
                                    },
                                )
                            }
                        },
                    ) { Text(stringResource(R.string.vless_test)) }
                    TextButton(onClick = { VlessStore.clear() }) { Text(stringResource(R.string.vless_clear)) }
                }
            }
            AnimatedVisibility(
                visible = vlessProbe != null,
                enter = fadeIn(tween(if (reduceAnimation) 0 else 160)) +
                    expandVertically(tween(if (reduceAnimation) 0 else 160)),
                exit = fadeOut(tween(if (reduceAnimation) 0 else 120)) +
                    shrinkVertically(tween(if (reduceAnimation) 0 else 120)),
            ) {
                Text(
                    text = vlessProbe.orEmpty(),
                    modifier = Modifier
                        .padding(start = ROW_INSET, end = ROW_INSET, bottom = 12.dp)
                        .animateContentSize(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showVlessDialog) {
                AlertDialog(
                    onDismissRequest = { showVlessDialog = false },
                    title = { Text(stringResource(R.string.vless_title)) },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = vlessDraft,
                                onValueChange = { vlessDraft = it; vlessError = null },
                                singleLine = false,
                                minLines = 3,
                                placeholder = { Text("vless://uuid@host:443?security=tls&type=tcp&sni=host#name") },
                            )
                            vlessError?.let { message ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            VlessStore.save(vlessDraft).fold(
                                onSuccess = { showVlessDialog = false },
                                onFailure = { vlessError = it.message },
                            )
                        }) { Text(stringResource(R.string.vless_save)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showVlessDialog = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
        }
        val zapretTitle = stringResource(R.string.zapret_title)
        row(zapretTitle, "zapret", "root", "dpi", "nfqws", "magisk", "youtube") {
            val zapretScope = rememberCoroutineScope()
            val zapretPath by AppSettings.zapretPath.collectAsStateWithLifecycle()
            val zapretStrategyKey by AppSettings.zapretStrategy.collectAsStateWithLifecycle()
            val savedArgs by AppSettings.zapretArgs.collectAsStateWithLifecycle()
            val zapretAutoStart by AppSettings.zapretAutoStart.collectAsStateWithLifecycle()
            var zapretStatus by remember { mutableStateOf<String?>(null) }
            var zapretRunning by remember { mutableStateOf(false) }
            var zapretBusy by remember { mutableStateOf(false) }
            var zapretLog by remember { mutableStateOf<String?>(null) }
            var showArgs by remember { mutableStateOf(false) }
            var argsDraft by remember { mutableStateOf(savedArgs) }
            val strategy = RootZapret.Strategy.of(zapretStrategyKey)
            val hostFile = remember { RootZapret.hostFile(context) }
            val logFile = remember { RootZapret.logFile(context) }

            val binaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                zapretScope.launch {
                    zapretBusy = true
                    zapretStatus = RootZapret.importBinary(context, uri)
                    zapretBusy = false
                }
            }

            SettingsRow(
                icon = SfIcons.Dns,
                title = zapretTitle,
                subtitle = zapretStatus ?: stringResource(R.string.zapret_not_checked),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = ROW_INSET, end = ROW_INSET, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    enabled = !zapretBusy,
                    onClick = {
                        zapretScope.launch {
                            zapretBusy = true
                            val status = RootZapret.probe(context, zapretPath)
                            zapretStatus = status.message
                            zapretRunning = status.running
                            zapretBusy = false
                        }
                    },
                ) { Text(stringResource(R.string.zapret_check)) }
                TextButton(
                    enabled = !zapretBusy,
                    onClick = {
                        zapretScope.launch {
                            zapretBusy = true
                            if (zapretRunning) {
                                zapretStatus = RootZapret.stop(context)
                                zapretRunning = false
                            } else {
                                zapretStatus = RootZapret.start(
                                    context = context,
                                    userPath = zapretPath,
                                    strategy = strategy,
                                    customArgs = savedArgs,
                                    hostFile = hostFile,
                                    logFile = logFile,
                                )
                                zapretRunning = RootZapret.probe(context, zapretPath).running
                            }
                            zapretBusy = false
                        }
                    },
                ) { Text(stringResource(if (zapretRunning) R.string.zapret_stop else R.string.zapret_start)) }
                TextButton(
                    enabled = !zapretBusy,
                    onClick = {
                        val next = when (strategy) {
                            RootZapret.Strategy.FAKE_SPLIT -> RootZapret.Strategy.FAKE_TTL
                            RootZapret.Strategy.FAKE_TTL -> RootZapret.Strategy.SPLIT_ONLY
                            RootZapret.Strategy.SPLIT_ONLY -> RootZapret.Strategy.CUSTOM
                            RootZapret.Strategy.CUSTOM -> RootZapret.Strategy.FAKE_SPLIT
                        }
                        AppSettings.setZapretStrategy(next.key)
                    },
                ) { Text(strategy.display) }
                TextButton(onClick = { argsDraft = savedArgs; showArgs = true }) {
                    Text(stringResource(R.string.zapret_arguments))
                }
                TextButton(
                    onClick = {
                        zapretScope.launch {
                            val diagnosis = RootZapret.diagnose(context, zapretPath)
                            zapretLog = diagnosis.environment + "\n\n" + diagnosis.log
                        }
                    },
                ) { Text(stringResource(R.string.zapret_log)) }
                TextButton(onClick = { binaryPicker.launch("*/*") }) {
                    Text(stringResource(R.string.zapret_import))
                }
            }
            SettingsSubRow(
                title = stringResource(R.string.zapret_autostart),
                checked = zapretAutoStart,
                onCheckedChange = AppSettings::setZapretAutoStart,
                divided = false,
            )
            if (showArgs) {
                AlertDialog(
                    onDismissRequest = { showArgs = false },
                    title = { Text(stringResource(R.string.zapret_arguments)) },
                    text = {
                        OutlinedTextField(
                            value = argsDraft,
                            onValueChange = { argsDraft = it },
                            singleLine = false,
                            placeholder = { Text("--dpi-desync=fake,split2 --dpi-desync-ttl=3") },
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            AppSettings.setZapretArgs(argsDraft.trim())
                            AppSettings.setZapretStrategy(RootZapret.Strategy.CUSTOM.key)
                            showArgs = false
                        }) { Text(stringResource(R.string.zapret_save)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showArgs = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }
            zapretLog?.let { text ->
                AlertDialog(
                    onDismissRequest = { zapretLog = null },
                    title = { Text(stringResource(R.string.zapret_log)) },
                    text = {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { zapretLog = null }) { Text(stringResource(R.string.close)) }
                    },
                )
            }
        }
    }
}

/** Category 6: Language, Backup/Restore, Updates, Player Chrome, Nerd Stats & Version Info. */
@Composable
internal fun SystemAndAboutSection(
    search: SettingsSearch,
    version: String,
    exportStatus: String?,
    importStatus: String?,
    onAppLanguage: () -> Unit,
    onExportBackup: () -> Unit,
    onExportFullBackup: () -> Unit,
    onRequestImportBackup: () -> Unit,
) {
    val context = LocalContext.current
    val betaUpdates by AppSettings.betaUpdates.collectAsStateWithLifecycle()
    val stopOnTaskRemoved by AppSettings.stopOnTaskRemoved.collectAsStateWithLifecycle()
    val hideVolumeBar by AppSettings.hideVolumeBar.collectAsStateWithLifecycle()
    val listenTogetherButton by AppSettings.showListenTogetherButton.collectAsStateWithLifecycle()
    val hideStatusBarInPlayer by AppSettings.hideStatusBarInPlayer.collectAsStateWithLifecycle()
    val showQueueHistory by AppSettings.showQueueHistory.collectAsStateWithLifecycle()
    val hideSongStatus by AppSettings.hideSongStatus.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val updateScope = rememberCoroutineScope()
    var channelSwitch by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun switchChannel(toBeta: Boolean) {
        updateScope.launch {
            val target = runCatching { AppUpdateChecker.newestVersion(beta = toBeta) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull()
            if (target == null) {
                AppSettings.setBetaUpdates(toBeta)
                runCatching { AppUpdateChecker.check(context, force = true, beta = toBeta) }
            } else {
                channelSwitch = toBeta to target
            }
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.settings_cat_system)) {
        val appLanguageTitle = stringResource(R.string.app_language)
        row(appLanguageTitle, "locale", "translate", "language") {
            val selectedLanguage = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
                ?: Locale.getDefault().toLanguageTag()
            SettingsRow(
                icon = SfIcons.Language,
                title = appLanguageTitle,
                subtitle = stringResource(languageDisplayNameRes(selectedLanguage)),
                onClick = onAppLanguage,
            )
        }
        val exportDataTitle = stringResource(R.string.export_data)
        row(exportDataTitle, "backup", "export") {
            SettingsRow(
                icon = SfIcons.FileUpload,
                title = exportDataTitle,
                subtitle = exportStatus ?: stringResource(R.string.export_data_subtitle),
                onClick = onExportBackup,
            )
        }
        val fullExportTitle = stringResource(R.string.full_export_data)
        row(fullExportTitle, "backup", "export", "accounts", "full") {
            SettingsRow(
                icon = SfIcons.FileUpload,
                title = fullExportTitle,
                subtitle = stringResource(R.string.full_export_data_subtitle),
                onClick = onExportFullBackup,
            )
        }
        val importDataTitle = stringResource(R.string.import_data)
        row(importDataTitle, "backup", "restore", "import") {
            SettingsRow(
                icon = SfIcons.FileDownload,
                title = importDataTitle,
                subtitle = importStatus ?: stringResource(R.string.import_data_subtitle),
                onClick = onRequestImportBackup,
            )
        }
        val channelTitle = stringResource(
            if (betaUpdates) R.string.update_channel_beta else R.string.update_channel_stable,
        )
        row(channelTitle, "channel", "update", "version") {
            SettingsRow(
                icon = SfIcons.LocalOffer,
                title = channelTitle,
                subtitle = stringResource(R.string.update_channel_version, version),
                // Tapping the channel row asks GitHub right now: until this,
                // the only checks were the throttled launch one and the switch,
                // so a stamped check could not be forced by hand.
                onClick = {
                    updateScope.launch {
                        runCatching { AppUpdateChecker.check(context, force = true) }
                    }
                },
            )
        }
        val betaUpdatesTitle = stringResource(R.string.beta_updates)
        row(betaUpdatesTitle, "beta", "updates", "test") {
            SettingsRow(
                icon = SfIcons.Download,
                title = betaUpdatesTitle,
                subtitle = stringResource(R.string.beta_updates_subtitle),
                trailing = { IosSwitch(checked = betaUpdates, onCheckedChange = ::switchChannel) },
                onClick = { switchChannel(!betaUpdates) },
            )
        }
        channelSwitch?.let { (toBeta, target) ->
            ChannelChangeDialog(
                currentVersion = version,
                targetVersion = target,
                toBeta = toBeta,
                onConfirm = {
                    channelSwitch = null
                    AppSettings.setBetaUpdates(toBeta)
                    updateScope.launch {
                        runCatching { AppUpdateChecker.check(context, force = true, beta = toBeta) }
                    }
                },
                onDismiss = { channelSwitch = null },
            )
        }
        val stopMusicOnCloseTitle = stringResource(R.string.stop_music_on_close)
        row(stopMusicOnCloseTitle, "notification", "background") {
            SettingsRow(
                icon = SfIcons.MusicOff,
                title = stopMusicOnCloseTitle,
                subtitle = stringResource(R.string.stop_music_on_close_subtitle),
                trailing = {
                    IosSwitch(checked = stopOnTaskRemoved, onCheckedChange = AppSettings::setStopOnTaskRemoved)
                },
                onClick = { AppSettings.setStopOnTaskRemoved(!stopOnTaskRemoved) },
            )
        }
        val hideVolumeBarTitle = stringResource(R.string.hide_volume_bar)
        row(hideVolumeBarTitle, "volume", "player") {
            SettingsRow(
                icon = SfIcons.VolumeOff,
                title = hideVolumeBarTitle,
                subtitle = stringResource(R.string.hide_volume_bar_subtitle),
                trailing = { IosSwitch(checked = hideVolumeBar, onCheckedChange = AppSettings::setHideVolumeBar) },
                onClick = { AppSettings.setHideVolumeBar(!hideVolumeBar) },
            )
        }
        val listenTogetherButtonTitle = stringResource(R.string.show_listen_together_button)
        row(listenTogetherButtonTitle, "party", "jam", "output", "headphones", "player") {
            SettingsRow(
                icon = SfIcons.Groups,
                title = listenTogetherButtonTitle,
                subtitle = stringResource(R.string.show_listen_together_button_subtitle),
                trailing = {
                    IosSwitch(checked = listenTogetherButton, onCheckedChange = AppSettings::setShowListenTogetherButton)
                },
                onClick = { AppSettings.setShowListenTogetherButton(!listenTogetherButton) },
            )
        }
        val hideStatusBarTitle = stringResource(R.string.hide_status_bar_in_player)
        row(hideStatusBarTitle, "status bar", "immersive", "fullscreen", "player") {
            SettingsRow(
                icon = SfIcons.WebAssetOff,
                title = hideStatusBarTitle,
                subtitle = stringResource(R.string.hide_status_bar_in_player_subtitle),
                trailing = {
                    IosSwitch(
                        checked = hideStatusBarInPlayer,
                        onCheckedChange = AppSettings::setHideStatusBarInPlayer,
                    )
                },
                onClick = { AppSettings.setHideStatusBarInPlayer(!hideStatusBarInPlayer) },
            )
        }
        val showQueueHistoryTitle = stringResource(R.string.show_queue_history)
        row(showQueueHistoryTitle, "player", "queue", "history", "previously played") {
            SettingsRow(
                icon = SfIcons.History,
                title = showQueueHistoryTitle,
                subtitle = stringResource(R.string.show_queue_history_subtitle),
                trailing = {
                    IosSwitch(checked = showQueueHistory, onCheckedChange = AppSettings::setShowQueueHistory)
                },
                onClick = { AppSettings.setShowQueueHistory(!showQueueHistory) },
            )
        }
        val hideSongStatusTitle = stringResource(R.string.hide_song_status)
        row(hideSongStatusTitle, "player", "playing from", "played by") {
            SettingsRow(
                icon = SfIcons.VisibilityOff,
                title = hideSongStatusTitle,
                subtitle = stringResource(R.string.hide_song_status_subtitle),
                trailing = {
                    IosSwitch(checked = hideSongStatus, onCheckedChange = AppSettings::setHideSongStatus)
                },
                onClick = { AppSettings.setHideSongStatus(!hideSongStatus) },
            )
        }
        val showNerdStatsTitle = stringResource(R.string.show_nerd_stats)
        row(showNerdStatsTitle, "debug", "bitrate", "codec") {
            SettingsRow(
                icon = SfIcons.BarChart,
                title = showNerdStatsTitle,
                subtitle = stringResource(R.string.show_nerd_stats_subtitle),
                trailing = { IosSwitch(checked = nerdStats, onCheckedChange = AppSettings::setShowNerdStats) },
                onClick = { AppSettings.setShowNerdStats(!nerdStats) },
            )
        }
    }
}
