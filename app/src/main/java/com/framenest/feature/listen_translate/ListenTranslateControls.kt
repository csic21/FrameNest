package com.framenest.feature.listen_translate

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.framenest.BuildConfig
import com.framenest.R
import com.framenest.data.listen_translate.ListenTranslateJobStatus
import com.framenest.data.settings.AsrEngineChoice

@Composable
fun ListenTranslateControls(
    uiState: ListenTranslateUiState,
    onEnabledChange: (Boolean) -> Unit,
    onSourceLang: (String) -> Unit,
    onTargetLang: (String) -> Unit,
    onDisplayMode: (ListenDisplayMode) -> Unit,
    modifier: Modifier = Modifier,
    onExperimentalSilenceGate: (Boolean) -> Unit = {},
    onPrepareSubtitles: () -> Unit = {},
    onHighQualityJapaneseChange: (Boolean) -> Unit = {},
    onAsrEngine: (AsrEngineChoice) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("listen_translate_controls"),
    ) {
        Text(
            text = stringResource(R.string.listen_translate_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag("listen_translate_title"),
        )
        Text(
            text = stringResource(R.string.listen_translate_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = uiState.enabled || uiState.isInstallingModels,
                    enabled = !uiState.isInstallingModels,
                    role = Role.Switch,
                    onValueChange = onEnabledChange,
                )
                // Tag the merged control that owns the switch semantics, not its decorative child.
                .testTag("listen_translate_enable"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.listen_translate_enable),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = uiState.enabled || uiState.isInstallingModels,
                onCheckedChange = null,
                enabled = !uiState.isInstallingModels,
                modifier = Modifier.testTag("listen_translate_enable_indicator"),
            )
        }

        if (uiState.isInstallingModels) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = uiState.message ?: stringResource(R.string.listen_translate_installing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("listen_translate_installing"),
            )
        }

        if (uiState.enabled || uiState.modelsReady || uiState.message != null ||
            uiState.errorMessage != null
        ) {
            Spacer(Modifier.height(8.dp))
            val statusLabel = when (uiState.status) {
                ListenTranslateJobStatus.Idle -> stringResource(R.string.listen_translate_status_idle)
                ListenTranslateJobStatus.Running -> stringResource(R.string.listen_translate_status_running)
                ListenTranslateJobStatus.Partial -> stringResource(R.string.listen_translate_status_partial)
                ListenTranslateJobStatus.Complete -> stringResource(R.string.listen_translate_status_complete)
                ListenTranslateJobStatus.Failed -> stringResource(R.string.listen_translate_status_failed)
            }
            val statusLine = buildString {
                append(stringResource(R.string.listen_translate_status, statusLabel))
                if (uiState.isProcessing) append(" · …")
                if (uiState.modelsReady) {
                    append(" · ")
                    append(stringResource(R.string.listen_translate_models_ready))
                }
            }
            Text(
                text = statusLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("listen_translate_status"),
            )
            if (uiState.currentTranslationMissing && !uiState.currentCaptionUnconfirmed) {
                Text(
                    stringResource(R.string.listen_translate_translation_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("listen_translation_missing"),
                )
            }
            if (uiState.errorMessage == null) {
                val blankMessage = when (uiState.lastBlankReason) {
                    ListenBlankReason.EmptyPcm ->
                        stringResource(R.string.listen_translate_blank_no_audio)
                    ListenBlankReason.NearSilence ->
                        stringResource(R.string.listen_translate_blank_silence)
                    ListenBlankReason.UnrecognizedSpeech ->
                        stringResource(R.string.listen_translate_blank_unrecognized)
                    null -> null
                }
                blankMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.testTag("listen_translate_blank_reason"),
                    )
                }
            }
            uiState.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("listen_translate_error"),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onPrepareSubtitles,
            enabled = uiState.enabled && !uiState.isInstallingModels,
            modifier = Modifier.testTag("listen_prepare_subtitles"),
        ) {
            Text(stringResource(if (uiState.preparingSubtitles) {
                R.string.listen_translate_stop_prepare
            } else R.string.listen_translate_prepare))
        }
        Text(
            stringResource(R.string.listen_translate_prepare_hint),
            style = MaterialTheme.typography.bodySmall,
        )
        if (uiState.enabled) {
            Text(
                stringResource(R.string.listen_translate_ready_ahead, uiState.preparedAheadMs / 1000L),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("listen_ready_ahead"),
            )
        }
        if (uiState.currentCaptionUnconfirmed) {
            Text(
                stringResource(R.string.listen_translate_caption_unconfirmed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("listen_caption_unconfirmed"),
            )
        }

        val canChangeGate = !uiState.enabled && !uiState.isInstallingModels
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = uiState.experimentalSilenceGate,
                enabled = canChangeGate,
                role = Role.Switch,
                onValueChange = onExperimentalSilenceGate,
            ).testTag("listen_silence_gate"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.listen_translate_experimental_gate),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            Switch(uiState.experimentalSilenceGate, onCheckedChange = null, enabled = canChangeGate)
        }
        Text(
            stringResource(R.string.listen_translate_experimental_gate_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var showDiagnostics by remember { mutableStateOf(false) }
        FilterChip(
            selected = showDiagnostics,
            onClick = { showDiagnostics = !showDiagnostics },
            label = { Text(stringResource(R.string.listen_translate_diagnostics)) },
            modifier = Modifier.testTag("listen_diagnostics_toggle"),
        )
        if (showDiagnostics) {
            Text(
                text = listOfNotNull(
                    uiState.startupTiming?.let(::formatListenStartupTiming),
                    uiState.diagnostics?.let(::formatListenDiagnostics),
                ).joinToString("\n\n").ifEmpty {
                    stringResource(R.string.listen_translate_diagnostics_waiting)
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("listen_diagnostics"),
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.listen_translate_asr_engine),
            style = MaterialTheme.typography.labelMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.asrEngine == AsrEngineChoice.TINYASR,
                onClick = { onAsrEngine(AsrEngineChoice.TINYASR) },
                enabled = !uiState.isInstallingModels,
                label = { Text(stringResource(R.string.listen_translate_engine_tinyasr)) },
                modifier = Modifier.testTag("listen_engine_tinyasr"),
            )
            FilterChip(
                selected = uiState.asrEngine == AsrEngineChoice.SHERPA,
                onClick = { onAsrEngine(AsrEngineChoice.SHERPA) },
                enabled = !uiState.isInstallingModels,
                label = { Text(stringResource(R.string.listen_translate_engine_sherpa)) },
                modifier = Modifier.testTag("listen_engine_sherpa"),
            )
            FilterChip(
                selected = uiState.asrEngine == AsrEngineChoice.VOSK,
                onClick = { onAsrEngine(AsrEngineChoice.VOSK) },
                enabled = !uiState.isInstallingModels,
                label = { Text(stringResource(R.string.listen_translate_engine_vosk)) },
                modifier = Modifier.testTag("listen_engine_vosk"),
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.listen_translate_source_lang),
            style = MaterialTheme.typography.labelMedium,
        )
        LangChipRow(
            selected = uiState.sourceLang,
            onSelect = onSourceLang,
            languages = ListenTranslateLanguages.ASR_SOURCES,
            testTagPrefix = "listen_src",
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.listen_translate_target_lang),
            style = MaterialTheme.typography.labelMedium,
        )
        LangChipRow(
            selected = uiState.targetLang,
            onSelect = onTargetLang,
            languages = ListenTranslateLanguages.ALL,
            testTagPrefix = "listen_tgt",
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.listen_translate_display_mode),
            style = MaterialTheme.typography.labelMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.displayMode == ListenDisplayMode.SourceOnly,
                onClick = { onDisplayMode(ListenDisplayMode.SourceOnly) },
                label = { Text(stringResource(R.string.listen_translate_mode_src)) },
                modifier = Modifier.testTag("listen_mode_src"),
            )
            FilterChip(
                selected = uiState.displayMode == ListenDisplayMode.TargetOnly,
                onClick = { onDisplayMode(ListenDisplayMode.TargetOnly) },
                label = { Text(stringResource(R.string.listen_translate_mode_tgt)) },
                modifier = Modifier.testTag("listen_mode_tgt"),
            )
            FilterChip(
                selected = uiState.displayMode == ListenDisplayMode.Bilingual,
                onClick = { onDisplayMode(ListenDisplayMode.Bilingual) },
                label = { Text(stringResource(R.string.listen_translate_mode_both)) },
                modifier = Modifier.testTag("listen_mode_both"),
            )
        }

        if (BuildConfig.HY_MT_NATIVE) {
            Spacer(Modifier.height(8.dp))
            HighQualityJapaneseChoice(uiState, onHighQualityJapaneseChange)
        }

        // Detailed cache/model metadata stays below the controls; active feedback is next to the switch.
        if (uiState.enabled || uiState.modelsReady || uiState.message != null || uiState.errorMessage != null) {
            val progressLine = buildString {
                if (uiState.prefetchLookAheadMs > 0L) {
                    if (isNotEmpty()) append(" · ")
                    append(
                        stringResource(
                            R.string.listen_translate_prefetch,
                            uiState.prefetchLookAheadMs / 1_000L,
                        ),
                    )
                }
                if (uiState.coveredUntilMs > 0L) {
                    if (isNotEmpty()) append(" · ")
                    append(
                        stringResource(
                            R.string.listen_translate_scanned,
                            uiState.coveredUntilMs / 1000L,
                        ),
                    )
                }
                if (isNotEmpty()) append(" · ")
                append(stringResource(R.string.listen_translate_generated_count, uiState.generatedCueCount))
            }
            Text(
                progressLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("listen_translate_progress"),
            )
        }
        if (uiState.recordedReadThroughMs > 0L) {
            Text(
                text = stringResource(
                    R.string.listen_translate_audio_read_through,
                    uiState.recordedReadThroughMs / 1_000L,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("listen_audio_read_through"),
            )
        }
        uiState.message?.takeUnless { uiState.isInstallingModels }?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HighQualityJapaneseChoice(
    uiState: ListenTranslateUiState,
    onHighQualityJapaneseChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = uiState.highQualityJapanese,
            enabled = uiState.canChangeHighQualityJapanese,
            role = Role.Switch,
            onValueChange = onHighQualityJapaneseChange,
        ).testTag("listen_high_quality_japanese"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.listen_translate_high_quality_japanese),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(
            checked = uiState.highQualityJapanese,
            onCheckedChange = null,
            enabled = uiState.canChangeHighQualityJapanese,
        )
    }
    Text(
        stringResource(R.string.listen_translate_high_quality_cost),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("listen_high_quality_cost"),
    )
    Text(
        stringResource(R.string.listen_translate_high_quality_download_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val availabilityMessage = when {
        uiState.displayMode == ListenDisplayMode.SourceOnly ->
            R.string.listen_translate_high_quality_source_only
        !uiState.highQualityAvailable ->
            R.string.listen_translate_high_quality_unavailable
        !uiState.canSelectHighQualityJapanese ->
            R.string.listen_translate_high_quality_unsupported_pair
        uiState.enabled || uiState.isInstallingModels ->
            R.string.listen_translate_high_quality_stop_first
        uiState.highQualityJapanese ->
            R.string.listen_translate_high_quality_selected
        else -> R.string.listen_translate_high_quality_default
    }
    Text(
        stringResource(availabilityMessage),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("listen_high_quality_availability"),
    )
}

@Composable
private fun LangChipRow(
    selected: String,
    onSelect: (String) -> Unit,
    languages: List<String>,
    testTagPrefix: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (code in languages) {
            FilterChip(
                selected = selected.equals(code, ignoreCase = true),
                onClick = { onSelect(code) },
                label = { Text(ListenTranslateLanguages.label(code)) },
                modifier = Modifier.testTag("${testTagPrefix}_$code"),
            )
        }
    }
}
