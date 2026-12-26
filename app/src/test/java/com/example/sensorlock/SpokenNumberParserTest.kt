package com.example.sensorlock

import com.example.sensorlock.hardware.BatterySpeechComparison
import com.example.sensorlock.hardware.SpeechMatch
import com.example.sensorlock.hardware.SpokenNumberParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenNumberParserTest {
    @Test
    fun parsesDigitsAndEnglishWordsForEveryPercentage() {
        val smallNumbers = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
        val decades = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
        for (number in 0..100) {
            assertEquals(number, SpokenNumberParser.parse("$number"))
            assertEquals(number, SpokenNumberParser.parse("$number percent"))
            val words = when (number) {
                100 -> "one hundred"
                in 0..19 -> smallNumbers[number]
                else -> {
                    val decade = decades[number / 10 - 2]
                    if (number % 10 == 0) decade else "$decade-${smallNumbers[number % 10]}"
                }
            }
            assertEquals(number, SpokenNumberParser.parse(words))
            assertEquals(number, SpokenNumberParser.parse("My battery is at $words percent."))
            val phrase = words.replace('-', ' ')
            assertTrue(phrase in SpokenNumberParser.recognitionPhrases)
            assertTrue("$phrase percent" in SpokenNumberParser.recognitionPhrases)
        }
    }

    @Test
    fun voskUnknownWordsAndConflictingHypothesesCannotVerify() {
        assertTrue("[unk]" in SpokenNumberParser.recognitionPhrases)
        assertEquals(SpeechMatch.NO_NUMBER, BatterySpeechComparison.compare(75, listOf("[unk]")))
        assertEquals(SpeechMatch.NO_NUMBER, BatterySpeechComparison.compare(75, listOf("seventy five [unk]")))
        assertEquals(SpeechMatch.AMBIGUOUS, BatterySpeechComparison.compare(75, listOf("seventy five", "[unk]")))
        assertEquals(SpeechMatch.AMBIGUOUS, BatterySpeechComparison.compare(75, listOf("seventy five", "seventy six")))
        assertEquals(SpeechMatch.MATCH, BatterySpeechComparison.compare(75, listOf("seventy five", "seventy five percent")))
    }

    @Test
    fun normalizesPunctuationAndRejectsAmbiguousOrOutOfRangePhrases() {
        assertEquals(75, SpokenNumberParser.parse(" SEVENTY‑FIVE per cent! "))
        assertEquals(75, SpokenNumberParser.parse("My phone’s battery level is at 75%."))
        assertEquals(100, SpokenNumberParser.parse("It's a hundred percent"))
        for (invalid in listOf(
            "101", "-5", "seventy negative five", "50 or 75", "fifty seventy five",
            "fifty then seventy-five", "75.5%", "seventy- five or fifty", "one hundred and one",
            "battery fifty or sixty percent", "it is not fifty", "fifty and a half", "", "fifteen hundred"
        )) {
            assertNull(invalid, SpokenNumberParser.parse(invalid))
        }
    }

    @Test
    fun comparesUniqueRecognizedValueWithoutAcceptingAnAlternativeMatch() {
        assertEquals(SpeechMatch.MATCH, BatterySpeechComparison.compare(75, listOf("75", "seventy-five")))
        assertEquals(SpeechMatch.WRONG_NUMBER, BatterySpeechComparison.compare(75, listOf("fifty percent")))
        assertEquals(SpeechMatch.NO_NUMBER, BatterySpeechComparison.compare(75, listOf("50 or 75", "75")))
        assertEquals(SpeechMatch.AMBIGUOUS, BatterySpeechComparison.compare(75, listOf("75", "fifty")))
        assertEquals(SpeechMatch.NO_NUMBER, BatterySpeechComparison.compare(75, emptyList()))
        assertEquals(SpeechMatch.MATCH, BatterySpeechComparison.compare(0, listOf("zero percent")))
    }
}
