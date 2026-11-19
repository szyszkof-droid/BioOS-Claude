package com.bioos.data.cycle

import android.content.Context
import com.bioos.data.db.BioDao
import com.bioos.data.db.CyclePeriodEntity
import com.bioos.domain.cycle.CycleAssessment
import com.bioos.domain.cycle.CycleEngine
import com.bioos.domain.cycle.CycleParams
import com.bioos.domain.cycle.CycleSettings
import com.bioos.domain.cycle.UncertainWeightPolicy
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

data class CyclePeriod(val startDayKey: String, val endDayKey: String?)

/** Magazyn dziennika cyklu (Room w aplikacji, atrapa w testach). */
interface CycleStore {
    fun observe(): Flow<List<CyclePeriod>>
    suspend fun all(): List<CyclePeriod>
    suspend fun insert(p: CyclePeriod, nowMs: Long)
    suspend fun setEnd(startDayKey: String, endDayKey: String?)
    suspend fun delete(startDayKey: String)
    /** Usuwa wszystkie wpisy cyklu (przycisk „Usuń wszystkie wpisy cyklu” z potwierdzeniem). */
    suspend fun deleteAll() { all().forEach { delete(it.startDayKey) } }
}

class RoomCycleStore(private val dao: BioDao) : CycleStore {
    override fun observe() = dao.observeCyclePeriods().map { l -> l.map { CyclePeriod(it.startDayKey, it.endDayKey) } }
    override suspend fun all() = dao.getCyclePeriods().map { CyclePeriod(it.startDayKey, it.endDayKey) }
    override suspend fun insert(p: CyclePeriod, nowMs: Long) = dao.upsertCyclePeriod(CyclePeriodEntity(p.startDayKey, p.endDayKey, nowMs))
    override suspend fun setEnd(startDayKey: String, endDayKey: String?) = dao.setCyclePeriodEnd(startDayKey, endDayKey)
    override suspend fun delete(startDayKey: String) = dao.deleteCyclePeriod(startDayKey)
    override suspend fun deleteAll() = dao.deleteAllCyclePeriods()
}

/** Ustawienia cyklu (SharedPreferences, żeby kopia przed otwarciem bazy mogła je odczytać). */
interface CyclePrefs {
    val settings: StateFlow<CycleSettings>
    fun update(change: (CycleSettings) -> CycleSettings)
}

class MemoryCyclePrefs(initial: CycleSettings = CycleSettings()) : CyclePrefs {
    private val _s = MutableStateFlow(initial)
    override val settings: StateFlow<CycleSettings> = _s.asStateFlow()
    override fun update(change: (CycleSettings) -> CycleSettings) { _s.value = change(_s.value) }
}

class SharedCyclePrefs(context: Context) : CyclePrefs {
    private val p = context.applicationContext.getSharedPreferences("cycle_settings", Context.MODE_PRIVATE)
    private val _s = MutableStateFlow(load())
    override val settings: StateFlow<CycleSettings> = _s.asStateFlow()

    private fun load() = runCatching {
        CycleSettings(
            enabled = p.getBoolean("enabled", false), forecastsDisabled = p.getBoolean("forecastsDisabled", false),
            reminderEnabled = p.getBoolean("reminderEnabled", false),
            reminderDaysBefore = p.getInt("reminderDaysBefore", CycleParams.DEFAULT_DAYS_BEFORE).coerceIn(CycleParams.DAYS_BEFORE_RANGE),
            includeInBackup = p.getBoolean("includeInBackup", true),
            weightPolicy = runCatching { UncertainWeightPolicy.valueOf(p.getString("weightPolicy", UncertainWeightPolicy.WAIT_WEEK.name)!!) }.getOrDefault(UncertainWeightPolicy.WAIT_WEEK)
        )
    }.getOrDefault(CycleSettings())

    override fun update(change: (CycleSettings) -> CycleSettings) {
        val n = change(_s.value)
        runCatching {
            p.edit().putBoolean("enabled", n.enabled).putBoolean("forecastsDisabled", n.forecastsDisabled).putBoolean("reminderEnabled", n.reminderEnabled)
                .putInt("reminderDaysBefore", n.reminderDaysBefore).putBoolean("includeInBackup", n.includeInBackup).putString("weightPolicy", n.weightPolicy.name).apply()
        }
        _s.value = n
    }
}

sealed class CycleResult {
    data class Ok(val message: String) : CycleResult()
    data class Rejected(val message: String) : CycleResult()
}

/**
 * Dziennik cyklu + ocena. Dane (daty, statusy, prognozy) żyją TYLKO tutaj i w ekranie cyklu: nie trafiają do AI, promptów, streszczeń rozmów ani logów
 * (pilnuje tego test ścieżek źródeł). [onChanged] woła przeliczenie przypomnienia.
 */
class CycleRepository(
    private val store: CycleStore,
    private val prefs: CyclePrefs,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onChanged: () -> Unit = {},
    /** Czy śledzenie cyklu jest dostępne dla bieżącej płci z profilu ([com.bioos.domain.cycle.CycleAvailability]); gdy nie — ustawienia są traktowane jak wyłączone. */
    private val available: () -> Boolean = { true }
) {
    val settings: StateFlow<CycleSettings> get() = prefs.settings

    /** Ustawienia faktycznie stosowane w obliczeniach i przypomnieniach: bez dostępności (mężczyzna / brak płci) śledzenie jest wyłączone. */
    fun effectiveSettings(): CycleSettings = prefs.settings.value.let { if (available()) it else it.copy(enabled = false) }
    fun observePeriods(): Flow<List<CyclePeriod>> = store.observe()

    suspend fun periods(): List<CyclePeriod> = store.all()

    suspend fun assessment(todayKey: String = DayKeys.of(clock())): CycleAssessment =
        CycleEngine.assess(store.all().map { it.startDayKey }, todayKey, effectiveSettings())

    fun assess(periods: List<CyclePeriod>, todayKey: String = DayKeys.of(clock())): CycleAssessment =
        CycleEngine.assess(periods.map { it.startDayKey }, todayKey, effectiveSettings())

    fun updateSettings(change: (CycleSettings) -> CycleSettings) {
        prefs.update { s -> change(s).let { it.copy(reminderDaysBefore = it.reminderDaysBefore.coerceIn(CycleParams.DAYS_BEFORE_RANGE)) } }
        onChanged()
    }

    suspend fun addStart(dayKey: String): CycleResult {
        val today = DayKeys.of(clock())
        val existing = store.all().map { it.startDayKey }
        return when (val c = CycleEngine.checkNewStart(existing, dayKey, today)) {
            is CycleEngine.AddCheck.Rejected -> CycleResult.Rejected(c.message)
            CycleEngine.AddCheck.Ok -> { store.insert(CyclePeriod(dayKey, null), clock()); onChanged(); CycleResult.Ok("Zapisano początek: ${PolishDates.formatDayKey(dayKey)}.") }
        }
    }

    suspend fun setEnd(startDayKey: String, endDayKey: String): CycleResult {
        val len = DayKeys.daysBetween(startDayKey, endDayKey)
        if (len < 0) return CycleResult.Rejected("Koniec nie może być przed początkiem.")
        if (len > 14) return CycleResult.Rejected("Koniec jest zbyt odległy od początku (maks. 14 dni).")
        if (DayKeys.daysBetween(endDayKey, DayKeys.of(clock())) < 0) return CycleResult.Rejected("Data nie może być z przyszłości.")
        store.setEnd(startDayKey, endDayKey)
        return CycleResult.Ok("Zapisano koniec: ${PolishDates.formatDayKey(endDayKey)}.")
    }

    suspend fun delete(startDayKey: String): CycleResult { store.delete(startDayKey); onChanged(); return CycleResult.Ok("Usunięto wpis z ${PolishDates.formatDayKey(startDayKey)}.") }

    /**
     * Edycja jednego wpisu: zmiana daty początku (walidacja jak przy dodawaniu, ale wpis edytowany nie liczy się jako „zbyt bliski”) i/lub końca ([endDayKey] null = bez końca).
     * Koniec musi mieć sens względem NOWEGO początku (0–14 dni, nie z przyszłości).
     */
    suspend fun edit(oldStartDayKey: String, newStartDayKey: String, endDayKey: String?): CycleResult {
        val all = store.all()
        if (all.none { it.startDayKey == oldStartDayKey }) return CycleResult.Rejected("Nie ma już takiego wpisu.")
        val today = DayKeys.of(clock())
        val others = all.map { it.startDayKey }.filter { it != oldStartDayKey }
        when (val c = CycleEngine.checkNewStart(others, newStartDayKey, today)) {
            is CycleEngine.AddCheck.Rejected -> return CycleResult.Rejected(c.message)
            CycleEngine.AddCheck.Ok -> Unit
        }
        if (endDayKey != null) {
            val len = DayKeys.daysBetween(newStartDayKey, endDayKey)
            if (len < 0) return CycleResult.Rejected("Koniec nie może być przed początkiem.")
            if (len > 14) return CycleResult.Rejected("Koniec jest zbyt odległy od początku (maks. 14 dni).")
            if (DayKeys.daysBetween(endDayKey, today) < 0) return CycleResult.Rejected("Data nie może być z przyszłości.")
        }
        if (oldStartDayKey != newStartDayKey) store.delete(oldStartDayKey)
        store.insert(CyclePeriod(newStartDayKey, endDayKey), clock())
        onChanged()
        return CycleResult.Ok("Zapisano wpis: ${PolishDates.formatDayKey(newStartDayKey)}" + (endDayKey?.let { " → ${PolishDates.formatDayKey(it)}" } ?: "") + ".")
    }

    /** „Usuń wszystkie wpisy cyklu” — wołać po potwierdzeniu użytkownika; ustawienia cyklu zostają. */
    suspend fun deleteAll(): CycleResult { val n = store.all().size; store.deleteAll(); onChanged(); return CycleResult.Ok("Usunięto wszystkie wpisy cyklu ($n).") }
}
