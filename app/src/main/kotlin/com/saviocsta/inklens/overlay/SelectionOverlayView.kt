package com.saviocsta.inklens.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Overlay interativo estilo "Circule para Pesquisar":
 * permite circular ou arrastar o dedo sobre qualquer balão ou parágrafo da tela
 * para traduzir apenas aquela região em ~100–200ms.
 */
class SelectionOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    var onAreaSelected: ((Rect) -> Unit)? = null
    var onCancelled: (() -> Unit)? = null

    private val strokePath = Path()
    private var isDrawing = false
    private var minX = Float.MAX_VALUE
    private var minY = Float.MAX_VALUE
    private var maxX = Float.MIN_VALUE
    private var maxY = Float.MIN_VALUE

    private val selectionRect = RectF()
    private val cancelButtonRect = RectF()

    private val scrimPaint = Paint().apply {
        color = Color.argb(115, 8, 12, 24)
        style = Paint.Style.FILL
    }

    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val glowBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(56, 189, 248)
    }

    private val fingerTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(230, 125, 211, 252)
    }

    private val hintPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(230, 17, 24, 39)
    }

    private val hintBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.argb(160, 56, 189, 248)
    }

    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }

    private val cancelPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 30, 41, 59)
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            val gradient = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    Color.rgb(56, 189, 248),
                    Color.rgb(129, 140, 248),
                    Color.rgb(52, 211, 153)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            glowBorderPaint.shader = gradient
            fingerTrailPaint.shader = gradient
        }
    }

    fun resetSelection() {
        isDrawing = false
        strokePath.reset()
        selectionRect.setEmpty()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Fundo escurecido suave
        canvas.drawRect(0f, 0f, w, h, scrimPaint)

        // Moldura luminosa sutil na borda da tela (visual estilo Circule para Pesquisar)
        val inset = 2f * density
        canvas.drawRoundRect(
            inset, inset, w - inset, h - inset,
            18f * density, 18f * density,
            glowBorderPaint
        )

        // Recorte claro onde o usuário está circulando/arrastando
        if (isDrawing && !selectionRect.isEmpty) {
            val r = 14f * density
            canvas.drawRoundRect(selectionRect, r, r, clearPaint)
            canvas.drawRoundRect(selectionRect, r, r, glowBorderPaint)
            canvas.drawPath(strokePath, fingerTrailPaint)
        }

        // Pílula de instrução no topo
        val topY = 54f * density
        val hintText = "Circule ou arraste sobre o texto para traduzir"
        val pillW = min(w - 32f * density, hintTextPaint.measureText(hintText) + 40f * density)
        val pillH = 38f * density
        val pillRect = RectF((w - pillW) / 2f, topY, (w + pillW) / 2f, topY + pillH)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, hintPillPaint)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, hintBorderPaint)
        canvas.drawText(
            hintText,
            w / 2f,
            pillRect.centerY() - (hintTextPaint.descent() + hintTextPaint.ascent()) / 2f,
            hintTextPaint
        )

        // Botão cancelar na parte inferior
        val cancelW = 130f * density
        val cancelH = 40f * density
        val bottomY = h - 76f * density
        cancelButtonRect.set((w - cancelW) / 2f, bottomY, (w + cancelW) / 2f, bottomY + cancelH)
        canvas.drawRoundRect(cancelButtonRect, cancelH / 2f, cancelH / 2f, cancelPillPaint)
        canvas.drawRoundRect(cancelButtonRect, cancelH / 2f, cancelH / 2f, hintBorderPaint)
        canvas.drawText(
            "✕  Cancelar",
            cancelButtonRect.centerX(),
            cancelButtonRect.centerY() - (hintTextPaint.descent() + hintTextPaint.ascent()) / 2f,
            hintTextPaint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (cancelButtonRect.contains(x, y)) {
                    resetSelection()
                    onCancelled?.invoke()
                    return true
                }
                isDrawing = true
                strokePath.reset()
                strokePath.moveTo(x, y)
                minX = x
                maxX = x
                minY = y
                maxY = y
                updateSelectionRect()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isDrawing) return false
                strokePath.lineTo(x, y)
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
                updateSelectionRect()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDrawing) return false
                isDrawing = false
                val loc = IntArray(2)
                getLocationOnScreen(loc)
                val pad = (10f * density).toInt()
                val rect = Rect(
                    (minX.toInt() - pad).coerceAtLeast(0) + loc[0],
                    (minY.toInt() - pad).coerceAtLeast(0) + loc[1],
                    (maxX.toInt() + pad).coerceAtMost(width) + loc[0],
                    (maxY.toInt() + pad).coerceAtMost(height) + loc[1]
                )
                resetSelection()

                val minSize = (28f * density).toInt()
                if (rect.width() >= minSize && rect.height() >= minSize) {
                    onAreaSelected?.invoke(rect)
                } else {
                    onCancelled?.invoke()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateSelectionRect() {
        val pad = 8f * density
        selectionRect.set(
            (minX - pad).coerceAtLeast(0f),
            (minY - pad).coerceAtLeast(0f),
            (maxX + pad).coerceAtMost(width.toFloat()),
            (maxY + pad).coerceAtMost(height.toFloat())
        )
    }
}
