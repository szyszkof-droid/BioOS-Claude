package com.bioos.data.db

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Jednorazowy eksport wątku starego „Cichego Czatu w Tle” (SharedPreferences `biogem_persistent_chat_v1`, nie Room) do pliku JSON
 * w katalogu kopii zapasowej, ZANIM moduł został usunięty. Dane w preferencjach NIE są kasowane. Wynik (ścieżka) pokazuje „O aplikacji”.
 */
object LegacyChatExport {
    const val PREFS = "biogem_persistent_chat_v1"
    private const val STATE = "bioos_legacy_chat_export"
    private const val KEY_PATH = "path"
    private const val KEY_COUNT = "count"
    private const val KEY_DONE = "done"

    /** Czysta funkcja (testowalna): surowy JSON wątku → JSON eksportu; null gdy wątek pusty albo uszkodzony. */
    fun toExportJson(rawThread: String?, exportedAtMs: Long): String? {
        val arr = runCatching { JSONArray(rawThread ?: return null) }.getOrNull() ?: return null
        if (arr.length() == 0) return null
        return JSONObject().put("format", "bioos-stary-czat-v1").put("exportedAtMs", exportedAtMs).put("messages", arr).toString(2)
    }

    /** Wynik eksportu do wyświetlenia: (liczba wiadomości, ścieżka) albo null, gdy nic nie wyeksportowano. */
    fun result(context: Context): Pair<Int, String>? {
        val p = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)
        val path = p.getString(KEY_PATH, null) ?: return null
        return p.getInt(KEY_COUNT, 0) to path
    }

    /** Wykonuje eksport raz; brak danych = brak pliku. Błąd zapisu nie ustawia znacznika, więc ponowi się przy następnym starcie. */
    fun runOnce(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val state = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)
        if (state.getBoolean(KEY_DONE, false)) return
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("thread_json", null)
        val json = toExportJson(raw, nowMs)
        if (json == null) { state.edit().putBoolean(KEY_DONE, true).apply(); return }
        runCatching {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backup").apply { mkdirs() }
            val target = File(dir, "bioos_stary_czat_$nowMs.json")
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(json, Charsets.UTF_8)
            check(tmp.renameTo(target)) { "rename" }
            val n = JSONObject(json).getJSONArray("messages").length()
            state.edit().putBoolean(KEY_DONE, true).putString(KEY_PATH, target.absolutePath).putInt(KEY_COUNT, n).apply()
        }
    }
}
