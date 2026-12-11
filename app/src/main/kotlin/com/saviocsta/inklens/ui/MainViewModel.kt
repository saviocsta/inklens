package com.saviocsta.inklens.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saviocsta.inklens.data.PreferencesRepository
import com.saviocsta.inklens.engine.ModelManager
import com.saviocsta.inklens.model.InkLensPreferences
import com.saviocsta.inklens.model.ModelDownloadState
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SourceLanguage
import com.saviocsta.inklens.service.InkLensAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val prefs: InkLensPreferences = InkLensPreferences(),
    val serviceConnected: Boolean = false,
    val lastElapsedMs: Long? = null,
    val modelStates: Map<String, ModelDownloadState> = emptyMap(),
    val isDownloadingAll: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = PreferencesRepository.getInstance(application)
    private val modelManager = ModelManager.getInstance()
    private val downloadingAll = MutableStateFlow(false)

    val uiState: StateFlow<MainUiState> = combine(
        prefsRepo.state,
        InkLensAccessibilityService.isConnected,
        InkLensAccessibilityService.lastElapsedMs,
        modelManager.states,
        downloadingAll
    ) { prefs, connected, elapsed, models, allBusy ->
        MainUiState(
            prefs = prefs,
            serviceConnected = connected,
            lastElapsedMs = elapsed,
            modelStates = models,
            isDownloadingAll = allBusy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(
            prefs = prefsRepo.current,
            serviceConnected = InkLensAccessibilityService.isConnected.value,
            lastElapsedMs = InkLensAccessibilityService.lastElapsedMs.value,
            modelStates = modelManager.states.value
        )
    )

    init {
        refreshModels()
    }

    fun refreshModels() {
        viewModelScope.launch {
            modelManager.refreshStates()
        }
    }

    fun setFloatingEnabled(enabled: Boolean) {
        prefsRepo.update { it.copy(floatingEnabled = enabled) }
    }

    fun selectLanguage(language: SourceLanguage) {
        prefsRepo.update { it.copy(sourceLanguage = language) }
    }

    fun selectRenderStyle(style: RenderStyle) {
        prefsRepo.update { it.copy(renderStyle = style) }
    }

    fun setHideOnTouchOrScroll(enabled: Boolean) {
        prefsRepo.update { it.copy(hideOnTouchOrScroll = enabled) }
    }

    fun setAutoScroll(enabled: Boolean) {
        prefsRepo.update { it.copy(autoTranslateOnScroll = enabled) }
    }

    fun setScrollDebounce(ms: Long) {
        prefsRepo.update { it.copy(scrollDebounceMs = ms) }
    }

    fun setBubbleOpacity(opacity: Float) {
        prefsRepo.update { it.copy(bubbleOpacity = opacity) }
    }

    fun setBubbleSizeDp(sizeDp: Int) {
        prefsRepo.update { it.copy(bubbleSizeDp = sizeDp) }
    }

    fun setSkipPortuguese(skip: Boolean) {
        prefsRepo.update { it.copy(skipPortuguese = skip) }
    }

    fun setPreserveAllCaps(preserve: Boolean) {
        prefsRepo.update { it.copy(preserveAllCaps = preserve) }
    }

    fun downloadLanguage(mlKitCode: String) {
        viewModelScope.launch {
            modelManager.downloadLanguage(mlKitCode, requireWifi = false)
        }
    }

    fun deleteLanguage(mlKitCode: String) {
        viewModelScope.launch {
            modelManager.deleteLanguage(mlKitCode)
        }
    }

    fun downloadAllModels() {
        if (downloadingAll.value) return
        viewModelScope.launch {
            downloadingAll.value = true
            try {
                modelManager.downloadAllSupported(requireWifi = false)
            } finally {
                downloadingAll.value = false
            }
        }
    }
}
