package com.saviocsta.inklens.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.saviocsta.inklens.data.PreferencesRepository
import com.saviocsta.inklens.engine.TranslationPipeline
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SourceLanguage
import com.saviocsta.inklens.overlay.FloatingBubbleController
import com.saviocsta.inklens.overlay.SelectionOverlayView
import com.saviocsta.inklens.overlay.TranslationOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Serviço de Acessibilidade do InkLens:
 * - Captura a tela instantaneamente (API 30+) sem pedir diálogo de gravação de tela
 * - Gerencia o overlay pass-through que substitui texto no lugar
 * - Suporta modo seleção de área (Circule para Pesquisar)
 * - Detecta scroll para limpar traduções antigas e opcionalmente auto-traduzir ao parar de rolar
 */
class InkLensAccessibilityService : AccessibilityService(), FloatingBubbleController.Callbacks {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var pipeline: TranslationPipeline
    private lateinit var bubbleController: FloatingBubbleController

    private var translationOverlay: TranslationOverlayView? = null
    private var translationOverlayParams: WindowManager.LayoutParams? = null
    private var selectionOverlay: SelectionOverlayView? = null
    private var touchWatcherView: View? = null

    private var activeTranslateJob: Job? = null
    private var scrollDebounceJob: Job? = null
    private var outsideTouchCheckJob: Job? = null

    private var lastScreenshotTimestampMs: Long = 0L
    private var lastScreenTouchMs: Long = 0L
    private var isInspectMode: Boolean = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefsRepo = PreferencesRepository.getInstance(this)
        pipeline = TranslationPipeline()
        bubbleController = FloatingBubbleController(this, windowManager, this)

        ensureTranslationOverlayAttached()

        // Observa mudanças de preferências em tempo real
        serviceScope.launch {
            prefsRepo.state.collectLatest { prefs ->
                if (prefs.floatingEnabled) {
                    bubbleController.show(prefs)
                    pipeline.warmup(prefs.sourceLanguage)
                    syncTouchWatcher()
                } else {
                    clearOverlayInternal()
                    dismissSelectionOverlay()
                    removeTouchWatcher()
                    bubbleController.hide()
                }
                InkLensTileService.requestSync(this@InkLensAccessibilityService)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Ignora eventos gerados pelo próprio InkLens ou SystemUI
        if (pkg == packageName || pkg == "com.android.systemui") return

        val prefs = prefsRepo.current
        if (!prefs.floatingEnabled || !bubbleController.isShowing()) return
        if (selectionOverlay != null || isInspectMode) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // Limpa instantaneamente o texto traduzido assim que o manhwa/página começa a rolar
                if (prefs.hideOnTouchOrScroll && translationOverlay?.hasRegions() == true) {
                    clearOverlayInternal()
                }
                if (prefs.autoTranslateOnScroll) {
                    scheduleAutoTranslateAfterScroll(prefs.scrollDebounceMs)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // Em navegadores (Chrome/WebView) e leitores customizados, o scroll dispara
                // CONTENT_CHANGED enquanto a página desliza. Vinculamos ao toque recente (< 2.5s)
                // para não reagir a anúncios ou relógio quando o usuário está lendo parado.
                val recentlyTouched = (SystemClock.elapsedRealtime() - lastScreenTouchMs) <= RECENT_TOUCH_WINDOW_MS
                if (recentlyTouched) {
                    if (prefs.hideOnTouchOrScroll && translationOverlay?.hasRegions() == true) {
                        clearOverlayInternal()
                    }
                    if (prefs.autoTranslateOnScroll) {
                        scheduleAutoTranslateAfterScroll(prefs.scrollDebounceMs)
                    }
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                scrollDebounceJob?.cancel()
                if (translationOverlay?.hasRegions() == true) {
                    clearOverlayInternal()
                }
            }
        }
    }

    override fun onInterrupt() {
        clearOverlayInternal()
    }

    override fun onDestroy() {
        super.onDestroy()
        _isConnected.value = false
        instanceRef = null

        scrollDebounceJob?.cancel()
        outsideTouchCheckJob?.cancel()
        activeTranslateJob?.cancel()
        removeTouchWatcher()
        dismissSelectionOverlay()
        bubbleController.hide()
        translationOverlay?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        translationOverlay = null
        pipeline.close()
        serviceScope.cancel()
        InkLensTileService.requestSync(this)
    }

    // --- Callbacks da bolha flutuante ---

    override fun onBubbleTap() {
        if (selectionOverlay != null) {
            dismissSelectionOverlay()
            return
        }
        if (isInspectMode) {
            setInspectMode(false)
            return
        }
        if (translationOverlay?.hasRegions() == true) {
            clearOverlayInternal()
        } else {
            triggerTranslation(cropRect = null)
        }
    }

    override fun onForceTranslate() {
        setInspectMode(false)
        dismissSelectionOverlay()
        triggerTranslation(cropRect = null)
    }

    override fun onStartAreaSelection() {
        setInspectMode(false)
        clearOverlayInternal()
        showSelectionOverlay()
    }

    override fun onToggleAutoScroll() {
        val next = !prefsRepo.current.autoTranslateOnScroll
        prefsRepo.update { it.copy(autoTranslateOnScroll = next) }
        bubbleController.showStatusToast(
            if (next) "Auto-tradução ao rolar ativada" else "Auto-tradução ao rolar desativada"
        )
    }

    override fun onToggleInspectMode() {
        if (translationOverlay?.hasRegions() != true) {
            bubbleController.showStatusToast("Traduza a tela primeiro para copiar textos")
            return
        }
        setInspectMode(!isInspectMode)
        if (isInspectMode) {
            bubbleController.showStatusToast("Toque em qualquer balão para copiar ou ver original", 2400L)
        }
    }

    override fun onSelectLanguage(language: SourceLanguage) {
        prefsRepo.update { it.copy(sourceLanguage = language) }
        bubbleController.showStatusToast("Idioma: ${language.displayName} → Português")
        // Se já havia tradução na tela, retraduz automaticamente no novo idioma
        if (translationOverlay?.hasRegions() == true) {
            triggerTranslation(cropRect = null)
        }
    }

    override fun onSelectRenderStyle(style: RenderStyle) {
        prefsRepo.update { it.copy(renderStyle = style) }
        bubbleController.showStatusToast("Estilo: ${style.displayName}")
        if (translationOverlay?.hasRegions() == true) {
            triggerTranslation(cropRect = null)
        }
    }

    override fun onHideBubbleRequested() {
        prefsRepo.update { it.copy(floatingEnabled = false) }
    }

    override fun onBubblePositionChanged(edgeRight: Boolean, yFraction: Float) {
        prefsRepo.update { it.copy(bubbleEdgeRight = edgeRight, bubbleYFraction = yFraction) }
    }

    // --- Fluxo principal de captura e tradução ---

    private fun scheduleAutoTranslateAfterScroll(debounceMs: Long) {
        scrollDebounceJob?.cancel()
        scrollDebounceJob = serviceScope.launch {
            delay(debounceMs)
            if (prefsRepo.current.floatingEnabled &&
                prefsRepo.current.autoTranslateOnScroll &&
                selectionOverlay == null &&
                !isInspectMode
            ) {
                triggerTranslation(cropRect = null, silentEmpty = true)
            }
        }
    }

    fun triggerTranslation(cropRect: Rect? = null, silentEmpty: Boolean = false) {
        scrollDebounceJob?.cancel()
        activeTranslateJob?.cancel()

        activeTranslateJob = serviceScope.launch {
            val prefs = prefsRepo.current
            bubbleController.updateRuntimeState(busy = true)

            val bubbleRect = bubbleController.getBubbleScreenRect()
            val screenshot = captureCleanScreen()

            if (screenshot == null) {
                bubbleController.updateRuntimeState(busy = false)
                if (!silentEmpty) {
                    bubbleController.showStatusToast("Não foi possível capturar a tela agora")
                }
                return@launch
            }

            try {
                val result = pipeline.translateBitmap(
                    screenBitmap = screenshot,
                    prefs = prefs,
                    cropRect = cropRect,
                    excludeScreenRect = bubbleRect,
                    onDownloadingModel = { msg ->
                        serviceScope.launch {
                            bubbleController.showStatusToast(msg, 3500L)
                        }
                    }
                )

                if (result.regions.isNotEmpty()) {
                    ensureTranslationOverlayAttached()
                    translationOverlay?.setRegions(result.regions)
                    bubbleController.updateRuntimeState(busy = false, hasOverlay = true)
                    _lastElapsedMs.value = result.elapsedMs
                    syncTouchWatcher()
                } else {
                    clearOverlayInternal()
                    bubbleController.updateRuntimeState(busy = false, hasOverlay = false)
                    if (!silentEmpty && result.statusMessage != null) {
                        bubbleController.showStatusToast(result.statusMessage)
                    }
                }
            } finally {
                if (!screenshot.isRecycled) {
                    screenshot.recycle()
                }
            }
        }
    }

    private suspend fun captureCleanScreen(): Bitmap? {
        // Respeita o limite de intervalo mínimo de takeScreenshot do Android (~1000ms)
        val elapsedSinceLast = SystemClock.elapsedRealtime() - lastScreenshotTimestampMs
        if (elapsedSinceLast in 0 until MIN_SCREENSHOT_INTERVAL_MS) {
            delay(MIN_SCREENSHOT_INTERVAL_MS - elapsedSinceLast)
        }

        // Esconde temporariamente nossas janelas para capturar a tela original limpa
        val overlayWasVisible = translationOverlay?.visibility == android.view.View.VISIBLE
        if (overlayWasVisible) {
            translationOverlay?.visibility = android.view.View.INVISIBLE
        }
        bubbleController.setBubbleTemporarilyHidden(true)
        delay(45L)

        var captured = takeScreenshotOnce()

        // Retry único caso o sistema reporte intervalo curto
        if (captured.errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            delay(380L)
            captured = takeScreenshotOnce()
        }

        lastScreenshotTimestampMs = SystemClock.elapsedRealtime()
        bubbleController.setBubbleTemporarilyHidden(false)

        if (captured.bitmap == null && overlayWasVisible) {
            translationOverlay?.visibility = android.view.View.VISIBLE
        }
        return captured.bitmap
    }

    private data class ScreenshotAttempt(val bitmap: Bitmap?, val errorCode: Int = 0)

    private suspend fun takeScreenshotOnce(): ScreenshotAttempt =
        suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val softwareBitmap = try {
                                val hw = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                hw?.copy(Bitmap.Config.ARGB_8888, false)
                            } catch (_: Throwable) {
                                null
                            } finally {
                                runCatching { buffer.close() }
                            }
                            if (cont.isActive) {
                                cont.resume(ScreenshotAttempt(softwareBitmap, 0))
                            } else {
                                softwareBitmap?.recycle()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) {
                                cont.resume(ScreenshotAttempt(null, errorCode))
                            }
                        }
                    }
                )
            } catch (_: Throwable) {
                if (cont.isActive) {
                    cont.resume(ScreenshotAttempt(null, -1))
                }
            }
        }

    // --- Overlays ---

    private fun ensureTranslationOverlayAttached() {
        if (translationOverlay != null) return

        val view = TranslationOverlayView(this).apply {
            visibility = android.view.View.GONE
            onRegionTapped = { region ->
                bubbleController.showRegionInspectCard(region)
            }
            onEmptyTappedInInspectMode = {
                setInspectMode(false)
            }
        }

        val params = buildFullscreenOverlayParams(touchable = false)
        runCatching {
            windowManager.addView(view, params)
            translationOverlay = view
            translationOverlayParams = params
        }
    }

    private fun setInspectMode(enabled: Boolean) {
        isInspectMode = enabled
        val view = translationOverlay
        val params = translationOverlayParams
        if (view != null && params != null) {
            view.inspectMode = enabled
            params.flags = if (enabled) {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            }
            runCatching { windowManager.updateViewLayout(view, params) }
        }
        if (!enabled) {
            bubbleController.dismissInspectCard()
        }
        bubbleController.updateRuntimeState(inspect = enabled)
        syncTouchWatcher()
    }

    private fun clearOverlayInternal() {
        isInspectMode = false
        bubbleController.dismissInspectCard()
        translationOverlay?.let { v ->
            v.inspectMode = false
            v.clearRegions()
            translationOverlayParams?.let { p ->
                p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                runCatching { windowManager.updateViewLayout(v, p) }
            }
        }
        bubbleController.updateRuntimeState(hasOverlay = false, inspect = false)
        syncTouchWatcher()
    }

    private fun showSelectionOverlay() {
        if (selectionOverlay != null) return

        val view = SelectionOverlayView(this).apply {
            onAreaSelected = { rect ->
                dismissSelectionOverlay()
                triggerTranslation(cropRect = rect)
            }
            onCancelled = {
                dismissSelectionOverlay()
            }
        }

        val params = buildFullscreenOverlayParams(touchable = true)
        runCatching {
            windowManager.addView(view, params)
            selectionOverlay = view
        }
        syncTouchWatcher()
    }

    private fun dismissSelectionOverlay() {
        selectionOverlay?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        selectionOverlay = null
        syncTouchWatcher()
    }

    /**
     * Mantém uma micro-janela transparente (1x1 px em 0,0) com FLAG_WATCH_OUTSIDE_TOUCH
     * apenas quando há tradução na tela ou Auto-Scroll ativo.
     * Isso permite detectar instantaneamente (0ms) quando o usuário encosta o dedo
     * para rolar em QUALQUER app (Chrome, WebView, Mihon, Webtoon, etc.) sem bloquear o gesto.
     */
    private fun syncTouchWatcher() {
        val prefs = prefsRepo.current
        val shouldWatch = prefs.floatingEnabled &&
            bubbleController.isShowing() &&
            selectionOverlay == null &&
            !isInspectMode &&
            ((prefs.hideOnTouchOrScroll && translationOverlay?.hasRegions() == true) ||
                prefs.autoTranslateOnScroll)

        if (shouldWatch) {
            if (touchWatcherView == null) {
                val watcher = View(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnTouchListener { _, event ->
                        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                            onOutsideScreenTouched()
                        }
                        false
                    }
                }
                val params = WindowManager.LayoutParams(
                    1,
                    1,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                }
                runCatching {
                    windowManager.addView(watcher, params)
                    touchWatcherView = watcher
                }
            }
        } else {
            removeTouchWatcher()
        }
    }

    private fun removeTouchWatcher() {
        outsideTouchCheckJob?.cancel()
        touchWatcherView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        touchWatcherView = null
    }

    private fun onOutsideScreenTouched() {
        lastScreenTouchMs = SystemClock.elapsedRealtime()
        outsideTouchCheckJob?.cancel()
        outsideTouchCheckJob = serviceScope.launch {
            // Pequena margem (45ms) para verificar se o toque foi na própria bolha/menu do InkLens
            delay(45L)
            if (bubbleController.isInteractingWithOwnUi() ||
                selectionOverlay != null ||
                isInspectMode
            ) {
                return@launch
            }

            val prefs = prefsRepo.current
            if (prefs.hideOnTouchOrScroll && translationOverlay?.hasRegions() == true) {
                clearOverlayInternal()
            }
            if (prefs.autoTranslateOnScroll) {
                scheduleAutoTranslateAfterScroll(maxOf(prefs.scrollDebounceMs, 750L))
            }
        }
    }

    private fun buildFullscreenOverlayParams(touchable: Boolean): WindowManager.LayoutParams {
        val flags = if (touchable) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    companion object {
        private const val MIN_SCREENSHOT_INTERVAL_MS = 1050L
        private const val RECENT_TOUCH_WINDOW_MS = 2500L

        @Volatile
        private var instanceRef: WeakReference<InkLensAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastElapsedMs = MutableStateFlow<Long?>(null)
        val lastElapsedMs: StateFlow<Long?> = _lastElapsedMs.asStateFlow()

        fun triggerTranslateNow() {
            instanceRef?.get()?.triggerTranslation(cropRect = null)
        }

        fun triggerAreaSelectionNow() {
            instanceRef?.get()?.onStartAreaSelection()
        }

        fun clearOverlayNow() {
            instanceRef?.get()?.clearOverlayInternal()
        }
    }
}
