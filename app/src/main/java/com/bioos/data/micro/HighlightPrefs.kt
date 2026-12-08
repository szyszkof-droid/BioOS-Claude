package com.bioos.data.micro

import android.content.Context
import com.bioos.domain.micro.HighlightStore
import com.bioos.domain.micro.Micro
import com.bioos.domain.profile.Sex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Własna lista wyróżnionych mikro (osobno dla płci), w SharedPreferences. Brak wpisu = lista domyślna z [com.bioos.domain.micro.HighlightedMicros]. */
class SharedHighlightPrefs(context: Context) : HighlightStore {
    private val p = context.applicationContext.getSharedPreferences("micro_highlight", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    /** Zmienia się po każdym zapisie — ekran Dieta odświeża listę. */
    val version: StateFlow<Int> get() = _version

    override fun get(sex: Sex): Set<Micro>? =
        p.getString(sex.name, null)?.split(',')?.mapNotNull { Micro.byKey(it.trim()) }?.toSet()

    override fun set(sex: Sex, micros: Set<Micro>?) {
        p.edit().apply { if (micros == null) remove(sex.name) else putString(sex.name, micros.joinToString(",") { it.key }) }.apply()
        _version.value = _version.value + 1
    }
}
