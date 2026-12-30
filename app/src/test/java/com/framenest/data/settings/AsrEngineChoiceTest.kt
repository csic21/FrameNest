package com.framenest.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AsrEngineChoiceTest {
    @Test
    fun fromStorage_parsesVosk() {
        assertEquals(AsrEngineChoice.VOSK, AsrEngineChoice.fromStorage("vosk"))
        assertEquals(AsrEngineChoice.VOSK, AsrEngineChoice.fromStorage(" VOSK "))
    }

    @Test
    fun fromStorage_parsesSherpa() {
        assertEquals(AsrEngineChoice.SHERPA, AsrEngineChoice.fromStorage("sherpa"))
        assertEquals(AsrEngineChoice.SHERPA, AsrEngineChoice.fromStorage(" SHERPA "))
    }

    @Test
    fun fromStorage_defaultsToTinyAsr() {
        assertEquals(AsrEngineChoice.TINYASR, AsrEngineChoice.fromStorage("tinyasr"))
        assertEquals(AsrEngineChoice.TINYASR, AsrEngineChoice.fromStorage(null))
        assertEquals(AsrEngineChoice.TINYASR, AsrEngineChoice.fromStorage(""))
        assertEquals(AsrEngineChoice.TINYASR, AsrEngineChoice.fromStorage("whisper"))
    }

    @Test
    fun storageValue_roundTrips() {
        AsrEngineChoice.entries.forEach { choice ->
            assertEquals(choice, AsrEngineChoice.fromStorage(choice.storageValue()))
        }
    }
}
