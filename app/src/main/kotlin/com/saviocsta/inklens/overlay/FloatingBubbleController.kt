package com.saviocsta.inklens.overlay

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.saviocsta.inklens.model.InkLensPreferences
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SourceLanguage
import com.saviocsta.inklens.model.TranslatedRegion
import kotlin.math.abs

/**
 * Controla a bolha flutuante discreta, o menu rápido compacto, o card de cópia/original
 * e o banner discreto de status usando TYPE_ACCESSIBILITY_OVERLAY.
 */
class FloatingBubbleController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onBubbleTap()
        fun onForceTranslate()
        fun onStartAreaSelection()
        fun onToggleAutoScroll()
        fun onToggleInspectMode()
        fun onSelectLanguage(language: SourceLanguage)
        fun onSelectRenderStyle(style: RenderStyle)
        fun onHideBubbleRequested()
        fun onBubblePositionChanged(edgeRight: Boolean, yFraction: Float)
    }

    private val density = context.resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentPrefs = InkLensPreferences()
    private var isBusy = false
    private var hasTranslations = false
    private var isInspectMode = false
    private var isBubblePressed = false
    private var lastOwnTouchDownMs = 0L

    private var bubbleView: BubbleBadgeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var menuContainer: View? = null
    private var inspectCardContainer: View? = null
    private var statusToastView: TextView? = null

    private var hideToastRunnable: Runnable? = null

    fun isShowing(): Boolean = bubbleView != null

    /**
     * Indica se o usuário está tocando/interagindo com a própria bolha ou menus do InkLens,
     * evitando que o detector de toque externo oculte a tradução quando o toque for na bolha.
     */
    fun isInteractingWithOwnUi(): Boolean {
        return isBubblePressed ||
            menuContainer != null ||
            inspectCardContainer != null ||
            (SystemClock.elapsedRealtime() - lastOwnTouchDownMs) < 200L
    }

    fun show(prefs: InkLensPreferences) {
        currentPrefs = prefs
        if (bubbleView != null) {
            applyPreferences(prefs)
            return
        }

        val dm = context.resources.displayMetrics
        val sizePx = (prefs.bubbleSizeDp * density).toInt()
        val marginPx = (6 * density).toInt()

        val initialX = if (prefs.bubbleEdgeRight) dm.widthPixels - sizePx - marginPx else marginPx
        val initialY = (dm.heightPixels * prefs.bubbleYFraction).toInt()
            .coerceIn((64 * density).toInt(), (dm.heightPixels - sizePx - 80 * density).toInt().coerceAtLeast(100))

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val view = BubbleBadgeView(context).apply {
            alpha = prefs.bubbleOpacity
            updateVisualState(
                langLabel = prefs.sourceLanguage.shortLabel,
                autoScroll = prefs.autoTranslateOnScroll,
                hasOverlay = hasTranslations,
                busy = isBusy,
                inspect = isInspectMode
            )
            setOnTouchListener(BubbleTouchHandler(params, this))
        }

        runCatching {
            windowManager.addView(view, params)
            bubbleView = view
            bubbleParams = params
        }
    }

    fun hide() {
        dismissMenu()
        dismissInspectCard()
        dismissStatusToast()
        bubbleView?.let { v ->
            v.stopSpin()
            runCatching { windowManager.removeView(v) }
        }
        bubbleView = null
        bubbleParams = null
    }

    fun setBubbleTemporarilyHidden(hidden: Boolean) {
        bubbleView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        if (hidden) {
            dismissMenu()
        }
    }

    fun getBubbleScreenRect(): Rect? {
        val v = bubbleView ?: return null
        if (v.visibility != View.VISIBLE) return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    fun applyPreferences(prefs: InkLensPreferences) {
        currentPrefs = prefs
        val view = bubbleView ?: return
        val params = bubbleParams ?: return

        val newSizePx = (prefs.bubbleSizeDp * density).toInt()
        if (params.width != newSizePx || params.height != newSizePx) {
            params.width = newSizePx
            params.height = newSizePx
            val dm = context.resources.displayMetrics
            val marginPx = (6 * density).toInt()
            if (prefs.bubbleEdgeRight) {
                params.x = dm.widthPixels - newSizePx - marginPx
            }
            runCatching { windowManager.updateViewLayout(view, params) }
        }

        view.alpha = if (isBusy || hasTranslations) {
            (prefs.bubbleOpacity + 0.18f).coerceAtMost(1f)
        } else {
            prefs.bubbleOpacity
        }
        view.updateVisualState(
            langLabel = prefs.sourceLanguage.shortLabel,
            autoScroll = prefs.autoTranslateOnScroll,
            hasOverlay = hasTranslations,
            busy = isBusy,
            inspect = isInspectMode
        )
    }

    fun updateRuntimeState(
        busy: Boolean = isBusy,
        hasOverlay: Boolean = hasTranslations,
        inspect: Boolean = isInspectMode
    ) {
        isBusy = busy
        hasTranslations = hasOverlay
        isInspectMode = inspect
        applyPreferences(currentPrefs)
    }

    fun showStatusToast(message: String, durationMs: Long = 1800L) {
        hideToastRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissStatusToast()

        val pill = TextView(context).apply {
            text = message
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.argb(232, 15, 23, 42))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.argb(145, 56, 189, 248))
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(46)
        }

        runCatching {
            windowManager.addView(pill, params)
            statusToastView = pill
        }

        val r = Runnable { dismissStatusToast() }
        hideToastRunnable = r
        mainHandler.postDelayed(r, durationMs)
    }

    fun dismissStatusToast() {
        statusToastView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        statusToastView = null
    }

    fun showQuickMenu() {
        if (menuContainer != null) {
            dismissMenu()
            return
        }
        dismissInspectCard()

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(65, 0, 0, 0))
            setOnClickListener { dismissMenu() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.argb(245, 15, 23, 42))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.argb(150, 56, 189, 248))
            }
            // Consome toques dentro do card para não fechar o menu acidentalmente
            setOnClickListener { }
        }

        // Título compacto
        val title = TextView(context).apply {
            text = "InkLens • Controle Rápido"
            setTextColor(Color.rgb(186, 230, 253))
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(2), 0, dp(2), dp(10))
        }
        card.addView(title)

        // Linha 1 de ações principais
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row1.addView(createActionPill("Traduzir Tela", highlighted = false) {
            dismissMenu()
            callbacks.onForceTranslate()
        })
        row1.addView(spacerHorizontal(dp(8)))
        row1.addView(createActionPill("Circule / Área", highlighted = false) {
            dismissMenu()
            callbacks.onStartAreaSelection()
        })
        card.addView(row1)
        card.addView(spacerVertical(dp(8)))

        // Linha 2 de ações principais
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val autoLabel = if (currentPrefs.autoTranslateOnScroll) "Auto-Scroll: ON" else "Auto-Scroll: OFF"
        row2.addView(createActionPill(autoLabel, highlighted = currentPrefs.autoTranslateOnScroll) {
            dismissMenu()
            callbacks.onToggleAutoScroll()
        })
        row2.addView(spacerHorizontal(dp(8)))
        val inspectLabel = if (isInspectMode) "Sair de Copiar" else "Copiar / Original"
        row2.addView(createActionPill(inspectLabel, highlighted = isInspectMode) {
            dismissMenu()
            callbacks.onToggleInspectMode()
        })
        card.addView(row2)
        card.addView(spacerVertical(dp(12)))

        // Idiomas rápidos (1 toque)
        val langTitle = TextView(context).apply {
            text = "Idioma de origem → Português"
            setTextColor(Color.rgb(148, 163, 184))
            textSize = 11f
            setPadding(dp(2), 0, 0, dp(6))
        }
        card.addView(langTitle)

        val langRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((idx, lang) in SourceLanguage.entries.withIndex()) {
            if (idx > 0) langRow.addView(spacerHorizontal(dp(5)))
            val selected = currentPrefs.sourceLanguage == lang
            val chip = createMiniChip(lang.shortLabel, selected) {
                dismissMenu()
                callbacks.onSelectLanguage(lang)
            }
            langRow.addView(chip)
        }
        card.addView(langRow)
        card.addView(spacerVertical(dp(10)))

        // Estilo (Auto / Manhwa / Web)
        val styleTitle = TextView(context).apply {
            text = "Estilo de substituição"
            setTextColor(Color.rgb(148, 163, 184))
            textSize = 11f
            setPadding(dp(2), 0, 0, dp(6))
        }
        card.addView(styleTitle)

        val styleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((idx, st) in RenderStyle.entries.withIndex()) {
            if (idx > 0) styleRow.addView(spacerHorizontal(dp(6)))
            val selected = currentPrefs.renderStyle == st
            val shortName = when (st) {
                RenderStyle.AUTO -> "Auto"
                RenderStyle.MANHWA -> "Manhwa"
                RenderStyle.WEB -> "Web"
            }
            styleRow.addView(createMiniChip(shortName, selected) {
                dismissMenu()
                callbacks.onSelectRenderStyle(st)
            })
        }
        card.addView(styleRow)
        card.addView(spacerVertical(dp(12)))

        // Botão Ocultar Bolha
        val hideBtn = TextView(context).apply {
            text = "Ocultar bolha flutuante"
            setTextColor(Color.rgb(248, 113, 113))
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.argb(40, 248, 113, 113))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener {
                dismissMenu()
                callbacks.onHideBubbleRequested()
            }
        }
        card.addView(hideBtn)

        val cardParams = FrameLayout.LayoutParams(
            dp(274),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER
        }
        root.addView(card, cardParams)

        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        runCatching {
            windowManager.addView(root, overlayParams)
            menuContainer = root
        }
    }

    fun dismissMenu() {
        menuContainer?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        menuContainer = null
    }

    fun showRegionInspectCard(region: TranslatedRegion) {
        dismissInspectCard()

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(95, 0, 0, 0))
            setOnClickListener { dismissInspectCard() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.argb(248, 15, 23, 42))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.argb(170, 56, 189, 248))
            }
            setOnClickListener { }
        }

        val labelPt = TextView(context).apply {
            text = "Tradução (Português)"
            setTextColor(Color.rgb(56, 189, 248))
            textSize = 11.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val textPt = TextView(context).apply {
            text = region.translatedText
            setTextColor(Color.WHITE)
            textSize = 15.5f
            setPadding(0, dp(4), 0, dp(12))
        }

        val labelOrig = TextView(context).apply {
            text = "Texto original"
            setTextColor(Color.rgb(148, 163, 184))
            textSize = 11.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val textOrig = TextView(context).apply {
            text = region.originalText
            setTextColor(Color.rgb(203, 213, 225))
            textSize = 13.5f
            setPadding(0, dp(4), 0, dp(14))
        }

        val buttonsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        buttonsRow.addView(createActionPill("Copiar Tradução", highlighted = true) {
            copyToClipboard("InkLens Tradução", region.translatedText)
            dismissInspectCard()
            showStatusToast("Tradução copiada!")
        })
        buttonsRow.addView(spacerHorizontal(dp(8)))
        buttonsRow.addView(createActionPill("Copiar Original", highlighted = false) {
            copyToClipboard("InkLens Original", region.originalText)
            dismissInspectCard()
            showStatusToast("Original copiado!")
        })

        card.addView(labelPt)
        card.addView(textPt)
        card.addView(labelOrig)
        card.addView(textOrig)
        card.addView(buttonsRow)

        val cardParams = FrameLayout.LayoutParams(
            dp(304),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER
        }
        root.addView(card, cardParams)

        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        runCatching {
            windowManager.addView(root, overlayParams)
            inspectCardContainer = root
        }
    }

    fun dismissInspectCard() {
        inspectCardContainer?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        inspectCardContainer = null
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun createActionPill(
        label: String,
        highlighted: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(if (highlighted) Color.rgb(12, 18, 32) else Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            background = GradientDrawable().apply {
                setColor(
                    if (highlighted) Color.rgb(56, 189, 248) else Color.rgb(30, 41, 59)
                )
                cornerRadius = dp(11).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun createMiniChip(
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(if (selected) Color.rgb(12, 18, 32) else Color.rgb(226, 232, 240))
            textSize = 11.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(7), dp(4), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            background = GradientDrawable().apply {
                setColor(if (selected) Color.rgb(56, 189, 248) else Color.rgb(30, 41, 59))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun spacerHorizontal(widthPx: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun spacerVertical(heightPx: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, heightPx)
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private inner class BubbleTouchHandler(
        private val params: WindowManager.LayoutParams,
        private val view: BubbleBadgeView
    ) : View.OnTouchListener {

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0
        private var startY = 0
        private var downRawX = 0f
        private var downRawY = 0f
        private var dragging = false
        private var longPressTriggered = false

        private val longPressRunnable = Runnable {
            if (!dragging) {
                longPressTriggered = true
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showQuickMenu()
            }
        }

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isBubblePressed = true
                    lastOwnTouchDownMs = SystemClock.elapsedRealtime()
                    startX = params.x
                    startY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    longPressTriggered = false
                    mainHandler.postDelayed(longPressRunnable, 360L)
                    view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80L).start()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (dragging) {
                        val dm = context.resources.displayMetrics
                        params.x = (startX + dx).coerceIn(0, (dm.widthPixels - params.width).coerceAtLeast(0))
                        params.y = (startY + dy).coerceIn(dp(24), (dm.heightPixels - params.height - dp(24)).coerceAtLeast(dp(24)))
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isBubblePressed = false
                    lastOwnTouchDownMs = SystemClock.elapsedRealtime()
                    mainHandler.removeCallbacks(longPressRunnable)
                    view.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()

                    if (dragging) {
                        snapToNearestEdge(params, view)
                    } else if (!longPressTriggered && event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        callbacks.onBubbleTap()
                    }
                    return true
                }
            }
            return false
        }
    }

    private fun snapToNearestEdge(params: WindowManager.LayoutParams, view: View) {
        val dm = context.resources.displayMetrics
        val marginPx = dp(6)
        val centerX = params.x + params.width / 2
        val snapRight = centerX >= dm.widthPixels / 2
        val targetX = if (snapRight) dm.widthPixels - params.width - marginPx else marginPx

        val startX = params.x
        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 170L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                if (bubbleView != null) {
                    runCatching { windowManager.updateViewLayout(view, params) }
                }
            }
            start()
        }

        val yFraction = (params.y.toFloat() / dm.heightPixels.coerceAtLeast(1)).coerceIn(0.08f, 0.88f)
        callbacks.onBubblePositionChanged(snapRight, yFraction)
    }

    /**
     * Botão circular discreto desenhado em Canvas com indicador de idioma, auto-scroll e progresso.
     */
    private class BubbleBadgeView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density

        private var langLabel = "EN"
        private var autoScroll = false
        private var hasOverlay = false
        private var busy = false
        private var inspect = false
        private var spinAngle = 0f

        private var spinAnimator: ValueAnimator? = null

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(232, 15, 23, 42)
        }

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            color = Color.rgb(100, 116, 139)
        }

        private val spinnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * density
            strokeCap = Paint.Cap.ROUND
            color = Color.rgb(56, 189, 248)
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }

        private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(125, 211, 252)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.rgb(52, 211, 153) // Emerald 400
        }

        private val arcRect = RectF()

        fun updateVisualState(
            langLabel: String,
            autoScroll: Boolean,
            hasOverlay: Boolean,
            busy: Boolean,
            inspect: Boolean
        ) {
            this.langLabel = if (langLabel == "AUTO") "AT" else langLabel
            this.autoScroll = autoScroll
            this.hasOverlay = hasOverlay
            this.inspect = inspect
            val wasBusy = this.busy
            this.busy = busy

            borderPaint.color = when {
                inspect -> Color.rgb(250, 204, 21) // Amarelo suave no modo copiar
                hasOverlay -> Color.rgb(56, 189, 248) // Ciano ativo
                autoScroll -> Color.rgb(52, 211, 153) // Esmeralda auto-scroll
                else -> Color.argb(190, 148, 163, 184)
            }

            if (busy && !wasBusy) {
                startSpin()
            } else if (!busy && wasBusy) {
                stopSpin()
            }
            invalidate()
        }

        private fun startSpin() {
            spinAnimator?.cancel()
            spinAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 700L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    spinAngle = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopSpin() {
            spinAnimator?.cancel()
            spinAnimator = null
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 2.5f * density

            canvas.drawCircle(cx, cy, r, bgPaint)
            canvas.drawCircle(cx, cy, r, borderPaint)

            if (busy) {
                arcRect.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(arcRect, spinAngle, 110f, false, spinnerPaint)
            }

            textPaint.textSize = r * 0.62f
            subTextPaint.textSize = r * 0.36f

            val mainBaseline = cy + textPaint.textSize * 0.12f
            canvas.drawText(langLabel, cx, mainBaseline, textPaint)

            val subLabel = when {
                inspect -> "CPY"
                hasOverlay -> "PT"
                else -> "→PT"
            }
            canvas.drawText(subLabel, cx, cy + r * 0.56f, subTextPaint)

            // Pontinho verde discreto indicando Auto-Scroll ativo
            if (autoScroll) {
                canvas.drawCircle(cx + r * 0.66f, cy - r * 0.66f, 4.2f * density, dotPaint)
            }
        }
    }
}
