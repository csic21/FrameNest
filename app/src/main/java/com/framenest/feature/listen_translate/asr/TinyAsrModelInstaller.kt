package com.framenest.feature.listen_translate.asr

import android.content.Context
import com.framenest.feature.listen_translate.ModelDownloadNetworkPolicy
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TinyAsrPackStatus(
    val packId: String,
    val languages: List<String>,
    val installed: Boolean,
    val approxDownloadBytes: Long,
    val installedBytes: Long,
)

/**
 * Downloads and unpacks Telegram TinyASR INT4 language packs + shared Silero VAD
 * into app-private storage (`filesDir/listen_models/tinyasr/`).
 *
 * Integrity mirrors [SherpaModelInstaller]:
 * - Revision-pinned Hugging Face commit (`TelegramMessenger/TinyASR`)
 * - Exact compressed byte size + SHA-256 verification before gunzip
 * - Atomic decompression to `.part` + atomic rename + `.ready` marker
 * - Gated by [ModelDownloadNetworkPolicy] (default Wi-Fi/Ethernet only)
 */
class TinyAsrModelInstaller(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "listen_models/tinyasr").also { it.mkdirs() }

    /** Returns the pack directory when BOTH the language pack and shared VAD are ready. */
    fun modelDir(langTag: String): File? {
        val spec = packForLanguage(langTag) ?: return null
        val dir = packDir(spec.packId)
        return dir.takeIf { isVadReady(vadDir) && isPackReady(dir, spec) }
    }

    fun isInstalled(langTag: String): Boolean = modelDir(langTag) != null

    fun approximateBytes(): Long = dirSize(root)

    fun statusForAllPacks(): List<TinyAsrPackStatus> {
        val vadReady = isVadReady(vadDir)
        return PACKS.map { spec ->
            val dir = packDir(spec.packId)
            val ready = vadReady && isPackReady(dir, spec)
            TinyAsrPackStatus(
                packId = spec.packId,
                languages = spec.languages,
                installed = ready,
                approxDownloadBytes = spec.gzipBytes + if (vadReady) 0L else VAD_SPEC.gzipBytes,
                installedBytes = if (ready) dirSize(dir) else 0L,
            )
        }
    }

    suspend fun ensureInstalled(
        langTag: String,
        allowMeteredDownloads: Boolean = false,
        onProgress: (Float) -> Unit = {},
    ): File = INSTALL_MUTEX.withLock {
        withContext(Dispatchers.IO) {
            val spec = packForLanguage(langTag)
                ?: error("源语言「${langTag.lowercase()}」暂无 TinyASR 离线语言包")
            val dir = packDir(spec.packId)
            if (isVadReady(vadDir) && isPackReady(dir, spec)) {
                onProgress(1f)
                return@withContext dir
            }

            val needVad = !isVadReady(vadDir)
            val totalBytes = (if (needVad) VAD_SPEC.gzipBytes else 0L) + spec.gzipBytes
            var completed = 0L
            onProgress(0.02f)

            if (needVad) {
                installGzipAsset(
                    dir = vadDir,
                    spec = VAD_SPEC,
                    marker = "vad\n$REVISION\n",
                    allowMeteredDownloads = allowMeteredDownloads,
                ) { read, size ->
                    val overall = completed + read.coerceAtMost(size)
                    val p = 0.02f + (overall.toDouble() / totalBytes.toDouble()).toFloat() * 0.90f
                    onProgress(p.coerceIn(0.02f, 0.92f))
                }
                completed += VAD_SPEC.gzipBytes
            }

            installGzipAsset(
                dir = dir,
                spec = spec.asAsset(),
                marker = "${spec.packId}\n$REVISION\n",
                allowMeteredDownloads = allowMeteredDownloads,
            ) { read, size ->
                val overall = completed + read.coerceAtMost(size)
                val p = 0.02f + (overall.toDouble() / totalBytes.toDouble()).toFloat() * 0.90f
                onProgress(p.coerceIn(0.02f, 0.95f))
            }

            onProgress(1f)
            dir
        }
    }

    suspend fun deletePack(packId: String) = INSTALL_MUTEX.withLock {
        withContext(Dispatchers.IO) {
            val dir = packDir(packId)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    suspend fun deleteAll() = INSTALL_MUTEX.withLock {
        withContext(Dispatchers.IO) {
            if (root.exists()) root.deleteRecursively()
            root.mkdirs()
        }
    }

    private val vadDir: File get() = File(root, VAD_DIR_NAME)

    private fun packDir(packId: String): File = File(File(root, PACKS_DIR_NAME), packId)

    private suspend fun installGzipAsset(
        dir: File,
        spec: GzipAssetSpec,
        marker: String,
        allowMeteredDownloads: Boolean,
        onBytes: (Long, Long) -> Unit,
    ) {
        installTinyAsrGzipAsset(
            dir = dir,
            spec = spec,
            marker = marker,
            download = { gzDest, progress ->
                downloadVerifiedModel(
                    url = spec.url,
                    dest = gzDest,
                    expected = spec.gzipBytes,
                    hash = spec.gzipSha256,
                    requireNetwork = {
                        ModelDownloadNetworkPolicy.requireAllowed(appContext, allowMeteredDownloads)
                    },
                    onBytes = progress,
                )
            },
            onBytes = onBytes,
        )
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    data class GzipAssetSpec(
        val archiveName: String,
        val outputName: String,
        val url: String,
        val gzipBytes: Long,
        val gzipSha256: String,
    )

    data class PackSpec(
        val packId: String,
        val languages: List<String>,
        val gzipBytes: Long,
        val gzipSha256: String,
    ) {
        val outputFileName: String get() = "$packId.tzf"
        val archiveFileName: String get() = "$packId.tzf.gz"
        val url: String get() = "$HF_BASE/$archiveFileName"

        fun asAsset(): GzipAssetSpec = GzipAssetSpec(
            archiveName = archiveFileName,
            outputName = outputFileName,
            url = url,
            gzipBytes = gzipBytes,
            gzipSha256 = gzipSha256,
        )
    }

    companion object {
        private const val REVISION = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
        private const val HF_BASE =
            "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$REVISION/models"
        internal const val VAD_DIR_NAME = "vad"
        internal const val PACKS_DIR_NAME = "packs"
        internal const val VAD_FILE_NAME = "silero_vad.onnx"
        private const val READY_MARKER = ".ready"
        private val INSTALL_MUTEX = Mutex()

        val VAD_SPEC: GzipAssetSpec = GzipAssetSpec(
            archiveName = "silero_vad.onnx.gz",
            outputName = VAD_FILE_NAME,
            url = "$HF_BASE/silero_vad.onnx.gz",
            gzipBytes = 1_936_861L,
            gzipSha256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
        )

        val PACKS: List<PackSpec> = listOf(
            PackSpec(
                packId = "en-es-it-pt",
                languages = listOf("en", "es", "it", "pt"),
                gzipBytes = 32_201_841L,
                gzipSha256 = "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20",
            ),
            PackSpec(
                packId = "zh",
                languages = listOf("zh"),
                gzipBytes = 37_248_428L,
                gzipSha256 = "533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59",
            ),
            PackSpec(
                packId = "ja",
                languages = listOf("ja"),
                gzipBytes = 38_764_152L,
                gzipSha256 = "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7",
            ),
            PackSpec(
                packId = "ko",
                languages = listOf("ko"),
                gzipBytes = 37_771_646L,
                gzipSha256 = "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0",
            ),
            PackSpec(
                packId = "fr-de",
                languages = listOf("fr", "de"),
                gzipBytes = 32_274_593L,
                gzipSha256 = "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226",
            ),
            PackSpec(
                packId = "yue",
                languages = listOf("yue"),
                gzipBytes = 39_728_127L,
                gzipSha256 = "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e",
            ),
        )

        fun supportedSourceLanguages(): Set<String> =
            PACKS.flatMapTo(LinkedHashSet()) { it.languages }

        fun packForLanguage(langTag: String): PackSpec? {
            val norm = normalizeLanguage(langTag)
            return PACKS.firstOrNull { norm in it.languages }
        }

        fun normalizeLanguage(langTag: String): String =
            when (val norm = langTag.trim().lowercase()) {
                "cantonese" -> "yue"
                else -> norm
            }

        fun modelVersionTag(langTag: String): String {
            val pack = packForLanguage(langTag)?.packId ?: normalizeLanguage(langTag)
            return "tinyasr-v10-$pack"
        }

        /** Resolve both the uncompressed `.tzf` recognizer and shared `silero_vad.onnx`. */
        fun resolveModelFiles(packDir: File, langTag: String): Pair<File, File> {
            val spec = packForLanguage(langTag)
                ?: error("源语言「${langTag.lowercase()}」暂无 TinyASR 离线语言包")
            val tzf = File(packDir, spec.outputFileName)
            val vadRoot = packDir.parentFile?.parentFile
                ?: error("TinyASR 模型目录结构无效：${packDir.absolutePath}")
            val vad = File(File(vadRoot, VAD_DIR_NAME), VAD_FILE_NAME)
            return tzf to vad
        }

        internal fun isVadReady(vadDir: File): Boolean =
            File(vadDir, READY_MARKER).isFile &&
                File(vadDir, VAD_FILE_NAME).let { it.isFile && it.length() > 0L }

        internal fun isPackReady(packDir: File, spec: PackSpec): Boolean =
            File(packDir, READY_MARKER).isFile &&
                File(packDir, spec.outputFileName).let { it.isFile && it.length() > 0L }
    }
}

/** Testable installation seam: downloads verified .gz, atomically gunzips, and publishes .ready. */
internal suspend fun installTinyAsrGzipAsset(
    dir: File,
    spec: TinyAsrModelInstaller.GzipAssetSpec,
    marker: String,
    download: suspend (File, (Long, Long) -> Unit) -> Unit,
    onBytes: (Long, Long) -> Unit = { _, _ -> },
) {
    dir.mkdirs()
    File(dir, ".ready").delete()
    val gzDest = File(dir, spec.archiveName)
    val outputDest = File(dir, spec.outputName)
    val extractStaging = File(dir, "${spec.outputName}.extract.part")
    try {
        download(gzDest, onBytes)
        currentCoroutineContext().ensureActive()
        extractStaging.delete()
        GZIPInputStream(FileInputStream(gzDest).buffered()).use { gzIn ->
            FileOutputStream(extractStaging).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = gzIn.read(buf)
                    if (n < 0) break
                    if (n > 0) out.write(buf, 0, n)
                }
                out.fd.sync()
            }
        }
        currentCoroutineContext().ensureActive()
        atomicModelMove(extractStaging, outputDest)
        gzDest.delete()
        publishModelReady(dir, marker) {
            outputDest.isFile && outputDest.length() > 0L
        }
    } catch (t: Throwable) {
        extractStaging.delete()
        throw t
    }
}
