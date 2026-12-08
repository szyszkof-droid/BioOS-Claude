package com.bioos.ui.newui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Flaga „Nowy interfejs” (Ustawienia → Eksperymentalne). DOMYŚLNIE WYŁĄCZONA: przy wyłączonej fladze aplikacja wygląda i działa jak dotychczas.
 * Zapis lokalny (SharedPreferences), zmiana działa od razu (bez restartu).
 */
class NewUiFlag(context: Context? = null, initial: Boolean = false) {
    private val prefs = context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(runCatching { prefs?.getBoolean(KEY, initial) }.getOrNull() ?: initial)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun set(value: Boolean) {
        _enabled.value = value
        runCatching { prefs?.edit()?.putBoolean(KEY, value)?.apply() }
    }

    companion object { const val PREFS = "ui_flags"; const val KEY = "new_ui" }
}
