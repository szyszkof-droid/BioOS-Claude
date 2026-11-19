package com.bioos.data.micro

import com.bioos.domain.micro.LoggedMicros
import com.bioos.domain.micro.LowFlag
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroReport
import com.bioos.domain.micro.MicroRow
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.nutrition.MicroNorms
import com.bioos.domain.profile.Sex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stan „Mikroelementy dziś” (Dieta): wiersze z % normy dla bieżących wpisów dnia i bieżącego profilu (płeć, wiek). Każda zmiana któregokolwiek z wejść
 * (wpisy, płeć, wiek, flagi „nisko”) NATYCHMIAST przelicza wszystkie procenty — nic nie jest buforowane między aktualizacjami. Bez Androida (testowalne na JVM).
 */
class MicroTodayModel(private val norms: MicroNormTable = MicroNorms.DEFAULT) {
    private val _rows = MutableStateFlow<List<MicroRow>>(emptyList())
    val rows: StateFlow<List<MicroRow>> = _rows.asStateFlow()

    /** Przelicza i zapisuje wiersze; zwraca je od razu (do użycia w renderowaniu). */
    fun update(entries: List<LoggedMicros>, sex: Sex?, ageYears: Int, low: Map<Micro, LowFlag> = emptyMap()): List<MicroRow> {
        val computed = MicroReport.today(entries, norms, sex, ageYears, low)
        _rows.value = computed
        return computed
    }
}
