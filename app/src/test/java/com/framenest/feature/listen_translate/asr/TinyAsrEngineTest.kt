package com.framenest.feature.listen_translate.asr

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyAsrEngineTest {
    private class FakeBackend(
        private val langs: Array<String> = arrayOf("en", "es", "it", "pt"),
        var nextJson: String = """[{"text":"Test","start":0.2,"end":0.6}]""",
    ) : TinyAsrNativeBackend {
        var loadCalls = 0
        var freeCalls = 0
        var recognizeCalls = 0
        var lastRecognizeLang: String? = null
        var lastPcm: FloatArray? = null

        override fun version(): Int = 10
        override fun loadModel(asrPath: String, vadPath: String, numThreads: Int): Long {
            loadCalls++
            return loadCalls.toLong()
        }
        override fun freeModel(handle: Long) { freeCalls++ }
        override fun supportedLanguages(handle: Long): Array<String> = langs
        override fun recognizeFile(handle: Long, lang: String, pcm: FloatArray, beam: Int): String {
            recognizeCalls++
            lastRecognizeLang = lang
            lastPcm = pcm
            return nextJson
        }
        override fun sessionNew(handle: Long, lang: String, beam: Int, lowCpu: Boolean): Long = 1L
        override fun sessionPush(sessionHandle: Long, pcm: FloatArray): String = "[]"
        override fun sessionFinish(sessionHandle: Long): String = "[]"
        override fun sessionFree(sessionHandle: Long) {}
    }

    private fun createPackTree(packId: String): Pair<File, File> {
        val root = Files.createTempDirectory("tinyasr-test").toFile()
        val vadDir = File(root, TinyAsrModelInstaller.VAD_DIR_NAME).apply { mkdirs() }
        File(vadDir, TinyAsrModelInstaller.VAD_FILE_NAME).writeBytes(byteArrayOf(1, 2, 3, 4))
        val packDir = File(File(root, TinyAsrModelInstaller.PACKS_DIR_NAME), packId).apply { mkdirs() }
        File(packDir, "$packId.tzf").writeBytes(byteArrayOf(5, 6, 7, 8))
        return root to packDir
    }

    @Test
    fun ensureModel_reusesLoadedPackAcrossSharedLanguagesAndRecognizesPcm() = runBlocking {
        val (root, packDir) = createPackTree("en-es-it-pt")
        try {
            val backend = FakeBackend()
            val engine = TinyAsrEngine(backend = backend, numThreads = 2, beamWidth = 4)
            engine.ensureModel(packDir, "en")
            engine.ensureModel(packDir, "es")
            assertEquals(1, backend.loadCalls)

            val pcm = shortArrayOf(0, 16384, -32768, 32767)
            val rec = engine.recognize(pcm)
            assertEquals("es", backend.lastRecognizeLang)
            assertEquals("Test", rec.text)
            assertEquals(200L, rec.words.single().startMs)
            val floats = backend.lastPcm!!
            assertEquals(0f, floats[0], 0.001f)
            assertEquals(0.5f, floats[1], 0.001f)
            assertEquals(-1f, floats[2], 0.001f)
            assertTrue(floats[3] <= 1f && floats[3] > 0.99f)

            assertEquals(AsrRecognition.EMPTY, engine.recognize(ShortArray(0)))
            assertEquals(1, backend.recognizeCalls)

            engine.close()
            engine.close()
            assertEquals(1, backend.freeCalls)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun ensureModel_rejectsUnsupportedLanguageAndFreesHandle() = runBlocking {
        val (root, packDir) = createPackTree("ja")
        try {
            val backend = FakeBackend(langs = arrayOf("zh"))
            val engine = TinyAsrEngine(backend = backend)
            val error = runCatching { engine.ensureModel(packDir, "ja") }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals(1, backend.freeCalls)
        } finally {
            root.deleteRecursively()
        }
    }
}
