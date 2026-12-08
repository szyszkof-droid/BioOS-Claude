package com.bioos.data.voice

import android.content.Context
import com.bioos.domain.voice.SessionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ustawienia sesji kuchennej (limit ciszy 5/10/15/20/30/60 s albo „ciągły”, bramka hasła w chmurze — eksperymentalna, domyślnie WYŁĄCZONA). */
class SessionPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kitchen_session_v1", Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(read())
    val state: StateFlow<SessionConfig> = _config.asStateFlow()

    private fun read() = SessionConfig(
        silenceLimitSec = prefs.getInt("silence_sec", SessionConfig.DEFAULT_SILENCE_SEC).takeIf { it > 0 },
        gateEnabled = prefs.getBoolean("gate", false)
    )

    fun config(): SessionConfig = _config.value
    /** [sec] = null → tryb ciągły. */
    fun setSilenceLimit(sec: Int?) { prefs.edit().putInt("silence_sec", sec ?: -1).apply(); _config.value = read() }
    fun setGate(on: Boolean) { prefs.edit().putBoolean("gate", on).apply(); _config.value = read() }
}
