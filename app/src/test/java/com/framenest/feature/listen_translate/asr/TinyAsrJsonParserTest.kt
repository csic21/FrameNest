package com.framenest.feature.listen_translate.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyAsrJsonParserTest {
    @Test
    fun parseWordsToRecognition_joinsEnglishWithSpacesAndTimestamps() {
        val json = """[{"text":"Hello,","start":0.52,"end":0.90},{"text":"world!","start":0.95,"end":1.42}]"""
        val rec = TinyAsrJsonParser.parseWordsToRecognition(json)
        assertEquals("Hello, world!", rec.text)
        assertEquals(2, rec.words.size)
        assertEquals("Hello,", rec.words[0].text)
        assertEquals(520L, rec.words[0].startMs)
        assertEquals(900L, rec.words[0].endMs)
        assertEquals(" world!", rec.words[1].text)
        assertEquals(950L, rec.words[1].startMs)
        assertEquals(1420L, rec.words[1].endMs)
    }

    @Test
    fun parseWordsToRecognition_respectsJoinFlagForCjk() {
        val json = """[{"text":"你好","start":0.10,"end":0.40},{"text":"世界","start":0.40,"end":0.80,"join":true},{"text":"。","start":0.80,"end":0.85,"join":true}]"""
        val rec = TinyAsrJsonParser.parseWordsToRecognition(json)
        assertEquals("你好世界。", rec.text)
        assertEquals(3, rec.words.size)
        assertEquals("世界", rec.words[1].text)
        assertEquals("。", rec.words[2].text)
    }

    @Test
    fun parseWordsToRecognition_handlesEscapesAndEmpty() {
        assertEquals(AsrRecognition.EMPTY, TinyAsrJsonParser.parseWordsToRecognition(""))
        assertEquals(AsrRecognition.EMPTY, TinyAsrJsonParser.parseWordsToRecognition("[]"))
        val escaped = """[{"text":"\"Hi\"\\\u0041","start":0.0,"end":0.5}]"""
        val rec = TinyAsrJsonParser.parseWordsToRecognition(escaped)
        assertEquals("\"Hi\"\\A", rec.text)
    }

    @Test
    fun parseSessionEvents_parsesCommitPartialAndEou() {
        val json = """[{"type":"commit","words":[{"text":"Hi","start":0.1,"end":0.3}]},{"type":"partial","open":[{"text":"there","start":0.35,"end":0.6}],"tail":[]},{"type":"eou","at":1.25,"p":0.912}]"""
        val events = TinyAsrJsonParser.parseSessionEvents(json)
        assertEquals(3, events.size)
        assertTrue(events[0] is TinyAsrSessionEvent.Commit)
        assertTrue(events[1] is TinyAsrSessionEvent.Partial)
        val eou = events[2] as TinyAsrSessionEvent.Eou
        assertEquals(1.25, eou.atSec, 0.001)
        assertEquals(0.912, eou.probability, 0.001)
    }
}
