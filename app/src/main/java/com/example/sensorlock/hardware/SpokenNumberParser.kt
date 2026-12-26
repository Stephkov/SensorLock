package com.example.sensorlock.hardware

import java.util.Locale

object SpokenNumberParser {
    private val units = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
        "seventeen", "eighteen", "nineteen"
    )
    private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val written = buildMap {
        units.forEachIndexed { number, word -> put(word, number) }
        tens.forEachIndexed { index, word ->
            val value = (index + 2) * 10
            put(word, value)
            for (unit in 1..9) put("$word ${units[unit]}", value + unit)
        }
        put("one hundred", 100)
        put("a hundred", 100)
        put("hundred", 100)
    }
    private val prefix = Regex(
        "^(?:(?:my |the )?(?:phone(?:'s)? )?battery(?: level| percentage)? (?:is )?(?:at )?|it's |it is )"
    )
    private val spaces = Regex("\\s+")
    private val wordHyphen = Regex("(?<=[a-z])[-‐‑‒–—](?=[a-z])")
    private val percent = Regex("(?: *%| +percent| +per cent)$")
    private val digits = Regex("[0-9]{1,3}")

    // Build the same vocabulary for every attempt, independently of the battery reading.
    internal val recognitionPhrases = buildList {
        for (number in written.keys) {
            add(number)
            add("$number percent")
            add("my battery is at $number percent")
        }
        addAll(listOf("per cent", "or", "and", "point", "minus", "negative", "[unk]"))
    }

    fun parse(transcript: String): Int? {
        val normalized = transcript.lowercase(Locale.ROOT)
            .replace('’', '\'')
            .trim()
            .trimEnd('.', '!', '?')
            .replace(wordHyphen, " ")
            .replace(spaces, " ")
        val number = normalized.replaceFirst(prefix, "").replace(percent, "").trim()
        if (digits.matches(number)) return number.toInt().takeIf { it in 0..100 }
        return written[number]
    }
}

enum class SpeechMatch {
    MATCH, WRONG_NUMBER, AMBIGUOUS, NO_NUMBER
}

object BatterySpeechComparison {
    fun compare(expected: Int, candidates: List<String>): SpeechMatch {
        val first = candidates.firstOrNull()?.let(SpokenNumberParser::parse)
            ?: return SpeechMatch.NO_NUMBER
        if (candidates.drop(1).any { SpokenNumberParser.parse(it) != first }) {
            return SpeechMatch.AMBIGUOUS
        }
        return if (first == expected) SpeechMatch.MATCH else SpeechMatch.WRONG_NUMBER
    }
}
