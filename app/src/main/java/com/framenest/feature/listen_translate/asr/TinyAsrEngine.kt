package com.framenest.feature.listen_translate.asr

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Offline ASR powered by Telegram's TinyASR (INT4 Zipformer + Silero VAD, Apache 2.0).
 *
 * Each language pack is ~31–38 MiB (covering en/es/it/pt, zh, ja, ko, fr/de, yue)
 * with built-in punctuation, capitalization, and word-level timestamps.
 *
 * Threading mirrors [SherpaAsrEngine]: a mutex serializes access to the native
 * model handle, and each PCM window runs a fresh `tinyasr_file` full-context
 * decode pass that releases its native state before returning.
 */
class TinyAsrEngine(
    private val backend: TinyAsrNativeBackend = TinyAsrNative,
    private val numThreads: Int = DEFAULT_NUM_THREADS,
    private val beamWidth: Int = DEFAULT_BEAM_WIDTH,
) : AsrEngine {

    private val mutex = Mutex()
    private var modelHandle: Long = 0L
    private var loadedModelKey: String? = null
    private var activeLanguage: String? = null

    override suspend fun ensureModel(modelDir: File, langTag: String) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val lang = TinyAsrModelInstaller.normalizeLanguage(langTag)
                val (tzfFile, vadFile) = TinyAsrModelInstaller.resolveModelFiles(modelDir, lang)
                if (!tzfFile.isFile || tzfFile.length() <= 0L) {
                    error("TinyASR 模型文件缺失：${tzfFile.name}")
                }
                if (!vadFile.isFile || vadFile.length() <= 0L) {
                    error("TinyASR VAD 文件缺失：${vadFile.name}")
                }
                val modelKey = "${tzfFile.absolutePath}|${vadFile.absolutePath}"
                if (loadedModelKey == modelKey && modelHandle != 0L) {
                    activeLanguage = lang
                    return@withLock
                }
                closeLocked()
                val handle = backend.loadModel(
                    asrPath = tzfFile.absolutePath,
                    vadPath = vadFile.absolutePath,
                    numThreads = numThreads.coerceAtLeast(1),
                )
                if (handle == 0L) {
                    error("TinyASR 模型载入失败：${tzfFile.name}")
                }
                val langs = backend.supportedLanguages(handle)
                if (langs.isNotEmpty() && langs.none { it.equals(lang, ignoreCase = true) }) {
                    runCatching { backend.freeModel(handle) }
                    error("TinyASR 模型 ${tzfFile.name} 不支持语言「$lang」")
                }
                modelHandle = handle
                loadedModelKey = modelKey
                activeLanguage = lang
            }
        }

    override suspend fun recognize(pcm16kMono: ShortArray): AsrRecognition =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val handle = modelHandle
                val lang = activeLanguage
                if (handle == 0L || lang.isNullOrBlank()) {
                    error("TinyASR 模型未加载")
                }
                if (pcm16kMono.isEmpty()) return@withLock AsrRecognition.EMPTY
                val samples = FloatArray(pcm16kMono.size) { index ->
                    (pcm16kMono[index] / 32768f).coerceIn(-1f, 1f)
                }
                val wordsJson = backend.recognizeFile(
                    handle = handle,
                    lang = lang,
                    pcm = samples,
                    beam = beamWidth.coerceAtLeast(1),
                )
                TinyAsrJsonParser.parseWordsToRecognition(wordsJson)
            }
        }

    override fun close() {
        runCatching {
            kotlinx.coroutines.runBlocking {
                mutex.withLock { closeLocked() }
            }
        }
    }

    private fun closeLocked() {
        val handle = modelHandle
        modelHandle = 0L
        loadedModelKey = null
        activeLanguage = null
        if (handle != 0L) {
            runCatching { backend.freeModel(handle) }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val DEFAULT_NUM_THREADS = 2
        const val DEFAULT_BEAM_WIDTH = 4

        fun supportedSourceLanguages(): Set<String> =
            TinyAsrModelInstaller.supportedSourceLanguages()
    }
}
