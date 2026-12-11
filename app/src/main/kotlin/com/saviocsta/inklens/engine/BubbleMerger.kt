package com.saviocsta.inklens.engine

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.text.Text
import com.saviocsta.inklens.model.OcrScript
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SampledStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class MergedTextGroup(
    val rawText: String,
    val normalizedForTranslation: String,
    val boundingBox: Rect,
    val lineBoxes: List<Rect>,
    val style: SampledStyle,
    val estimatedLineHeightPx: Float,
    val isComicBubble: Boolean,
    val isOriginalAllCaps: Boolean,
    val isVerticalSource: Boolean
)

/**
 * Agrupa blocos fragmentados pelo OCR que pertencem ao mesmo balão de fala de manhwa/mangá,
 * preservando as caixas de linha individuais para limpeza cirúrgica sem estragar a arte.
 */
object BubbleMerger {

    private data class CandidateBlock(
        val lines: MutableList<String>,
        val box: Rect,
        val lineBoxes: MutableList<Rect>,
        val style: SampledStyle,
        var avgLineHeight: Float,
        val isVertical: Boolean
    )

    fun extractAndMerge(
        visionText: Text,
        bitmap: Bitmap,
        script: OcrScript,
        renderStyle: RenderStyle,
        screenWidth: Int,
        screenHeight: Int,
        offsetX: Int = 0,
        offsetY: Int = 0,
        ignoreStatusBar: Boolean = true,
        excludeScreenRect: Rect? = null
    ): List<MergedTextGroup> {
        val statusBarLimit = if (ignoreStatusBar) (screenHeight * 0.036f).toInt() else 0
        val navBarLimit = if (ignoreStatusBar) (screenHeight * 0.965f).toInt() else screenHeight

        val candidates = mutableListOf<CandidateBlock>()

        for (block in visionText.textBlocks) {
            val rect = block.boundingBox ?: continue
            if (rect.width() < 6 || rect.height() < 6) continue

            // Coordenadas em espaço de tela para checar status bar e bolha
            val screenRect = Rect(
                rect.left + offsetX,
                rect.top + offsetY,
                rect.right + offsetX,
                rect.bottom + offsetY
            )
            if (ignoreStatusBar && screenRect.bottom <= statusBarLimit) continue
            if (ignoreStatusBar && screenRect.top >= navBarLimit) continue
            if (excludeScreenRect != null && overlapsHeavily(screenRect, excludeScreenRect)) continue

            val blockLines = block.lines.mapNotNull { line ->
                val lRect = line.boundingBox ?: return@mapNotNull null
                val lText = line.text.trim()
                if (lText.isEmpty()) null else Pair(lText, Rect(lRect))
            }
            if (blockLines.isEmpty()) continue

            val lineTexts = blockLines.map { it.first }.toMutableList()
            val lineRects = blockLines.map { it.second }.toMutableList()

            val joined = TextNormalizer.joinLines(lineTexts, script)
            if (TextNormalizer.isNoiseText(joined, script)) continue

            val isVertical = detectVerticalBlock(script, rect, lineRects)
            val avgLineHeight = if (isVertical) {
                lineRects.map { it.width().toFloat() }.average().toFloat().coerceAtLeast(14f)
            } else {
                lineRects.map { it.height().toFloat() }.average().toFloat().coerceAtLeast(14f)
            }

            val sampled = ColorSampler.sampleRegion(bitmap, rect, lineRects)

            candidates.add(
                CandidateBlock(
                    lines = lineTexts,
                    box = Rect(rect),
                    lineBoxes = lineRects,
                    style = sampled,
                    avgLineHeight = avgLineHeight,
                    isVertical = isVertical
                )
            )
        }

        if (candidates.isEmpty()) return emptyList()

        // Ordena de cima para baixo (horizontal) ou direita para esquerda (vertical)
        candidates.sortWith(compareBy<CandidateBlock> { it.box.top }.thenBy { it.box.left })

        // União iterativa de blocos pertencentes ao mesmo balão
        val merged = mergeNearbyCandidates(candidates, renderStyle)

        return merged.mapNotNull { group ->
            val orderedTexts = if (group.isVertical) {
                // Em mangás verticais, lemos colunas da direita para a esquerda
                group.lines.zip(group.lineBoxes)
                    .sortedByDescending { it.second.centerX() }
                    .map { it.first }
            } else {
                group.lines.zip(group.lineBoxes)
                    .sortedWith(compareBy<Pair<String, Rect>> { it.second.top }.thenBy { it.second.left })
                    .map { it.first }
            }

            val rawJoined = TextNormalizer.joinLines(orderedTexts, script)
            if (TextNormalizer.isNoiseText(rawJoined, script)) return@mapNotNull null

            val isAllCaps = script == OcrScript.LATIN && TextNormalizer.isMostlyAllCaps(rawJoined)
            val normalized = TextNormalizer.normalizeForTranslation(rawJoined, script)

            // Re-amostra com a caixa unificada final para precisão máxima de fundo e tinta
            val finalStyle = ColorSampler.sampleRegion(bitmap, group.box, group.lineBoxes)

            val globalBox = Rect(
                group.box.left + offsetX,
                group.box.top + offsetY,
                group.box.right + offsetX,
                group.box.bottom + offsetY
            )
            val globalLines = group.lineBoxes.map { r ->
                Rect(r.left + offsetX, r.top + offsetY, r.right + offsetX, r.bottom + offsetY)
            }

            val isComic = determineIsComicBubble(
                renderStyle = renderStyle,
                box = globalBox,
                screenWidth = screenWidth,
                isAllCaps = isAllCaps,
                isVertical = group.isVertical,
                lineCount = globalLines.size
            )

            MergedTextGroup(
                rawText = rawJoined,
                normalizedForTranslation = normalized,
                boundingBox = globalBox,
                lineBoxes = globalLines,
                style = finalStyle,
                estimatedLineHeightPx = group.avgLineHeight,
                isComicBubble = isComic,
                isOriginalAllCaps = isAllCaps,
                isVerticalSource = group.isVertical
            )
        }
    }

    private fun mergeNearbyCandidates(
        candidates: List<CandidateBlock>,
        renderStyle: RenderStyle
    ): List<CandidateBlock> {
        val active = candidates.toMutableList()
        val verticalFactor = when (renderStyle) {
            RenderStyle.MANHWA -> 1.35f
            RenderStyle.AUTO -> 1.15f
            RenderStyle.WEB -> 0.72f
        }

        var changed = true
        while (changed) {
            changed = false
            outer@ for (i in active.indices) {
                for (j in i + 1 until active.size) {
                    val a = active[i]
                    val b = active[j]
                    if (shouldMerge(a, b, verticalFactor)) {
                        a.lines.addAll(b.lines)
                        a.lineBoxes.addAll(b.lineBoxes)
                        a.box.union(b.box)
                        a.avgLineHeight = (a.avgLineHeight + b.avgLineHeight) * 0.5f
                        active.removeAt(j)
                        changed = true
                        break@outer
                    }
                }
            }
        }
        return active
    }

    private fun shouldMerge(a: CandidateBlock, b: CandidateBlock, verticalFactor: Float): Boolean {
        if (a.isVertical != b.isVertical) return false

        // Não mistura texto sobre fundo claro com texto sobre fundo escuro
        val bgDist = ColorSampler.colorDistance(a.style.backgroundColor, b.style.backgroundColor)
        if (bgDist > 45) return false

        // Tamanhos de fonte precisam ser compatíveis
        val sizeRatio = max(a.avgLineHeight, b.avgLineHeight) /
            min(a.avgLineHeight, b.avgLineHeight).coerceAtLeast(1f)
        if (sizeRatio > 1.6f) return false

        val refSize = max(a.avgLineHeight, b.avgLineHeight)

        return if (a.isVertical) {
            // Colunas verticais lado a lado no mesmo balão de mangá
            val hGap = max(b.box.left - a.box.right, a.box.left - b.box.right)
            val vOverlap = min(a.box.bottom, b.box.bottom) - max(a.box.top, b.box.top)
            val minH = min(a.box.height(), b.box.height()).coerceAtLeast(1)
            hGap in (-refSize * 0.5f).toInt()..(refSize * 1.45f).toInt() &&
                vOverlap >= minH * 0.35f
        } else {
            // Linhas empilhadas verticalmente dentro de um balão ou parágrafo
            val vGap = max(b.box.top - a.box.bottom, a.box.top - b.box.bottom)
            if (vGap > refSize * verticalFactor || vGap < -refSize * 0.6f) return false

            val hOverlap = min(a.box.right, b.box.right) - max(a.box.left, b.box.left)
            val minW = min(a.box.width(), b.box.width()).coerceAtLeast(1)
            val centerDiff = abs(a.box.centerX() - b.box.centerX())
            val maxW = max(a.box.width(), b.box.width()).coerceAtLeast(1)

            // Ou há sobreposição horizontal relevante, ou ambos estão centralizados no mesmo eixo do balão
            (hOverlap >= minW * 0.35f) || (hOverlap >= -refSize * 0.3f && centerDiff <= maxW * 0.42f)
        }
    }

    private fun detectVerticalBlock(script: OcrScript, box: Rect, lines: List<Rect>): Boolean {
        if (script != OcrScript.JAPANESE && script != OcrScript.CHINESE) return false
        val verticalLines = lines.count { it.height() > it.width() * 1.45f }
        return verticalLines > lines.size / 2 || (lines.size == 1 && box.height() > box.width() * 1.6f)
    }

    private fun determineIsComicBubble(
        renderStyle: RenderStyle,
        box: Rect,
        screenWidth: Int,
        isAllCaps: Boolean,
        isVertical: Boolean,
        lineCount: Int
    ): Boolean {
        return when (renderStyle) {
            RenderStyle.MANHWA -> true
            RenderStyle.WEB -> false
            RenderStyle.AUTO -> {
                if (isVertical || isAllCaps) return true
                val widthRatio = box.width().toFloat() / screenWidth.coerceAtLeast(1)
                val aspect = box.height().toFloat() / box.width().coerceAtLeast(1)
                // Balões tendem a ser mais estreitos que parágrafos de página inteira
                (widthRatio < 0.56f && (aspect >= 0.38f || lineCount >= 2))
            }
        }
    }

    private fun overlapsHeavily(a: Rect, b: Rect): Boolean {
        val interLeft = max(a.left, b.left)
        val interTop = max(a.top, b.top)
        val interRight = min(a.right, b.right)
        val interBottom = min(a.bottom, b.bottom)
        if (interRight <= interLeft || interBottom <= interTop) return false
        val interArea = (interRight - interLeft) * (interBottom - interTop)
        val aArea = (a.width() * a.height()).coerceAtLeast(1)
        return interArea.toFloat() / aArea >= 0.5f
    }
}
