package com.rentalx.playa.ui.screens

import android.media.AudioFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rentalx.playa.R
import com.rentalx.playa.data.AiArtistBlocklist
import com.rentalx.playa.data.NerdStats
import com.rentalx.playa.data.listentogether.ListenTogether
import com.rentalx.playa.data.model.Account
import com.rentalx.playa.data.settings.AppSettings
import com.rentalx.playa.data.settings.BitPerfectMode
import com.rentalx.playa.data.settings.OutputPcmMode
import com.rentalx.playa.data.sources.DeviceCodecs
import com.rentalx.playa.playback.AudioOutputStatus
import com.rentalx.playa.playback.audio.bitperfect.BitPerfectOutput
import com.rentalx.playa.ui.components.IosSwitch
import com.rentalx.playa.ui.icons.SfIcons
import com.rentalx.playa.ui.player.SPEED_PRESETS
import com.rentalx.playa.ui.player.SPEED_PRESET_LABELS
import com.rentalx.playa.ui.player.formatSpeed as speedLabel
import kotlin.math.abs
import kotlin.math.roundToInt

/** Category 1: Account, Sources, Listen Together, Replay stats & streaming ceilings. */
@Composable
internal fun AccountAndServicesSection(
    search: SettingsSearch,
    signedIn: Boolean,
    account: Account?,
    onAccountScrobbling: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onOpenReplay: () -> Unit,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
) {
    val party by ListenTogether.state.collectAsStateWithLifecycle()
    val replayGenres by AppSettings.replayGenres.collectAsStateWithLifecycle()
    val directSourceStream by AppSettings.directSourceStream.collectAsStateWithLifecycle()

    SearchableSettingsGroup(search, header = stringResource(R.string.settings_cat_account)) {
        val accountTitle = stringResource(R.string.account_integrations)
        row(accountTitle, "scrobbling", "last.fm", "listenbrainz", "youtube") {
            SettingsRow(
                icon = SfIcons.Person,
                title = accountTitle,
                subtitle = account?.email?.takeIf { it.isNotBlank() }
                    ?: stringResource(if (signedIn) R.string.signed_in else R.string.not_signed_in),
                onClick = onAccountScrobbling,
            )
        }
        val listenTogetherTitle = stringResource(R.string.listen_together)
        row(listenTogetherTitle, "jam", "party", "sync", "friends") {
            SettingsRow(
                icon = SfIcons.Groups,
                title = listenTogetherTitle,
                subtitle = party.code?.let {
                    stringResource(R.string.listen_together_in_party, it)
                } ?: stringResource(R.string.listen_together_subtitle),
                badge = party.members.size.takeIf { party.inParty && it > 1 }?.toString(),
                onClick = onListenTogether,
            )
        }
        val sourceTitle = stringResource(R.string.source)
        val sourceSubtitle = stringResource(R.string.sources_subtitle)
        row(sourceTitle, sourceSubtitle, "addon", "lossless", "yandex", "vk") {
            SettingsRow(
                icon = SfIcons.Extension,
                title = sourceTitle,
                subtitle = sourceSubtitle,
                onClick = onSources,
            )
        }
        val directSourceTitle = stringResource(R.string.direct_source_stream)
        row(directSourceTitle, "addon", "direct", "prefetch", "read-ahead", divided = false) {
            SettingsSubRow(
                title = directSourceTitle,
                checked = directSourceStream && !party.inParty,
                onCheckedChange = AppSettings::setDirectSourceStream,
                subtitle = stringResource(R.string.direct_source_stream_in_party).takeIf { party.inParty },
                enabled = !party.inParty,
            )
        }
        val replayTitle = stringResource(R.string.replay)
        row(replayTitle, "stats", "history", "wrapped") {
            SettingsRow(
                icon = SfIcons.BarChart,
                title = replayTitle,
                subtitle = stringResource(R.string.replay_subtitle),
                onClick = onOpenReplay,
            )
        }
        val workOutGenresTitle = stringResource(R.string.work_out_genres)
        row(workOutGenresTitle, "genre", "replay") {
            SettingsRow(
                icon = SfIcons.LocalOffer,
                title = workOutGenresTitle,
                subtitle = stringResource(
                    if (replayGenres) R.string.replay_genres_enabled_subtitle
                    else R.string.replay_genres_disabled_subtitle,
                ),
                trailing = {
                    IosSwitch(
                        checked = replayGenres,
                        onCheckedChange = AppSettings::setReplayGenres,
                    )
                },
                onClick = { AppSettings.setReplayGenres(!replayGenres) },
            )
        }
    }
}

/** Category 2: Audio output precision, DAC, DSP/EQ/Speed, and RX Wave settings. */
@Composable
internal fun AudioAndWaveSection(
    search: SettingsSearch,
    onEqualizer: () -> Unit,
    onOpenChoice: (SettingsChoiceKind) -> Unit,
    onConfirmFixedVolume: () -> Unit,
) {
    val outputPcmMode by AppSettings.outputPcmMode.collectAsStateWithLifecycle()
    val preferUsbDac by AppSettings.preferUsbDac.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val bitPerfectStatus by BitPerfectOutput.status.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val dacVolume by BitPerfectOutput.hardwareVolume.collectAsStateWithLifecycle()
    val usbAllowFixedVolume by AppSettings.usbAllowFixedVolume.collectAsStateWithLifecycle()
    val convertForLimitedDac by AppSettings.convertForLimitedDac.collectAsStateWithLifecycle()
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val loudnessOffOnSpeaker by AppSettings.loudnessOffOnSpeaker.collectAsStateWithLifecycle()
    val crossfade by AppSettings.crossfadeSeconds.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val automixPerformance by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
    val skipSilence by AppSettings.skipSilence.collectAsStateWithLifecycle()
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val playbackSpeed by AppSettings.playbackSpeed.collectAsStateWithLifecycle()
    val pitchCorrection by AppSettings.pitchCorrection.collectAsStateWithLifecycle()
    val waveDedupCount by AppSettings.waveDedupCount.collectAsStateWithLifecycle()
    val waveRefillThreshold by AppSettings.waveRefillThreshold.collectAsStateWithLifecycle()
    val dontRepeatSuggestions by AppSettings.dontRepeatSuggestions.collectAsStateWithLifecycle()
    val aiArtistBlocklist by AiArtistBlocklist.names.collectAsStateWithLifecycle()
    var showAiArtistBlocklist by remember { mutableStateOf(false) }
    val swipeToPlayNext by AppSettings.swipeToPlayNext.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val playingFormat by NerdStats.current.collectAsStateWithLifecycle()
    val playingDolbyAtmos = playingFormat?.isDolbyAtmos == true
    val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
    val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val dolbyAtmosSupported = DeviceCodecs.playsDolbyAtmos

    SearchableSettingsGroup(
        search,
        header = stringResource(R.string.playback),
        footer = stringResource(R.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady },
    ) {
        val outputPrecisionTitle = stringResource(R.string.output_precision)
        row(outputPrecisionTitle, "pcm", "bit depth", "sample rate", "dac") {
            SettingsRow(
                icon = SfIcons.GraphicEq,
                title = outputPrecisionTitle,
                subtitle = buildString {
                    append(outputStatus.sink)
                    append(" · ")
                    append(outputStatus.deviceName)
                    (outputStatus.actualSampleRateHz ?: outputStatus.sampleRatesHz.firstOrNull())
                        ?.let { append(" · ${it / 1000.0} kHz") }
                    append(" · ")
                    append(AudioOutputStatus.encodingLabel(outputStatus))
                },
            )
            SegmentedControl(
                options = OutputPcmMode.entries.map(OutputPcmMode::label),
                selectedIndex = OutputPcmMode.entries.indexOf(outputPcmMode),
                onSelect = { AppSettings.setOutputPcmMode(OutputPcmMode.entries[it]) },
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
            )
        }
        val preferUsbDacTitle = stringResource(R.string.prefer_usb_dac)
        row(preferUsbDacTitle, "headphone", "output", divided = false) {
            SettingsSubRow(
                title = preferUsbDacTitle,
                checked = preferUsbDac,
                onCheckedChange = AppSettings::setPreferUsbDac,
                badge = stringResource(R.string.connected).takeIf { outputStatus.isUsb },
                divided = false,
            )
        }
        val bitPerfectTitle = stringResource(R.string.bit_perfect_output)
        row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
            SettingsRow(
                icon = SfIcons.Usb,
                title = bitPerfectTitle,
                subtitleContent = {
                    Column {
                        Text(
                            text = bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = bitPerfectMode.localizedLabel(),
                            modifier = Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                onClick = { onOpenChoice(SettingsChoiceKind.BIT_PERFECT) },
            )
        }
        val onWifiTitle = stringResource(R.string.on_wifi)
        row(onWifiTitle, "wi-fi", "streaming quality", stringResource(R.string.audio_quality)) {
            SettingsRow(
                icon = SfIcons.Wifi,
                title = onWifiTitle,
                badge = stringResource(R.string.in_use).takeIf { metered == false },
                value = wifiQuality.localizedLabel(),
                onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_WIFI) },
            )
        }
        val onMobileDataTitle = stringResource(R.string.on_mobile_data)
        row(onMobileDataTitle, "cellular", "streaming quality", stringResource(R.string.audio_quality)) {
            SettingsRow(
                icon = SfIcons.SignalCellularAlt,
                title = onMobileDataTitle,
                badge = stringResource(R.string.in_use).takeIf { metered == true },
                value = cellularQuality.localizedLabel(),
                onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_CELLULAR) },
            )
        }
        val dolbyAtmosTitle = stringResource(R.string.dolby_atmos)
        row(dolbyAtmosTitle, "surround", "e-ac-3") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    iconPainter = painterResource(R.drawable.ic_dolby_atmos),
                    title = dolbyAtmosTitle,
                    subtitle = stringResource(
                        if (dolbyAtmosSupported) R.string.dolby_atmos_subtitle
                        else R.string.dolby_atmos_unavailable,
                    ),
                    enabled = dolbyAtmosSupported,
                    trailing = {
                        IosSwitch(
                            checked = dolbyAtmos && dolbyAtmosSupported,
                            onCheckedChange = AppSettings::setDolbyAtmos,
                            enabled = dolbyAtmosSupported,
                        )
                    },
                    onClick = { AppSettings.setDolbyAtmos(!dolbyAtmos) },
                )
            }
        }
        dacVolume?.let { volume ->
            val dacVolumeTitle = stringResource(R.string.dac_volume)
            row(dacVolumeTitle, "volume", "usb", "dac", divided = false) {
                SliderRow(
                    icon = SfIcons.VolumeUp,
                    title = dacVolumeTitle,
                    subtitle = stringResource(R.string.dac_volume_subtitle),
                    value = "%.1f dB".format(volume.currentDb),
                    sliderValue = volume.currentDb.toFloat(),
                    onSliderValue = { BitPerfectOutput.setHardwareVolume(it.toDouble()) },
                    valueRange = volume.minDb.toFloat()..volume.maxDb.toFloat(),
                    steps = 0,
                )
            }
        }
        if (bitPerfectMode == BitPerfectMode.USB_DIRECT) {
            val fixedVolumeTitle = stringResource(R.string.usb_allow_fixed_volume)
            row(fixedVolumeTitle, "volume", "usb", "dac", divided = false) {
                SettingsSubRow(
                    title = fixedVolumeTitle,
                    subtitle = stringResource(R.string.usb_allow_fixed_volume_subtitle),
                    checked = usbAllowFixedVolume,
                    onCheckedChange = { on ->
                        if (on) onConfirmFixedVolume() else AppSettings.setUsbAllowFixedVolume(false)
                    },
                )
            }
        }
        if (bitPerfectMode != BitPerfectMode.OFF && bitPerfectMode.isSupported) {
            val convertTitle = stringResource(R.string.convert_for_limited_dac)
            row(convertTitle, "convert", "resample", "usb", "dac", "bitperfect", divided = false) {
                SettingsSubRow(
                    title = convertTitle,
                    subtitle = stringResource(R.string.convert_for_limited_dac_subtitle),
                    checked = convertForLimitedDac,
                    onCheckedChange = AppSettings::setConvertForLimitedDac,
                )
            }
        }
        val loudnessTitle = stringResource(R.string.loudness_normalization)
        row(loudnessTitle, "loudness", "volume", "normalize", "replaygain", "lufs") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.VolumeUp,
                    title = loudnessTitle,
                    subtitle = stringResource(R.string.loudness_normalization_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = loudnessNormalization,
                            onCheckedChange = AppSettings::setLoudnessNormalization,
                        )
                    },
                    onClick = { AppSettings.setLoudnessNormalization(!loudnessNormalization) },
                )
            }
        }
        if (loudnessNormalization) {
            val loudnessSpeakerTitle = stringResource(R.string.loudness_off_on_speaker)
            row(loudnessSpeakerTitle, "loudness", "speaker", "normalize", divided = false) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsSubRow(
                        title = loudnessSpeakerTitle,
                        checked = loudnessOffOnSpeaker,
                        onCheckedChange = AppSettings::setLoudnessOffOnSpeaker,
                        divided = false,
                    )
                }
            }
        }
        if (!smartFade) {
            val crossfadeTitle = stringResource(R.string.crossfade)
            row(crossfadeTitle, "fade", "gapless") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SliderRow(
                        icon = SfIcons.Waves,
                        title = crossfadeTitle,
                        subtitle = stringResource(R.string.crossfade_subtitle),
                        value = if (crossfade == 0) stringResource(R.string.off) else "${crossfade}s",
                        sliderValue = crossfade.toFloat(),
                        onSliderValue = { AppSettings.setCrossfadeSeconds(it.roundToInt()) },
                        valueRange = 0f..12f,
                        steps = 11,
                    )
                }
            }
        }
        val automixTitle = stringResource(R.string.automix)
        row(automixTitle, "crossfade", "smart fade", "mix") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.AutoAwesome,
                    title = automixTitle,
                    subtitle = stringResource(
                        if (smartFade) R.string.automix_enabled_subtitle
                        else R.string.automix_disabled_subtitle,
                    ),
                    trailing = {
                        IosSwitch(
                            checked = smartFade,
                            onCheckedChange = AppSettings::setSmartFadeEnabled,
                        )
                    },
                    onClick = { AppSettings.setSmartFadeEnabled(!smartFade) },
                )
            }
        }
        if (smartFade) {
            val automixPerformanceTitle = stringResource(R.string.automix_performance)
            row(automixPerformanceTitle, "cpu", "battery") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = automixPerformanceTitle,
                        subtitle = stringResource(R.string.automix_performance_subtitle),
                        value = automixPerformance.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUTOMIX_PERFORMANCE) },
                    )
                }
            }
        }
        val skipSilenceTitle = stringResource(R.string.skip_silence)
        row(skipSilenceTitle, "silence") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.VolumeOff,
                    title = skipSilenceTitle,
                    subtitle = stringResource(
                        if (outputStatus.actualEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            R.string.skip_silence_float_subtitle
                        } else {
                            R.string.skip_silence_subtitle
                        },
                    ),
                    trailing = {
                        IosSwitch(
                            checked = skipSilence,
                            onCheckedChange = AppSettings::setSkipSilence,
                        )
                    },
                    onClick = { AppSettings.setSkipSilence(!skipSilence) },
                )
            }
        }
        val spatialAudioTitle = stringResource(R.string.spatial_audio)
        row(spatialAudioTitle, "surround", "3d") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.SurroundSound,
                    title = spatialAudioTitle,
                    subtitle = stringResource(
                        if (playingDolbyAtmos) R.string.spatial_audio_atmos_subtitle
                        else R.string.spatial_audio_subtitle,
                    ),
                    trailing = {
                        IosSwitch(
                            checked = spatialAudio,
                            onCheckedChange = AppSettings::setSpatialAudio,
                        )
                    },
                    onClick = { AppSettings.setSpatialAudio(!spatialAudio) },
                )
            }
        }
        val equalizerTitle = stringResource(R.string.equalizer)
        row(equalizerTitle, "eq", "bass", "treble") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.Tune,
                    title = equalizerTitle,
                    subtitle = stringResource(R.string.equalizer_subtitle),
                    onClick = onEqualizer,
                )
            }
        }
        val playbackSpeedTitle = stringResource(R.string.playback_speed)
        row(playbackSpeedTitle, "speed", "tempo", "slowed", "sped up", "nightcore", "pitch") {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsRow(
                    icon = SfIcons.Performance,
                    title = playbackSpeedTitle,
                    subtitle = if (pitchCorrection) {
                        speedLabel(playbackSpeed)
                    } else {
                        "${speedLabel(playbackSpeed)} · ${stringResource(R.string.keep_pitch_off)}"
                    },
                )
                SegmentedControl(
                    options = SPEED_PRESET_LABELS,
                    selectedIndex = SPEED_PRESETS.indexOfFirst { abs(it - playbackSpeed) < 0.001f },
                    onSelect = { AppSettings.setPlaybackSpeed(SPEED_PRESETS[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
        }
        val keepPitchTitle = stringResource(R.string.keep_pitch)
        row(keepPitchTitle, "pitch", "key", "tone", "correction", divided = false) {
            BypassedByBitPerfect(bitPerfectReady) {
                SettingsSubRow(
                    title = keepPitchTitle,
                    checked = pitchCorrection,
                    onCheckedChange = AppSettings::setPitchCorrection,
                    subtitle = stringResource(R.string.keep_pitch_subtitle),
                    divided = false,
                )
            }
        }
    }

    SearchableSettingsGroup(search, header = "RX Wave") {
        val waveDedupTitle = stringResource(R.string.wave_dedup_title)
        val dedupOptions = AppSettings.WAVE_DEDUP_OPTIONS
        row(waveDedupTitle, "wave", "rx wave", "dedup", "repeat", "history", "memory") {
            SettingsRow(
                icon = SfIcons.Waves,
                title = waveDedupTitle,
                subtitle = stringResource(R.string.wave_dedup_subtitle),
                value = stringResource(R.string.wave_dedup_value, waveDedupCount),
            )
            SegmentedControl(
                options = dedupOptions.map { it.toString() },
                selectedIndex = dedupOptions.indexOf(waveDedupCount).coerceAtLeast(0),
                onSelect = { AppSettings.setWaveDedupCount(dedupOptions[it]) },
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
            )
        }
        val waveRefillTitle = stringResource(R.string.wave_refill_title)
        val refillOptions = AppSettings.WAVE_REFILL_OPTIONS
        row(waveRefillTitle, "wave", "rx wave", "refill", "queue", "autoplay") {
            SettingsRow(
                icon = SfIcons.PlaylistPlay,
                title = waveRefillTitle,
                subtitle = stringResource(R.string.wave_refill_subtitle),
                value = stringResource(R.string.wave_refill_value, waveRefillThreshold),
            )
            SegmentedControl(
                options = refillOptions.map { it.toString() },
                selectedIndex = refillOptions.indexOf(waveRefillThreshold).coerceAtLeast(0),
                onSelect = { AppSettings.setWaveRefillThreshold(refillOptions[it]) },
                modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
            )
        }
        val dontRepeatSongsTitle = stringResource(R.string.dont_repeat_songs)
        row(dontRepeatSongsTitle, "radio", "suggestions", "wave") {
            SettingsRow(
                icon = SfIcons.History,
                title = dontRepeatSongsTitle,
                subtitle = stringResource(R.string.dont_repeat_songs_subtitle),
                trailing = {
                    IosSwitch(
                        checked = dontRepeatSuggestions,
                        onCheckedChange = AppSettings::setDontRepeatSuggestions,
                    )
                },
                onClick = { AppSettings.setDontRepeatSuggestions(!dontRepeatSuggestions) },
            )
        }
        val aiBlocklistTitle = stringResource(R.string.ai_artist_blocklist_title)
        row(aiBlocklistTitle, "ai", "ии", "нейро", "blocklist", "чёрный список", "artists", "исполнители") {
            SettingsRow(
                icon = SfIcons.Label,
                title = aiBlocklistTitle,
                subtitle = stringResource(R.string.ai_artist_blocklist_subtitle),
                value = aiArtistBlocklist.size.takeIf { it > 0 }?.toString(),
                onClick = { showAiArtistBlocklist = true },
            )
        }
        val playNextOnSwipeTitle = stringResource(R.string.play_next_on_swipe)
        row(playNextOnSwipeTitle, "swipe", "queue") {
            SettingsRow(
                icon = SfIcons.PlaylistPlay,
                title = playNextOnSwipeTitle,
                subtitle = stringResource(
                    if (swipeToPlayNext) R.string.swipe_plays_next else R.string.swipe_adds_to_queue,
                ),
                trailing = {
                    IosSwitch(
                        checked = swipeToPlayNext,
                        onCheckedChange = AppSettings::setSwipeToPlayNext,
                    )
                },
                onClick = { AppSettings.setSwipeToPlayNext(!swipeToPlayNext) },
            )
        }
    }

    if (showAiArtistBlocklist) {
        AiArtistBlocklistDialog(
            initial = aiArtistBlocklist,
            onDismiss = { showAiArtistBlocklist = false },
            onSave = {
                AiArtistBlocklist.setNames(it)
                showAiArtistBlocklist = false
            },
        )
    }
}

@Composable
private fun AiArtistBlocklistDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial.joinToString("\n")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_artist_blocklist_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.ai_artist_blocklist_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    placeholder = { Text(stringResource(R.string.ai_artist_blocklist_placeholder)) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.lines()) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
