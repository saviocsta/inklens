package com.saviocsta.inklens.engine

import com.saviocsta.inklens.model.OcrScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun detectsAllCapsManhwaDialogue() {
        assertTrue(TextNormalizer.isMostlyAllCaps("WHAT ARE YOU DOING HERE?!"))
        assertFalse(TextNormalizer.isMostlyAllCaps("What are you doing here?"))
    }

    @Test
    fun normalizesAllCapsToSentenceCasePreservingPronounI() {
        val input = "WAIT! I'M NOT DONE YET. | WILL STOP YOU! DON'T MOVE!"
        val normalized = TextNormalizer.normalizeForTranslation(input, OcrScript.LATIN)
        assertEquals("Wait! I'm not done yet. I will stop you! Don't move!", normalized)
    }

    @Test
    fun joinsLatinLinesRemovingHyphenation() {
        val joined = TextNormalizer.joinLines(listOf("UNBE-", "LIEVABLE!"), OcrScript.LATIN)
        assertEquals("UNBELIEVABLE!", joined)
    }

    @Test
    fun joinsJapaneseAndChineseWithoutSpaces() {
        val joinedJa = TextNormalizer.joinLines(listOf("待って", "ください！"), OcrScript.JAPANESE)
        assertEquals("待ってください！", joinedJa)
    }

    @Test
    fun filtersNoiseButKeepsShortCjkAndHangul() {
        assertTrue(TextNormalizer.isNoiseText("...", OcrScript.LATIN))
        assertTrue(TextNormalizer.isNoiseText("22:30", OcrScript.LATIN))
        assertFalse(TextNormalizer.isNoiseText("뭐?", OcrScript.KOREAN))
        assertFalse(TextNormalizer.isNoiseText("何?", OcrScript.JAPANESE))
        assertFalse(TextNormalizer.isNoiseText("WAIT!", OcrScript.LATIN))
    }
}
