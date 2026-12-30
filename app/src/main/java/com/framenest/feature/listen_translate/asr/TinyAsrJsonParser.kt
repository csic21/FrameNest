package com.framenest.feature.listen_translate.asr

import kotlin.math.roundToLong

/**
 * Timed word emitted by TinyASR C API JSON:
 * `{"text":"Hello,","start":0.52,"end":0.90}` with optional `"join":true`
 * when the token is written without a leading space (CJK characters, punctuation).
 */
data class TinyAsrWordToken(
    val text: String,
    val startSec: Double,
    val endSec: Double,
    val join: Boolean = false,
)

/** Live streaming events emitted by `tinyasr_session_push` / `tinyasr_session_finish`. */
sealed class TinyAsrSessionEvent {
    data class Commit(val words: List<TinyAsrWordToken>) : TinyAsrSessionEvent()
    data class Replace(val words: List<TinyAsrWordToken>) : TinyAsrSessionEvent()
    data class Partial(
        val open: List<TinyAsrWordToken>,
        val tail: List<TinyAsrWordToken>,
    ) : TinyAsrSessionEvent()

    data class Eou(val atSec: Double, val probability: Double) : TinyAsrSessionEvent()
}

/**
 * Zero-dependency pure-Kotlin JSON parser for TinyASR C API outputs so parsing
 * behaves identically on Android and JVM unit tests without stubbed org.json.
 */
object TinyAsrJsonParser {

    fun parseWordArray(json: String): List<TinyAsrWordToken> {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()
        val parsed = MiniJsonReader(trimmed).parseValue() as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item -> parseWordObject(item as? Map<*, *>) }
    }

    fun parseWordsToRecognition(json: String): AsrRecognition {
        val tokens = parseWordArray(json)
        if (tokens.isEmpty()) return AsrRecognition.EMPTY
        val fullText = StringBuilder()
        val words = ArrayList<AsrWord>(tokens.size)
        for ((index, token) in tokens.withIndex()) {
            val raw = token.text
            if (raw.isEmpty()) continue
            val piece = if (index > 0 && !token.join && fullText.isNotEmpty() && !fullText.last().isWhitespace()) {
                " $raw"
            } else {
                raw
            }
            fullText.append(piece)
            val startMs = (token.startSec * 1000.0).roundToLong().coerceAtLeast(0L)
            val endMs = (token.endSec * 1000.0).roundToLong().coerceAtLeast(startMs)
            words += AsrWord(text = piece, startMs = startMs, endMs = endMs)
        }
        val text = fullText.toString().trim()
        if (text.isEmpty()) return AsrRecognition.EMPTY
        return AsrRecognition(
            text = text,
            words = words,
            textSeparator = "",
        )
    }

    fun parseSessionEvents(json: String): List<TinyAsrSessionEvent> {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()
        val parsed = MiniJsonReader(trimmed).parseValue() as? List<*> ?: return emptyList()
        val events = ArrayList<TinyAsrSessionEvent>(parsed.size)
        for (item in parsed) {
            val obj = item as? Map<*, *> ?: continue
            when (obj["type"] as? String) {
                "commit" -> {
                    val ws = (obj["words"] as? List<*>)
                        ?.mapNotNull { parseWordObject(it as? Map<*, *>) }
                        .orEmpty()
                    events += TinyAsrSessionEvent.Commit(ws)
                }
                "replace" -> {
                    val ws = (obj["words"] as? List<*>)
                        ?.mapNotNull { parseWordObject(it as? Map<*, *>) }
                        .orEmpty()
                    events += TinyAsrSessionEvent.Replace(ws)
                }
                "partial" -> {
                    val open = (obj["open"] as? List<*>)
                        ?.mapNotNull { parseWordObject(it as? Map<*, *>) }
                        .orEmpty()
                    val tail = (obj["tail"] as? List<*>)
                        ?.mapNotNull { parseWordObject(it as? Map<*, *>) }
                        .orEmpty()
                    events += TinyAsrSessionEvent.Partial(open = open, tail = tail)
                }
                "eou" -> {
                    val at = (obj["at"] as? Number)?.toDouble() ?: 0.0
                    val p = (obj["p"] as? Number)?.toDouble() ?: 0.0
                    events += TinyAsrSessionEvent.Eou(atSec = at, probability = p)
                }
            }
        }
        return events
    }

    private fun parseWordObject(obj: Map<*, *>?): TinyAsrWordToken? {
        if (obj == null) return null
        val text = obj["text"] as? String ?: return null
        val start = (obj["start"] as? Number)?.toDouble() ?: 0.0
        val end = (obj["end"] as? Number)?.toDouble() ?: start
        val join = obj["join"] as? Boolean ?: false
        return TinyAsrWordToken(text = text, startSec = start, endSec = end, join = join)
    }

    private class MiniJsonReader(private val input: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) return null
            return when (input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected JSON char '${input[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos >= input.length || input[pos] != ':') error("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < input.length && input[pos] == '}') {
                    pos++
                    return map
                }
                error("Expected ',' or '}' at $pos")
            }
            error("Unterminated JSON object")
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list += parseValue()
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < input.length && input[pos] == ']') {
                    pos++
                    return list
                }
                error("Expected ',' or ']' at $pos")
            }
            error("Unterminated JSON array")
        }

        private fun parseString(): String {
            if (pos >= input.length || input[pos] != '"') error("Expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < input.length) {
                val c = input[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) error("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) error("Truncated unicode escape")
                                val hex = input.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated JSON string")
        }

        private fun parseLiteral(expected: String, value: Any?): Any? {
            if (!input.startsWith(expected, pos)) error("Expected $expected at $pos")
            pos += expected.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            if (pos < input.length && input[pos] == '.') {
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            return input.substring(start, pos).toDouble()
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
                pos++
            }
        }
    }
}
