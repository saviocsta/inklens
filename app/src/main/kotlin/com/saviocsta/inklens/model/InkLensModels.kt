package com.saviocsta.inklens.model

import android.graphics.Rect
import com.google.mlkit.nl.translate.TranslateLanguage

enum class OcrScript {
    LATIN,
    KOREAN,
    JAPANESE,
    CHINESE
}

enum class SourceLanguage(
    val displayName: String,
    val shortLabel: String,
    val script: OcrScript,
    val mlKitCode: String?,
    val subtitle: String
) {
    ENGLISH(
        displayName = "Inglês",
        shortLabel = "EN",
        script = OcrScript.LATIN,
        mlKitCode = TranslateLanguage.ENGLISH,
        subtitle = "Scans em inglês e páginas web"
    ),
    AUTO_LATIN(
        displayName = "Auto (EN / ES)",
        shortLabel = "AUTO",
        script = OcrScript.LATIN,
        mlKitCode = null,
        subtitle = "Detecta Inglês ou Espanhol por bloco"
    ),
    KOREAN(
        displayName = "Coreano",
        shortLabel = "KO",
        script = OcrScript.KOREAN,
        mlKitCode = TranslateLanguage.KOREAN,
        subtitle = "Manhwas raw (Hangul)"
    ),
    JAPANESE(
        displayName = "Japonês",
        shortLabel = "JA",
        script = OcrScript.JAPANESE,
        mlKitCode = TranslateLanguage.JAPANESE,
        subtitle = "Mangás raw (horizontal e vertical)"
    ),
    CHINESE(
        displayName = "Chinês",
        shortLabel = "ZH",
        script = OcrScript.CHINESE,
        mlKitCode = TranslateLanguage.CHINESE,
        subtitle = "Manhuas raw (simplificado/tradicional)"
    ),
    SPANISH(
        displayName = "Espanhol",
        shortLabel = "ES",
        script = OcrScript.LATIN,
        mlKitCode = TranslateLanguage.SPANISH,
        subtitle = "Scans e páginas em espanhol"
    );

    companion object {
        val downloadableLanguages: List<SourceLanguage> = listOf(
            ENGLISH,
            KOREAN,
            JAPANESE,
            CHINESE,
            SPANISH
        )

        fun fromNameOrDefault(name: String?): SourceLanguage =
            entries.firstOrNull { it.name == name } ?: ENGLISH
    }
}

enum class RenderStyle(val displayName: String, val description: String) {
    AUTO(
        displayName = "Automático",
        description = "Centraliza balões de manhwa e alinha textos web à esquerda"
    ),
    MANHWA(
        displayName = "Manhwa / Mangá",
        description = "Fonte estilo quadrinhos e texto centralizado nos balões"
    ),
    WEB(
        displayName = "Página Web",
        description = "Fonte limpa e alinhada à esquerda para artigos e sites"
    );

    companion object {
        fun fromNameOrDefault(name: String?): RenderStyle =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

data class InkLensPreferences(
    val sourceLanguage: SourceLanguage = SourceLanguage.ENGLISH,
    val renderStyle: RenderStyle = RenderStyle.AUTO,
    val hideOnTouchOrScroll: Boolean = true,
    val autoTranslateOnScroll: Boolean = false,
    val scrollDebounceMs: Long = 450L,
    val bubbleOpacity: Float = 0.78f,
    val bubbleSizeDp: Int = 46,
    val bubbleEdgeRight: Boolean = true,
    val bubbleYFraction: Float = 0.45f,
    val skipPortuguese: Boolean = true,
    val preserveAllCaps: Boolean = false,
    val floatingEnabled: Boolean = false
)

data class SampledStyle(
    val backgroundColor: Int,
    val textColor: Int,
    val isUniformBackground: Boolean,
    val outlineColor: Int? = null
)

data class TranslatedRegion(
    val id: Int,
    val originalText: String,
    val translatedText: String,
    val boundingBox: Rect,
    val lineBoxes: List<Rect>,
    val style: SampledStyle,
    val estimatedLineHeightPx: Float,
    val isComicBubble: Boolean,
    val isOriginalAllCaps: Boolean,
    val isVerticalSource: Boolean
)

enum class ModelDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
    ERROR
}
