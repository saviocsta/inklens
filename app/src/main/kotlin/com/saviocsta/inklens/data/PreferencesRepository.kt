package com.saviocsta.inklens.data

import android.content.Context
import android.content.SharedPreferences
import com.saviocsta.inklens.model.InkLensPreferences
import com.saviocsta.inklens.model.RenderStyle
import com.saviocsta.inklens.model.SourceLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PreferencesRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadFromDisk())
    val state: StateFlow<InkLensPreferences> = _state.asStateFlow()

    val current: InkLensPreferences
        get() = _state.value

    private fun loadFromDisk(): InkLensPreferences {
        return InkLensPreferences(
            sourceLanguage = SourceLanguage.fromNameOrDefault(
                prefs.getString(KEY_SOURCE_LANG, SourceLanguage.ENGLISH.name)
            ),
            renderStyle = RenderStyle.fromNameOrDefault(
                prefs.getString(KEY_RENDER_STYLE, RenderStyle.AUTO.name)
            ),
            hideOnTouchOrScroll = prefs.getBoolean(KEY_HIDE_ON_TOUCH_OR_SCROLL, true),
            autoTranslateOnScroll = prefs.getBoolean(KEY_AUTO_SCROLL, false),
            scrollDebounceMs = prefs.getLong(KEY_SCROLL_DEBOUNCE, 450L).coerceIn(250L, 1500L),
            bubbleOpacity = prefs.getFloat(KEY_BUBBLE_OPACITY, 0.78f).coerceIn(0.25f, 1.0f),
            bubbleSizeDp = prefs.getInt(KEY_BUBBLE_SIZE_DP, 46).coerceIn(38, 64),
            bubbleEdgeRight = prefs.getBoolean(KEY_BUBBLE_EDGE_RIGHT, true),
            bubbleYFraction = prefs.getFloat(KEY_BUBBLE_Y_FRACTION, 0.45f).coerceIn(0.08f, 0.88f),
            skipPortuguese = prefs.getBoolean(KEY_SKIP_PT, true),
            preserveAllCaps = prefs.getBoolean(KEY_PRESERVE_CAPS, false),
            floatingEnabled = prefs.getBoolean(KEY_FLOATING_ENABLED, false)
        )
    }

    fun update(transform: (InkLensPreferences) -> InkLensPreferences) {
        val updated = transform(_state.value)
        _state.value = updated
        prefs.edit()
            .putString(KEY_SOURCE_LANG, updated.sourceLanguage.name)
            .putString(KEY_RENDER_STYLE, updated.renderStyle.name)
            .putBoolean(KEY_HIDE_ON_TOUCH_OR_SCROLL, updated.hideOnTouchOrScroll)
            .putBoolean(KEY_AUTO_SCROLL, updated.autoTranslateOnScroll)
            .putLong(KEY_SCROLL_DEBOUNCE, updated.scrollDebounceMs)
            .putFloat(KEY_BUBBLE_OPACITY, updated.bubbleOpacity)
            .putInt(KEY_BUBBLE_SIZE_DP, updated.bubbleSizeDp)
            .putBoolean(KEY_BUBBLE_EDGE_RIGHT, updated.bubbleEdgeRight)
            .putFloat(KEY_BUBBLE_Y_FRACTION, updated.bubbleYFraction)
            .putBoolean(KEY_SKIP_PT, updated.skipPortuguese)
            .putBoolean(KEY_PRESERVE_CAPS, updated.preserveAllCaps)
            .putBoolean(KEY_FLOATING_ENABLED, updated.floatingEnabled)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "inklens_prefs"
        private const val KEY_SOURCE_LANG = "source_language"
        private const val KEY_RENDER_STYLE = "render_style"
        private const val KEY_HIDE_ON_TOUCH_OR_SCROLL = "hide_on_touch_or_scroll"
        private const val KEY_AUTO_SCROLL = "auto_translate_on_scroll"
        private const val KEY_SCROLL_DEBOUNCE = "scroll_debounce_ms"
        private const val KEY_BUBBLE_OPACITY = "bubble_opacity"
        private const val KEY_BUBBLE_SIZE_DP = "bubble_size_dp"
        private const val KEY_BUBBLE_EDGE_RIGHT = "bubble_edge_right"
        private const val KEY_BUBBLE_Y_FRACTION = "bubble_y_fraction"
        private const val KEY_SKIP_PT = "skip_portuguese"
        private const val KEY_PRESERVE_CAPS = "preserve_all_caps"
        private const val KEY_FLOATING_ENABLED = "floating_enabled"

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context).also { instance = it }
            }
        }
    }
}
