package com.framenest.data.settings

/**
 * Offline ASR backend for listen-translate.
 *
 * - [TINYASR]: Telegram TinyASR INT4 Zipformer + Silero VAD (~31–38 MiB per
 *   language pack, Apache 2.0) covering en/es/it/pt, zh, ja, ko, fr/de, yue
 *   with built-in punctuation and word-level timestamps. Default for new installs.
 * - [SHERPA]: sherpa-onnx + SenseVoice-Small int8; one ~240MB pack covers
 *   zh/yue/en/ja/ko with punctuation.
 * - [VOSK]: legacy Vosk small packs (~40–90MB per language).
 */
enum class AsrEngineChoice {
    TINYASR,
    VOSK,
    SHERPA,
    ;

    fun storageValue(): String = name.lowercase()

    companion object {
        fun fromStorage(value: String?): AsrEngineChoice =
            when (value?.trim()?.lowercase()) {
                "vosk" -> VOSK
                "sherpa" -> SHERPA
                "tinyasr" -> TINYASR
                else -> TINYASR
            }
    }
}
