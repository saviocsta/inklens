package com.saviocsta.inklens.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.saviocsta.inklens.R
import com.saviocsta.inklens.model.TranslatedRegion
import kotlin.math.max
import kotlin.math.min

/**
 * Desenha os textos traduzidos diretamente sobre os balões de manhwa e páginas web,
 * apagando apenas as linhas originais com a cor exata do fundo e ajustando a fonte
 * automaticamente para parecer o texto original da imagem.
 */
class TranslationOverlayView(context: Context) : View(context) {

    private data class PreparedRegion(
        val region: TranslatedRegion,
        val drawBox: RectF,
        val lineEraseRects: List<RectF>,
        val textLayout: StaticLayout,
        val strokeLayout: StaticLayout?,
        val textOriginX: Float,
        val textOriginY: Float,
        val fillPaint: Paint,
        val featherPaint: Paint
    )

    private val density = resources.displayMetrics.density

    private val comicTypeface: Typeface by lazy {
        ResourcesCompat.getFont(context, R.font.comic_neue_bold)
            ?: Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private val webTypeface: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val webBoldTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private var rawRegions: List<TranslatedRegion> = emptyList()
    private var preparedRegions: List<PreparedRegion> = emptyList()
    private var lastLayoutWidth: Int = 0
    private var lastLayoutHeight: Int = 0
    private val windowLocation = IntArray(2)

    var inspectMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var temporarilyShowOriginal: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onRegionTapped: ((TranslatedRegion) -> Unit)? = null
    var onEmptyTappedInInspectMode: (() -> Unit)? = null

    private val inspectBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(215, 56, 189, 248) // Sky 400
        strokeWidth = 2f * density
    }

    private val inspectFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(28, 56, 189, 248)
    }

    fun setRegions(regions: List<TranslatedRegion>) {
        rawRegions = regions
        temporarilyShowOriginal = false
        prepareAllRegions(width, height)
        if (regions.isNotEmpty()) {
            alpha = 0f
            visibility = VISIBLE
            animate().alpha(1f).setDuration(110L).start()
        } else {
            animate().cancel()
            alpha = 1f
            visibility = GONE
        }
        invalidate()
    }

    fun clearRegions() {
        rawRegions = emptyList()
        preparedRegions = emptyList()
        temporarilyShowOriginal = false
        animate().cancel()
        visibility = GONE
        invalidate()
    }

    fun hasRegions(): Boolean = rawRegions.isNotEmpty()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != lastLayoutWidth || h != lastLayoutHeight) {
            prepareAllRegions(w, h)
        }
    }

    private fun prepareAllRegions(viewW: Int, viewH: Int) {
        val w = if (viewW > 0) viewW else resources.displayMetrics.widthPixels
        val h = if (viewH > 0) viewH else resources.displayMetrics.heightPixels
        lastLayoutWidth = w
        lastLayoutHeight = h

        if (rawRegions.isEmpty()) {
            preparedRegions = emptyList()
            return
        }

        val edgeMargin = 6f * density
        val linePadX = 3.5f * density
        val linePadY = 2.5f * density

        preparedRegions = rawRegions.map { region ->
            val src = region.boundingBox
            val drawBox = computeOptimalDrawBox(region, src, w, h, edgeMargin)

            val eraseRects = region.lineBoxes.map { lr ->
                RectF(
                    (lr.left - linePadX).coerceAtLeast(0f),
                    (lr.top - linePadY).coerceAtLeast(0f),
                    (lr.right + linePadX).coerceAtMost(w.toFloat()),
                    (lr.bottom + linePadY).coerceAtMost(h.toFloat())
                )
            }

            val typeface = when {
                region.isComicBubble -> comicTypeface
                region.estimatedLineHeightPx > 22f * density -> webBoldTypeface
                else -> webTypeface
            }

            val alignment = if (region.isComicBubble) {
                Layout.Alignment.ALIGN_CENTER
            } else {
                Layout.Alignment.ALIGN_NORMAL
            }

            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = region.style.textColor
                this.typeface = typeface
                isFakeBoldText = region.isComicBubble && typeface != comicTypeface
            }

            val innerPadX = (if (region.isComicBubble) 4f else 2f) * density
            val innerPadY = 2f * density
            val availW = (drawBox.width() - innerPadX * 2f).toInt().coerceAtLeast((28f * density).toInt())
            val availH = (drawBox.height() - innerPadY * 2f).coerceAtLeast(16f * density)

            val minSpPx = spToPx(if (region.isComicBubble) 9.5f else 10f)
            val maxSpPx = min(
                spToPx(30f),
                max(minSpPx + 2f, region.estimatedLineHeightPx * (if (region.isComicBubble) 0.88f else 0.86f))
            )

            val layout = fitTextLayout(
                text = region.translatedText,
                paint = textPaint,
                maxWidth = availW,
                maxHeight = availH,
                minTextSize = minSpPx,
                maxTextSize = maxSpPx,
                alignment = alignment
            )

            // Se o texto final ainda ultrapassou levemente a altura (frases muito longas em balão pequeno),
            // expandimos suavemente o drawBox verticalmente mantendo-o centralizado.
            val finalDrawBox = RectF(drawBox)
            val neededH = layout.height + innerPadY * 2f
            if (neededH > finalDrawBox.height()) {
                val extra = (neededH - finalDrawBox.height()) / 2f
                finalDrawBox.top = (finalDrawBox.top - extra).coerceAtLeast(edgeMargin)
                finalDrawBox.bottom = (finalDrawBox.bottom + extra).coerceAtMost(h - edgeMargin)
            }

            // Opcional: outline para texto sobre arte/ilustração não uniforme
            val strokeLayout = region.style.outlineColor?.let { outlineColor ->
                val strokePaint = TextPaint(textPaint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (textPaint.textSize * 0.14f).coerceIn(2f, 5f)
                    strokeJoin = Paint.Join.ROUND
                    color = outlineColor
                }
                buildStaticLayout(region.translatedText, strokePaint, availW, alignment)
            }

            val fillAlpha = if (region.style.isUniformBackground) 255 else 212
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.argb(
                    fillAlpha,
                    Color.red(region.style.backgroundColor),
                    Color.green(region.style.backgroundColor),
                    Color.blue(region.style.backgroundColor)
                )
            }

            // Halo suave ao redor para misturar com o fundo do balão sem borda dura
            val featherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.argb(
                    if (region.style.isUniformBackground) 165 else 110,
                    Color.red(region.style.backgroundColor),
                    Color.green(region.style.backgroundColor),
                    Color.blue(region.style.backgroundColor)
                )
            }

            val textOriginX = finalDrawBox.left + innerPadX
            val textOriginY = finalDrawBox.top + ((finalDrawBox.height() - layout.height) / 2f).coerceAtLeast(0f)

            PreparedRegion(
                region = region,
                drawBox = finalDrawBox,
                lineEraseRects = eraseRects,
                textLayout = layout,
                strokeLayout = strokeLayout,
                textOriginX = textOriginX,
                textOriginY = textOriginY,
                fillPaint = fillPaint,
                featherPaint = featherPaint
            )
        }
    }

    private fun computeOptimalDrawBox(
        region: TranslatedRegion,
        src: Rect,
        screenW: Int,
        screenH: Int,
        edgeMargin: Float
    ): RectF {
        val left: Float
        val right: Float
        val top: Float
        val bottom: Float

        if (region.isVerticalSource || (region.isComicBubble && src.width() < region.estimatedLineHeightPx * 2.6f)) {
            // Texto vertical (mangá JA/ZH) -> converte para caixa horizontal confortável centrada no balão
            val targetW = min(
                screenW * 0.48f,
                max(src.width() * 2.4f, max(src.height() * 0.80f, 110f * density))
            )
            val cx = src.exactCenterX()
            left = (cx - targetW / 2f).coerceAtLeast(edgeMargin)
            right = (left + targetW).coerceAtMost(screenW - edgeMargin)
            val padY = 4f * density
            top = (src.top - padY).coerceAtLeast(edgeMargin)
            bottom = (src.bottom + padY).coerceAtMost(screenH - edgeMargin)
        } else if (region.isComicBubble) {
            // Balão horizontal de manhwa: pequeno respiro proporcional para acomodar português sem vazar do balão
            val extraW = min(14f * density, src.width() * 0.08f)
            val extraH = min(8f * density, src.height() * 0.08f)
            left = (src.left - extraW).coerceAtLeast(edgeMargin)
            right = (src.right + extraW).coerceAtMost(screenW - edgeMargin)
            top = (src.top - extraH).coerceAtLeast(edgeMargin)
            bottom = (src.bottom + extraH).coerceAtMost(screenH - edgeMargin)
        } else {
            // Página web / parágrafo largo: preserva alinhamento exato da coluna original
            val padX = 3f * density
            val padY = 2f * density
            left = (src.left - padX).coerceAtLeast(edgeMargin)
            right = (src.right + padX + 6f * density).coerceAtMost(screenW - edgeMargin)
            top = (src.top - padY).coerceAtLeast(edgeMargin)
            bottom = (src.bottom + padY).coerceAtMost(screenH - edgeMargin)
        }

        return RectF(left, top, max(right, left + 24f * density), max(bottom, top + 16f * density))
    }

    private fun fitTextLayout(
        text: String,
        paint: TextPaint,
        maxWidth: Int,
        maxHeight: Float,
        minTextSize: Float,
        maxTextSize: Float,
        alignment: Layout.Alignment
    ): StaticLayout {
        var lo = minTextSize
        var hi = maxTextSize
        var bestSize = minTextSize

        // 8 iterações de busca binária -> precisão < 0.2px em < 0.5ms!
        repeat(8) {
            val mid = (lo + hi) * 0.5f
            paint.textSize = mid
            val candidate = buildStaticLayout(text, paint, maxWidth, alignment)
            if (candidate.height <= maxHeight * 1.06f) {
                bestSize = mid
                lo = mid
            } else {
                hi = mid
            }
        }

        paint.textSize = bestSize
        return buildStaticLayout(text, paint, maxWidth, alignment)
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: Layout.Alignment
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(alignment)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.04f)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setUseBoundsForWidth(false)
                }
            }
            .build()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (temporarilyShowOriginal || preparedRegions.isEmpty()) return

        getLocationOnScreen(windowLocation)
        val shiftX = -windowLocation[0].toFloat()
        val shiftY = -windowLocation[1].toFloat()

        canvas.save()
        if (shiftX != 0f || shiftY != 0f) {
            canvas.translate(shiftX, shiftY)
        }

        val cornerRadius = 6f * density
        val lineRadius = 4f * density
        val featherExpand = 2.5f * density
        val tempRect = RectF()

        for (item in preparedRegions) {
            // 1. Apagamento cirúrgico linha-a-linha do texto original (protege bordas curvas do balão)
            for (lr in item.lineEraseRects) {
                tempRect.set(
                    lr.left - featherExpand,
                    lr.top - featherExpand,
                    lr.right + featherExpand,
                    lr.bottom + featherExpand
                )
                canvas.drawRoundRect(tempRect, lineRadius + 2f, lineRadius + 2f, item.featherPaint)
                canvas.drawRoundRect(lr, lineRadius, lineRadius, item.fillPaint)
            }

            // 2. Base limpa sob o texto traduzido (com halo suave para fusão natural)
            val textBounds = RectF(
                item.textOriginX - 3f * density,
                item.textOriginY - 2f * density,
                item.textOriginX + item.textLayout.width + 3f * density,
                item.textOriginY + item.textLayout.height + 2f * density
            )
            // Em balões uniformes, limita o patch ao interior útil do balão ou texto traduzido
            val patchRect = if (item.region.style.isUniformBackground && item.region.isComicBubble) {
                textBounds
            } else {
                item.drawBox
            }

            tempRect.set(
                patchRect.left - featherExpand,
                patchRect.top - featherExpand,
                patchRect.right + featherExpand,
                patchRect.bottom + featherExpand
            )
            canvas.drawRoundRect(tempRect, cornerRadius + 2f, cornerRadius + 2f, item.featherPaint)
            canvas.drawRoundRect(patchRect, cornerRadius, cornerRadius, item.fillPaint)

            // 3. Texto traduzido (com contorno opcional quando sobre ilustração)
            canvas.save()
            canvas.translate(item.textOriginX, item.textOriginY)
            item.strokeLayout?.draw(canvas)
            item.textLayout.draw(canvas)
            canvas.restore()

            // 4. Destaque discreto somente quando no modo Inspecionar / Copiar
            if (inspectMode) {
                canvas.drawRoundRect(item.drawBox, cornerRadius, cornerRadius, inspectFillPaint)
                canvas.drawRoundRect(item.drawBox, cornerRadius, cornerRadius, inspectBorderPaint)
            }
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!inspectMode) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                getLocationOnScreen(windowLocation)
                val x = event.x + windowLocation[0]
                val y = event.y + windowLocation[1]
                val hit = preparedRegions.firstOrNull { it.drawBox.contains(x, y) }
                if (hit != null) {
                    onRegionTapped?.invoke(hit.region)
                } else {
                    onEmptyTappedInInspectMode?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_DOWN -> return true
        }
        return super.onTouchEvent(event)
    }

    private fun spToPx(sp: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
    }
}
