package com.bioos.data.readiness

import com.bioos.core.log.BioLog
import com.bioos.domain.hrv.HrvResult
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.readiness.MorningRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * JEDYNE miejsce zapisu porannego HRV, tętna spoczynkowego, snu i gotowości (jeden zapis na dzień).
 * Ekran Dziś i Tygodniowa Korekta (Check-in) czytają stąd — nie ma drugiego źródła HRV ani snu.
 * Zapisy są serializowane i nieanulowalne; każdy wynik jest jawny dla UI.
 */
class ReadinessRepository(
    private val source: ReadinessDataSource,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()

    private val _records = MutableStateFlow<List<MorningRecord>>(emptyList())
    /** Poranne zapisy z ostatnich [HISTORY_DAYS] dni (rosnąco po dniu). */
    val records: StateFlow<List<MorningRecord>> = _records.asStateFlow()

    // init po deklaracji WSZYSTKICH pól (wczytywanie rusza na innym wątku).
    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { runCatching { reload() }.onFailure { BioLog.e("Nie udało się wczytać porannych zapisów", it) } } }
    }

    sealed interface HrvOutcome {
        /** [asDayHrv] = false → pomiar odrzucony (surowe R-R i tak zapisane), nie zmienia HRV dnia. */
        data class Saved(val sessionId: Long, val asDayHrv: Boolean, val replacedPrevious: Boolean) : HrvOutcome
        data class Failed(val message: String) : HrvOutcome
    }

    sealed interface SubjectiveOutcome {
        data object Saved : SubjectiveOutcome
        data class Invalid(val message: String) : SubjectiveOutcome
        data class Failed(val message: String) : SubjectiveOutcome
    }

    /** Wywoływać tylko pod [mutex]. */
    private suspend fun reload() {
        val from = DayKeys.plusDays(DayKeys.of(clock()), -(HISTORY_DAYS - 1).toLong())
        _records.value = source.morningSince(from)
    }

    /**
     * Zapisuje sesję pomiaru (zawsze, z surowymi R-R) i — jeśli pomiar przyjęty — ustawia HRV oraz tętno spoczynkowe dnia,
     * zachowując wpisany wcześniej sen i gotowość. Późniejszy poprawny pomiar tego samego dnia zastępuje wcześniejszy.
     */
    suspend fun recordHrv(result: HrvResult, startedAtMs: Long): HrvOutcome = withContext(NonCancellable) {
        mutex.withLock {
            try {
                val now = clock()
                val day = DayKeys.of(now)
                val id = source.saveHrvSession(
                    HrvSessionRecord(
                        dayKey = day, startedAtMs = startedAtMs, durationSec = result.durationSec, beatCount = result.totalBeats,
                        validBeatCount = result.validBeats, artifactFraction = result.artifactFraction, rmssdMs = result.rmssdMs,
                        restingBpm = result.restingBpm, accepted = result.accepted, rrTicks = result.rawTicks
                    )
                )
                if (!result.accepted) return@withLock HrvOutcome.Saved(id, asDayHrv = false, replacedPrevious = false)
                val before = source.getMorning(day)
                val merged = (before ?: MorningRecord(day, now)).copy(
                    timestampMs = now, rmssdMs = result.rmssdMs, restingBpm = result.restingBpm, hrvSessionId = id
                )
                source.saveMorning(merged)
                reload()
                HrvOutcome.Saved(id, asDayHrv = true, replacedPrevious = before?.rmssdMs != null)
            } catch (e: Exception) {
                BioLog.e("Zapis pomiaru HRV nie powiódł się", e)
                HrvOutcome.Failed("Nie udało się zapisać pomiaru: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    /** Sen (0–16 h) i/lub gotowość (1–10) na dziś; pominięte pole (null) zachowuje dotychczasową wartość. */
    suspend fun recordSubjective(sleepHours: Double?, readiness: Int?): SubjectiveOutcome = withContext(NonCancellable) {
        if (sleepHours == null && readiness == null) return@withContext SubjectiveOutcome.Invalid("Podaj sen albo gotowość.")
        if (sleepHours != null && !(sleepHours >= 0.0 && sleepHours <= 16.0)) return@withContext SubjectiveOutcome.Invalid("Sen: podaj liczbę godzin od 0 do 16.")
        if (readiness != null && readiness !in 1..10) return@withContext SubjectiveOutcome.Invalid("Gotowość: podaj liczbę od 1 do 10.")
        mutex.withLock {
            try {
                val now = clock()
                val day = DayKeys.of(now)
                val before = source.getMorning(day) ?: MorningRecord(day, now)
                source.saveMorning(before.copy(timestampMs = now, sleepHours = sleepHours ?: before.sleepHours, readiness = readiness ?: before.readiness))
                BioLog.i("Poranek: zapisano wpis subiektywny")
                reload()
                SubjectiveOutcome.Saved
            } catch (e: Exception) {
                BioLog.e("Zapis snu/gotowości nie powiódł się", e)
                SubjectiveOutcome.Failed("Nie udało się zapisać: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    /** Usuwa wpis snu i gotowości z podanego dnia (domyślnie dziś); zapisany pomiar HRV tego dnia zostaje zachowany. */
    suspend fun deleteSubjectiveForDay(dayKey: String = DayKeys.of(clock())): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            try {
                val before = source.getMorning(dayKey) ?: return@withLock false
                if (before.sleepHours == null && before.readiness == null) return@withLock false
                val hasHrv = before.rmssdMs != null || before.restingBpm != null || before.hrvSessionId != null
                if (hasHrv) {
                    source.saveMorning(before.copy(timestampMs = clock(), sleepHours = null, readiness = null))
                } else {
                    source.deleteMorning(dayKey)
                }
                BioLog.i("Poranek: usunięto wpis subiektywny")
                reload()
                true
            } catch (e: Exception) {
                BioLog.e("Usunięcie porannego wpisu nie powiodło się", e)
                false
            }
        }
    }

    /** Wczytuje zapisy od nowa (po zmianie dnia / na życzenie). */
    suspend fun refresh() = withContext(NonCancellable) {
        mutex.withLock { try { reload() } catch (e: Exception) { BioLog.e("Odświeżenie porannych zapisów nie powiodło się", e) } }
    }

    companion object { const val HISTORY_DAYS = 60 }
}
