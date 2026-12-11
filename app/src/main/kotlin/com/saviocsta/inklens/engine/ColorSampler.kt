package com.saviocsta.inklens.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.saviocsta.inklens.model.SampledStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Amostrador cirúrgico de cores para substituir texto mantendo a aparência original
 * de balões de fala de manhwas e páginas web.
 */
object ColorSampler {

    private class ColorBucket {
        var count = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L

        fun add(r: Int, g: Int, b: Int) {
            count++
            sumR += r
            sumG += g
            sumB += b
        }

        fun averageColor(): Int {
            if (count == 0) return Color.WHITE
            return Color.rgb(
                (sumR / count).toInt().coerceIn(0, 255),
                (sumG / count).toInt().coerceIn(0, 255),
                (sumB / count).toInt().coerceIn(0, 255)
            )
        }
    }

    fun sampleRegion(bitmap: Bitmap, box: Rect, lineBoxes: List<Rect>): SampledStyle {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 2 || bh <= 2) {
            return SampledStyle(Color.WHITE, Color.BLACK, isUniformBackground = true)
        }

        // 1. Amostrar anel ao redor do bloco + bordas das linhas para achar a cor modal do fundo
        val bgSamples = IntArray(256)
        var bgCount = 0

        fun addBgPixel(x: Int, y: Int) {
            if (bgCount >= bgSamples.size) return
            val cx = x.coerceIn(0, bw - 1)
            val cy = y.coerceIn(0, bh - 1)
            bgSamples[bgCount++] = bitmap.getPixel(cx, cy)
        }

        val pad = max(2, min(6, min(box.width(), box.height()) / 10))
        val sampleTop = (box.top - pad).coerceAtLeast(0)
        val sampleBottom = (box.bottom + pad).coerceAtMost(bh - 1)
        val sampleLeft = (box.left - pad).coerceAtLeast(0)
        val sampleRight = (box.right + pad).coerceAtMost(bw - 1)

        val hStep = max(1, (sampleRight - sampleLeft) / 18)
        var x = sampleLeft
        while (x <= sampleRight && bgCount < 100) {
            addBgPixel(x, sampleTop)
            addBgPixel(x, sampleBottom)
            x += hStep
        }

        val vStep = max(1, (sampleBottom - sampleTop) / 14)
        var y = sampleTop
        while (y <= sampleBottom && bgCount < 160) {
            addBgPixel(sampleLeft, y)
            addBgPixel(sampleRight, y)
            y += vStep
        }

        // Também amostra os 4 cantos imediatos de cada linha (ajuda muito dentro de balões ovais!)
        for (line in lineBoxes.take(6)) {
            if (bgCount >= bgSamples.size - 8) break
            val lx1 = (line.left - 2).coerceIn(0, bw - 1)
            val lx2 = (line.right + 2).coerceIn(0, bw - 1)
            val ly1 = (line.top - 1).coerceIn(0, bh - 1)
            val ly2 = (line.bottom + 1).coerceIn(0, bh - 1)
            addBgPixel(lx1, ly1)
            addBgPixel(lx2, ly1)
            addBgPixel(lx1, ly2)
            addBgPixel(lx2, ly2)
        }

        val (bgColor, uniformityRatio) = findDominantColor(bgSamples, bgCount)
        val isUniform = uniformityRatio >= 0.54f

        // 2. Amostrar pixels de tinta (texto) dentro das linhas
        val inkBuckets = HashMap<Int, ColorBucket>(32)
        var bestInkBucket: ColorBucket? = null
        val targetLines = if (lineBoxes.isNotEmpty()) lineBoxes else listOf(box)

        for (line in targetLines.take(8)) {
            val l = line.left.coerceIn(0, bw - 1)
            val r = line.right.coerceIn(0, bw - 1)
            val t = line.top.coerceIn(0, bh - 1)
            val b = line.bottom.coerceIn(0, bh - 1)
            if (r - l < 2 || b - t < 2) continue

            val sx = max(1, (r - l) / 24)
            val sy = max(1, (b - t) / 6)

            var py = t + sy / 2
            while (py <= b) {
                var px = l + sx / 2
                while (px <= r) {
                    val p = bitmap.getPixel(px, py)
                    val dist = colorDistance(p, bgColor)
                    if (dist >= 65) {
                        val key = quantizeKey(p, shift = 5)
                        val bucket = inkBuckets.getOrPut(key) { ColorBucket() }
                        bucket.add(Color.red(p), Color.green(p), Color.blue(p))
                        val currentBest = bestInkBucket
                        if (currentBest == null || bucket.count > currentBest.count) {
                            bestInkBucket = bucket
                        }
                    }
                    px += sx
                }
                py += sy
            }
        }

        var textColor = bestInkBucket?.averageColor() ?: defaultHighContrastText(bgColor)

        // Garante leitura nítida (contraste WCAG mínimo >= 4.8)
        if (contrastRatio(textColor, bgColor) < 4.8) {
            textColor = defaultHighContrastText(bgColor)
        }

        val outlineColor = if (!isUniform) {
            if (relativeLuminance(textColor) > 0.5) {
                Color.argb(210, 14, 14, 18)
            } else {
                Color.argb(220, 250, 250, 252)
            }
        } else {
            null
        }

        return SampledStyle(
            backgroundColor = bgColor,
            textColor = textColor,
            isUniformBackground = isUniform,
            outlineColor = outlineColor
        )
    }

    private fun findDominantColor(samples: IntArray, count: Int): Pair<Int, Float> {
        if (count == 0) return Color.WHITE to 1f
        val buckets = HashMap<Int, ColorBucket>(32)
        var best: ColorBucket? = null

        for (i in 0 until count) {
            val c = samples[i]
            val key = quantizeKey(c, shift = 4) // 16 níveis por canal
            val bucket = buckets.getOrPut(key) { ColorBucket() }
            bucket.add(Color.red(c), Color.green(c), Color.blue(c))
            val currentBest = best
            if (currentBest == null || bucket.count > currentBest.count) {
                best = bucket
            }
        }

        val dominant = best?.averageColor() ?: Color.WHITE
        var closeCount = 0
        for (i in 0 until count) {
            if (colorDistance(samples[i], dominant) <= 42) {
                closeCount++
            }
        }
        val uniformity = closeCount.toFloat() / count.toFloat()
        return dominant to uniformity
    }

    private fun quantizeKey(color: Int, shift: Int): Int {
        val r = Color.red(color) shr shift
        val g = Color.green(color) shr shift
        val b = Color.blue(color) shr shift
        return (r shl 16) or (g shl 8) or b
    }

    fun colorDistance(c1: Int, c2: Int): Int {
        val dr = abs(Color.red(c1) - Color.red(c2))
        val dg = abs(Color.green(c1) - Color.green(c2))
        val db = abs(Color.blue(c1) - Color.blue(c2))
        return (dr * 3 + dg * 4 + db * 2) / 3
    }

    fun relativeLuminance(color: Int): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(Color.red(color)) +
            0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
    }

    fun contrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val hi = max(l1, l2)
        val lo = min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun defaultHighContrastText(bgColor: Int): Int {
        return if (relativeLuminance(bgColor) > 0.42) {
            Color.rgb(20, 20, 24)
        } else {
            Color.rgb(246, 246, 250)
        }
    }
}
