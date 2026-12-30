package com.framenest.feature.listen_translate.asr

/**
 * Abstraction over JNI bindings for Telegram's TinyASR (`libtinyasr_jni.so`).
 * Kept as an interface so [TinyAsrEngine] can be unit-tested on the JVM without
 * loading Android native binaries.
 */
interface TinyAsrNativeBackend {
    fun version(): Int
    fun loadModel(asrPath: String, vadPath: String, numThreads: Int): Long
    fun freeModel(handle: Long)
    fun supportedLanguages(handle: Long): Array<String>
    fun recognizeFile(handle: Long, lang: String, pcm: FloatArray, beam: Int): String
    fun sessionNew(handle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    fun sessionPush(sessionHandle: Long, pcm: FloatArray): String
    fun sessionFinish(sessionHandle: Long): String
    fun sessionFree(sessionHandle: Long)
}

/**
 * JNI bridge to `app/src/main/cpp/tinyasr/tinyasr_jni.c` + vendored `third_party/tinyasr`.
 *
 * Native load failures propagate raw as [UnsatisfiedLinkError] so the player's
 * preparation error classifier reports a missing/incompatible native build clearly.
 */
object TinyAsrNative : TinyAsrNativeBackend {
    @Volatile
    private var loaded: Boolean = false

    private fun ensureLoaded() {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    System.loadLibrary("tinyasr_jni")
                    loaded = true
                }
            }
        }
    }

    override fun version(): Int {
        ensureLoaded()
        return nativeVersion()
    }

    override fun loadModel(asrPath: String, vadPath: String, numThreads: Int): Long {
        ensureLoaded()
        return nativeLoadModel(asrPath, vadPath, numThreads)
    }

    override fun freeModel(handle: Long) {
        if (handle == 0L) return
        ensureLoaded()
        nativeFreeModel(handle)
    }

    override fun supportedLanguages(handle: Long): Array<String> {
        if (handle == 0L) return emptyArray()
        ensureLoaded()
        return nativeSupportedLanguages(handle)
    }

    override fun recognizeFile(handle: Long, lang: String, pcm: FloatArray, beam: Int): String {
        ensureLoaded()
        return nativeRecognizeFile(handle, lang, pcm, beam)
    }

    override fun sessionNew(handle: Long, lang: String, beam: Int, lowCpu: Boolean): Long {
        ensureLoaded()
        return nativeSessionNew(handle, lang, beam, lowCpu)
    }

    override fun sessionPush(sessionHandle: Long, pcm: FloatArray): String {
        ensureLoaded()
        return nativeSessionPush(sessionHandle, pcm)
    }

    override fun sessionFinish(sessionHandle: Long): String {
        ensureLoaded()
        return nativeSessionFinish(sessionHandle)
    }

    override fun sessionFree(sessionHandle: Long) {
        if (sessionHandle == 0L) return
        ensureLoaded()
        nativeSessionFree(sessionHandle)
    }

    private external fun nativeVersion(): Int
    private external fun nativeLoadModel(asrPath: String, vadPath: String, numThreads: Int): Long
    private external fun nativeFreeModel(handle: Long)
    private external fun nativeSupportedLanguages(handle: Long): Array<String>
    private external fun nativeRecognizeFile(handle: Long, lang: String, pcm: FloatArray, beam: Int): String
    private external fun nativeSessionNew(handle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    private external fun nativeSessionPush(sessionHandle: Long, pcm: FloatArray): String
    private external fun nativeSessionFinish(sessionHandle: Long): String
    private external fun nativeSessionFree(sessionHandle: Long)
}
