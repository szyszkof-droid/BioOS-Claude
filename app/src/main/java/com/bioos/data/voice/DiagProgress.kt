package com.bioos.data.voice

import android.content.Context

/** Postęp sesji nagrań (pozycje pominięte); nagrane pozycje wynikają z plików w magazynie ([DiagStore.saved]), więc wznowienie po przerwie jest zawsze zgodne z tym, co jest na telefonie. */
interface DiagProgressStore {
    fun skipped(): Set<String>
    fun setSkipped(names: Set<String>)
}

class PrefsDiagProgress(context: Context) : DiagProgressStore {
    private val prefs = context.applicationContext.getSharedPreferences("diag_session", Context.MODE_PRIVATE)
    override fun skipped(): Set<String> = prefs.getStringSet("skipped", emptySet()).orEmpty().toSet()
    override fun setSkipped(names: Set<String>) { prefs.edit().putStringSet("skipped", names).apply() }
}

class MemoryDiagProgress(initial: Set<String> = emptySet()) : DiagProgressStore {
    private var value: Set<String> = initial
    override fun skipped(): Set<String> = value
    override fun setSkipped(names: Set<String>) { value = names }
}
