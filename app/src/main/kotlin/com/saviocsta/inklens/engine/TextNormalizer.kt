package com.saviocsta.inklens.engine

import com.saviocsta.inklens.model.OcrScript
import java.util.Locale

/**
 * Normaliza texto extraído de manhwas/mangás e páginas web para maximizar a qualidade
 * da tradução on-device (especialmente balões em CAIXA ALTA de scans em inglês).
 */
object TextNormalizer {

    private val whitespaceRegex = Regex("\\s+")
    private val hyphenBreakRegex = Regex("([A-Za-zÀ-ÿ])-\\s*\\n\\s*([A-Za-zÀ-ÿ])")
    private val pipeAsIRegex = Regex("(?<=^|[\\s(\"'“])\\|(?=['’\\s.,!?]|$)")
    private val loneIRegex = Regex("\\bi\\b")
    private val iContractionRegex = Regex("\\bi(['’](?:m|ll|ve|d))\\b")
    private val sentenceStartRegex = Regex("(^|[.!?…\\n]\\s*)([\"“(\\[]*?)([a-zà-ÿ])")

    fun isMostlyAllCaps(text: String): Boolean {
        var upper = 0
        var lower = 0
        for (ch in text) {
            if (ch.isLetter()) {
                if (ch.isUpperCase()) upper++ else if (ch.isLowerCase()) lower++
            }
        }
        val total = upper + lower
        return total >= 3 && upper.toFloat() / total >= 0.80f
    }

    fun isNoiseText(text: String, script: OcrScript): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true

        var hasCjkOrHangul = false
        var letterCount = 0

        for (ch in trimmed) {
            val block = Character.UnicodeBlock.of(ch)
            if (
                block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
                block == Character.UnicodeBlock.HANGUL_JAMO ||
                block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO ||
                block == Character.UnicodeBlock.HIRAGANA ||
                block == Character.UnicodeBlock.KATAKANA ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
            ) {
                hasCjkOrHangul = true
                letterCount++
            } else if (ch.isLetter()) {
                letterCount++
            }
        }

        if (letterCount == 0) return true

        // Em Coreano/Japonês/Chinês até 1 caractere pode ser uma fala completa ("뭐?", "何?")
        if (script != OcrScript.LATIN) {
            return !hasCjkOrHangul && letterCount < 2
        }

        // Em scripts latinos, 1 única letra solta (ex: "l", "I", "o") quase sempre é artefato do desenho
        if (letterCount == 1 && trimmed.length <= 2) {
            val upper = trimmed.uppercase(Locale.US)
            if (upper != "I" && upper != "A" && upper != "O") return true
        }

        // Ignora strings puramente numéricas / horários (ex: "22:30", "98%", "1/45")
        val lettersRatio = letterCount.toFloat() / trimmed.replace(" ", "").length.coerceAtLeast(1)
        return lettersRatio < 0.28f && letterCount < 3
    }

    fun joinLines(lines: List<String>, script: OcrScript): String {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return ""
        return when (script) {
            OcrScript.JAPANESE, OcrScript.CHINESE -> cleaned.joinToString("")
            OcrScript.KOREAN, OcrScript.LATIN -> {
                val raw = cleaned.joinToString("\n")
                hyphenBreakRegex.replace(raw, "$1$2").replace('\n', ' ')
            }
        }.let { whitespaceRegex.replace(it, " ").trim() }
    }

    fun normalizeForTranslation(text: String, script: OcrScript): String {
        var result = whitespaceRegex.replace(text, " ").trim()
        if (script != OcrScript.LATIN) return result

        // Corrige '|' reconhecido no lugar de 'I' em fontes de quadrinhos
        result = pipeAsIRegex.replace(result, "I")

        // Converte ALL CAPS de manhwas para sentence case (ML Kit traduz MUITO melhor assim!)
        if (isMostlyAllCaps(result)) {
            result = result.lowercase(Locale.US)
            result = sentenceStartRegex.replace(result) { match ->
                match.groupValues[1] + match.groupValues[2] + match.groupValues[3].uppercase(Locale.US)
            }
            result = loneIRegex.replace(result, "I")
            result = iContractionRegex.replace(result) { match ->
                "I${match.groupValues[1]}"
            }
        }

        return result
    }

    fun formatTranslatedOutput(
        translated: String,
        wasAllCaps: Boolean,
        preserveAllCaps: Boolean,
        isComicBubble: Boolean
    ): String {
        val clean = whitespaceRegex.replace(translated, " ").trim()
        return if (preserveAllCaps && wasAllCaps && isComicBubble) {
            clean.uppercase(Locale.forLanguageTag("pt-BR"))
        } else {
            clean
        }
    }
}
