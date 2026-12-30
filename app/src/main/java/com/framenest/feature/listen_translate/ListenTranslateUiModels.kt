package com.framenest.feature.listen_translate

import com.framenest.data.listen_translate.ListenLanguagePair
import com.framenest.data.listen_translate.ListenTranslateCue
import com.framenest.data.listen_translate.ListenTranslateJobStatus
import com.framenest.data.settings.AsrEngineChoice

/** How to render listen-translate overlay text. */
enum class ListenDisplayMode {
    SourceOnly,
    TargetOnly,
    Bilingual,
}

/** Missing target text is a presentation fact, not evidence that MT is still running. */
internal fun isListenCaptionTranslationMissing(cue: ListenTranslateCue?, mode: ListenDisplayMode): Boolean =
    mode != ListenDisplayMode.SourceOnly && cue != null &&
        cue.textSrc.isNotBlank() && cue.textTgt.isBlank() &&
        !cue.languages.sourceLang.equals(cue.languages.targetLang, ignoreCase = true)

/**
 * Curated language tags for manual source/target pickers (decision 0005).
 * Codes are lowercase BCP-47 primary tags.
 */
object ListenTranslateLanguages {
    /** Target languages (ML Kit). */
    val ALL: List<String> = listOf("zh", "en", "ja", "ko", "fr", "de", "es")

    /**
     * Source languages with a small offline Vosk pack (FN-14).
     * Keep in sync with [com.framenest.feature.listen_translate.asr.VoskModelInstaller.SPECS].
     */
    val ASR_SOURCES: List<String> = listOf("en", "zh", "ja", "ko", "fr", "de", "es")

    fun label(code: String): String =
        when (code.lowercase()) {
            "zh" -> "中文"
            "en" -> "English"
            "ja" -> "日本語"
            "ko" -> "한국어"
            "fr" -> "Français"
            "de" -> "Deutsch"
            "es" -> "Español"
            else -> code
        }
}

data class ListenTranslateUiState(
    val enabled: Boolean = false,
    val sourceLang: String = "en",
    val targetLang: String = "zh",
    val displayMode: ListenDisplayMode = ListenDisplayMode.Bilingual,
    val asrEngine: AsrEngineChoice = AsrEngineChoice.TINYASR,
    val status: ListenTranslateJobStatus = ListenTranslateJobStatus.Idle,
    val coveredUntilMs: Long = 0L,
    val activeCue: ListenTranslateCue? = null,
    val overlayText: String = "",
    val message: String? = null,
    val errorMessage: String? = null,
    val isProcessing: Boolean = false,
    /** True while core ASR/MT packs are being installed into app-private storage. */
    val isInstallingModels: Boolean = false,
    val modelsReady: Boolean = false,
    /** Current adaptive rolling-cache target; zero means playback pressure disabled prefetch. */
    val prefetchLookAheadMs: Long = 0L,
    /** Processing + cache/UI commit time per media millisecond, adjusted for playback rate. */
    val effectiveRealtimeFactor: Double? = null,
    /** Scheduling estimate excludes only exposed MT model-preparation await. */
    val adaptationRealtimeFactor: Double? = null,
    /** Number of cached, non-blank subtitle cues for the selected language pair. */
    val generatedCueCount: Int = 0,
    /** Most recent reason an attempted window produced no subtitle. */
    val lastBlankReason: ListenBlankReason? = null,
    /** Session-only experiment; each new player session starts with the baseline. */
    val experimentalSilenceGate: Boolean = false,
    /** Last/current window only. Cleared on generation changes; never logged or persisted. */
    val diagnostics: ListenPipelineDiagnostics? = null,
    /** Enable/preparation to eligible overlay selection, not physical rendering. */
    val startupTiming: ListenStartupTiming? = null,
    /** Explicit foreground-only preparation; never automatically starts playback. */
    val preparingSubtitles: Boolean = false,
    val preparedAheadMs: Long = 0L,
    /** Explicit, persisted opt-in. Selecting this alone must never download a model. */
    val highQualityJapanese: Boolean = false,
    /** The runtime has a usable Hy-MT native backend and the selected ASR is SenseVoice. */
    val highQualityAvailable: Boolean = false,
    /** A provisional display candidate, never evidence of accepted subtitle coverage. */
    val currentCaptionUnconfirmed: Boolean = false,
    /** Audio read progress, separate from confirmed subtitle coverage. */
    val recordedReadThroughMs: Long = 0L,
) {
    val currentTranslationMissing: Boolean
        get() = enabled && isListenCaptionTranslationMissing(activeCue, displayMode)

    val languages: ListenLanguagePair
        get() = ListenLanguagePair(
            sourceLang, if (displayMode == ListenDisplayMode.SourceOnly) sourceLang else targetLang,
        ).normalized()

    /** UI gating only; the runtime must independently enforce the same requirements. */
    val canSelectHighQualityJapanese: Boolean
        get() = highQualityAvailable &&
            languages == ListenLanguagePair("ja", "zh")

    /** Keep an unsupported saved choice reversible, but never switch during preparation. */
    val canChangeHighQualityJapanese: Boolean
        get() = !enabled && !isInstallingModels &&
            (highQualityJapanese || canSelectHighQualityJapanese)
}
