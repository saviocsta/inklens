package com.saviocsta.inklens.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.saviocsta.inklens.model.InkLensPreferences
import com.saviocsta.inklens.model.OcrScript
import com.saviocsta.inklens.model.SourceLanguage
import com.saviocsta.inklens.model.TranslatedRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class PipelineResult(
    val regions: List<TranslatedRegion>,
    val elapsedMs: Long,
    val statusMessage: String? = null
)

/**
 * Pipeline completo de OCR + agrupamento de balões + amostragem de cor + tradução paralela on-device.
 * Reutiliza instâncias do ML Kit e mantém cache LRU de traduções para resposta quase instantânea.
 */
class TranslationPipeline(
    private val modelManager: ModelManager = ModelManager.getInstance()
) {
    private val recognizers = ConcurrentHashMap<OcrScript, TextRecognizer>()
    private val translators = ConcurrentHashMap<String, Translator>()
    private val languageIdentifier by lazy {
        LanguageIdentification.getClient(
            LanguageIdentificationOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
    }

    // Cache LRU para traduções repetidas (ex: rolagens parciais em manhwas)
    private val translationCache = LruCache<String, String>(600)

    private fun getRecognizer(script: OcrScript): TextRecognizer {
        return recognizers.getOrPut(script) {
            when (script) {
                OcrScript.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            }
        }
    }

    private fun getTranslator(sourceCode: String): Translator {
        return translators.getOrPut(sourceCode) {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceCode)
                .setTargetLanguage(TranslateLanguage.PORTUGUESE)
                .build()
            Translation.getClient(options)
        }
    }

    /**
     * Pré-aquece o reconhecedor e o tradutor do idioma selecionado para a 1ª tradução ser imediata.
     */
    suspend fun warmup(language: SourceLanguage) = withContext(Dispatchers.IO) {
        getRecognizer(language.script)
        val code = language.mlKitCode ?: TranslateLanguage.ENGLISH
        if (modelManager.isPairReady(code)) {
            getTranslator(code)
        }
    }

    suspend fun translateBitmap(
        screenBitmap: Bitmap,
        prefs: InkLensPreferences,
        cropRect: Rect? = null,
        excludeScreenRect: Rect? = null,
        onDownloadingModel: ((String) -> Unit)? = null
    ): PipelineResult = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        val screenW = screenBitmap.width
        val screenH = screenBitmap.height

        var workingBitmap = screenBitmap
        var offsetX = 0
        var offsetY = 0
        var createdCrop = false

        if (cropRect != null) {
            val safeLeft = cropRect.left.coerceIn(0, (screenW - 2).coerceAtLeast(0))
            val safeTop = cropRect.top.coerceIn(0, (screenH - 2).coerceAtLeast(0))
            val safeRight = cropRect.right.coerceIn(safeLeft + 1, screenW)
            val safeBottom = cropRect.bottom.coerceIn(safeTop + 1, screenH)
            val cw = safeRight - safeLeft
            val ch = safeBottom - safeTop
            if (cw >= 8 && ch >= 8) {
                workingBitmap = Bitmap.createBitmap(screenBitmap, safeLeft, safeTop, cw, ch)
                offsetX = safeLeft
                offsetY = safeTop
                createdCrop = true
            }
        }

        try {
            // 1. OCR On-Device
            val recognizer = getRecognizer(prefs.sourceLanguage.script)
            val inputImage = InputImage.fromBitmap(workingBitmap, 0)
            val visionText = recognizer.process(inputImage).await()

            // 2. Mesclagem de balões + amostragem de cor natural
            val mergedGroups = BubbleMerger.extractAndMerge(
                visionText = visionText,
                bitmap = workingBitmap,
                script = prefs.sourceLanguage.script,
                renderStyle = prefs.renderStyle,
                screenWidth = screenW,
                screenHeight = screenH,
                offsetX = offsetX,
                offsetY = offsetY,
                ignoreStatusBar = (cropRect == null),
                excludeScreenRect = if (cropRect == null) excludeScreenRect else null
            )

            if (mergedGroups.isEmpty()) {
                return@withContext PipelineResult(
                    regions = emptyList(),
                    elapsedMs = SystemClock.elapsedRealtime() - startMs,
                    statusMessage = "Nenhum texto encontrado"
                )
            }

            // 3. Garantir modelo offline pronto antes do lote paralelo
            val defaultLangCode = prefs.sourceLanguage.mlKitCode ?: TranslateLanguage.ENGLISH
            if (!modelManager.isPairReady(defaultLangCode)) {
                onDownloadingModel?.invoke("Baixando pacote ${prefs.sourceLanguage.shortLabel} → PT...")
                val ok = modelManager.downloadLanguage(defaultLangCode, requireWifi = false)
                if (!ok) {
                    return@withContext PipelineResult(
                        regions = emptyList(),
                        elapsedMs = SystemClock.elapsedRealtime() - startMs,
                        statusMessage = "Sem internet para baixar pacote ${prefs.sourceLanguage.displayName}"
                    )
                }
            }

            // Se estiver em AUTO_LATIN, tenta garantir Espanhol também caso necessário
            val autoLatinEsReady = if (prefs.sourceLanguage == SourceLanguage.AUTO_LATIN) {
                modelManager.isPairReady(TranslateLanguage.SPANISH)
            } else {
                false
            }

            // 4. Tradução paralela com cache LRU
            val translated = coroutineScope {
                mergedGroups.mapIndexed { idx, group ->
                    async(Dispatchers.Default) {
                        val resolvedSourceCode = resolveSourceCode(
                            group = group,
                            prefs = prefs,
                            autoLatinEsReady = autoLatinEsReady
                        ) ?: return@async null // Já está em português

                        val translatedText = translateSingle(
                            text = group.normalizedForTranslation,
                            sourceCode = resolvedSourceCode
                        ) ?: return@async null

                        val formatted = TextNormalizer.formatTranslatedOutput(
                            translated = translatedText,
                            wasAllCaps = group.isOriginalAllCaps,
                            preserveAllCaps = prefs.preserveAllCaps,
                            isComicBubble = group.isComicBubble
                        )

                        // Evita substituir se o tradutor devolveu exatamente a mesma string (ex: nomes próprios soltos)
                        if (formatted.equals(group.rawText.trim(), ignoreCase = true) &&
                            prefs.sourceLanguage.script == OcrScript.LATIN
                        ) {
                            return@async null
                        }

                        TranslatedRegion(
                            id = idx,
                            originalText = group.rawText,
                            translatedText = formatted,
                            boundingBox = group.boundingBox,
                            lineBoxes = group.lineBoxes,
                            style = group.style,
                            estimatedLineHeightPx = group.estimatedLineHeightPx,
                            isComicBubble = group.isComicBubble,
                            isOriginalAllCaps = group.isOriginalAllCaps,
                            isVerticalSource = group.isVerticalSource
                        )
                    }
                }.awaitAll().filterNotNull()
            }

            PipelineResult(
                regions = translated,
                elapsedMs = SystemClock.elapsedRealtime() - startMs,
                statusMessage = if (translated.isEmpty()) "Texto já está em português" else null
            )
        } finally {
            if (createdCrop && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private suspend fun resolveSourceCode(
        group: MergedTextGroup,
        prefs: InkLensPreferences,
        autoLatinEsReady: Boolean
    ): String? {
        val text = group.normalizedForTranslation

        // Para scripts não-latinos (KO, JA, ZH), o idioma já é inequívoco
        if (prefs.sourceLanguage.script != OcrScript.LATIN) {
            return prefs.sourceLanguage.mlKitCode
        }

        // Checagem de idioma já em português (somente em frases mais longas para não errar em balões curtos!)
        val needLangId = prefs.sourceLanguage == SourceLanguage.AUTO_LATIN ||
            (prefs.skipPortuguese && text.length >= 14)

        if (!needLangId) {
            return prefs.sourceLanguage.mlKitCode ?: TranslateLanguage.ENGLISH
        }

        val identified = runCatching {
            languageIdentifier.identifyPossibleLanguages(text).await()
        }.getOrNull()

        if (!identified.isNullOrEmpty()) {
            val top = identified.first()
            if (prefs.skipPortuguese && top.languageTag == "pt" && top.confidence >= 0.78f) {
                return null
            }
            if (prefs.sourceLanguage == SourceLanguage.AUTO_LATIN) {
                if (top.languageTag == "es" && top.confidence >= 0.65f && autoLatinEsReady) {
                    return TranslateLanguage.SPANISH
                }
                if (top.languageTag == "en" && top.confidence >= 0.55f) {
                    return TranslateLanguage.ENGLISH
                }
            }
        }

        return prefs.sourceLanguage.mlKitCode ?: TranslateLanguage.ENGLISH
    }

    private suspend fun translateSingle(text: String, sourceCode: String): String? {
        val cacheKey = "$sourceCode|$text"
        translationCache.get(cacheKey)?.let { return it }

        val translator = getTranslator(sourceCode)
        return runCatching {
            // Se o modelo já estiver baixado, downloadModelIfNeeded retorna imediatamente (~1ms)
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            val out = translator.translate(text).await()
            if (out.isNotBlank()) {
                translationCache.put(cacheKey, out)
            }
            out
        }.getOrNull()
    }

    fun close() {
        recognizers.values.forEach { runCatching { it.close() } }
        recognizers.clear()
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
        runCatching { languageIdentifier.close() }
        translationCache.evictAll()
    }
}
