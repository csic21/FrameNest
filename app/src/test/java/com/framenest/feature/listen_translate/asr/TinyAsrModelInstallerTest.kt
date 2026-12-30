package com.framenest.feature.listen_translate.asr

import com.framenest.feature.listen_translate.ListenTranslateLanguages
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyAsrModelInstallerTest {
    @Test
    fun manifestCoversAllUiSourceLanguagesWithPinnedSha256() {
        val supported = TinyAsrModelInstaller.supportedSourceLanguages()
        for (lang in ListenTranslateLanguages.ASR_SOURCES) {
            assertTrue("Missing TinyASR pack for $lang", lang in supported)
            assertNotNull(TinyAsrModelInstaller.packForLanguage(lang))
        }
        assertTrue("yue" in supported)
        val hex64 = Regex("[0-9a-f]{64}")
        assertTrue(TinyAsrModelInstaller.VAD_SPEC.gzipSha256.matches(hex64))
        assertTrue(TinyAsrModelInstaller.VAD_SPEC.gzipBytes > 0L)
        for (pack in TinyAsrModelInstaller.PACKS) {
            assertTrue(pack.gzipSha256.matches(hex64))
            assertTrue(pack.gzipBytes > 0L)
            assertTrue(pack.url.startsWith("https://huggingface.co/TelegramMessenger/TinyASR/resolve/"))
        }
    }

    @Test
    fun installTinyAsrGzipAsset_decompressesAtomicallyAndWritesReady() = runBlocking {
        val root = Files.createTempDirectory("tinyasr-install").toFile()
        try {
            val payload = "tinyasr-fake-tzf-payload".toByteArray(Charsets.UTF_8)
            val gzBytes = ByteArrayOutputStream().use { out ->
                GZIPOutputStream(out).use { it.write(payload) }
                out.toByteArray()
            }
            val spec = TinyAsrModelInstaller.GzipAssetSpec(
                archiveName = "ja.tzf.gz",
                outputName = "ja.tzf",
                url = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/test/models/ja.tzf.gz",
                gzipBytes = gzBytes.size.toLong(),
                gzipSha256 = "0".repeat(64),
            )
            val dir = File(root, "packs/ja")
            installTinyAsrGzipAsset(dir, spec, "ja\ntest\n", download = { dest, onBytes ->
                dest.writeBytes(gzBytes)
                onBytes(gzBytes.size.toLong(), gzBytes.size.toLong())
            })
            val output = File(dir, "ja.tzf")
            assertTrue(output.isFile)
            assertEquals(payload.toList(), output.readBytes().toList())
            assertTrue(File(dir, ".ready").isFile)
            assertFalse(File(dir, "ja.tzf.gz").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
