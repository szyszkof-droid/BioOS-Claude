package com.bioos.domain.steps

import kotlin.math.roundToLong

/**
 * Stan licznika kroków zapisywany między uruchomieniami aplikacji.
 * Kroki dziś = [carried] + (aktualny odczyt czujnika − [base]).
 *  - [base]: odczyt czujnika (kroki od startu telefonu), któremu odpowiada „0 kroków dziś” w bieżącej sesji telefonu,
 *  - [carried]: kroki policzone dziś PRZED restartem telefonu (czujnik zeruje się przy starcie),
 *  - [lastTotal]/[lastTsMs]: ostatni odczyt (do rozdzielenia kroków na dni, gdy aplikacja nie działała o północy),
 *  - [bootTimeMs]: przybliżona chwila startu telefonu (wykrywa restart).
 */
data class StepState(
    val dayKey: String,
    val base: Long,
    val carried: Long,
    val lastTotal: Long,
    val lastTsMs: Long,
    val bootTimeMs: Long
)

/** Dzień, który właśnie się zamknął (zmiana dnia wykryta przy odczycie/starcie): jego ostateczne kroki trafiają do historii. [approximate] = wartość szacowana. */
data class ClosedDay(val dayKey: String, val steps: Long, val approximate: Boolean)

/** [approximate] = wartość oszacowana (pierwsze uruchomienie, podział kroków na dni po przerwie lub restart) — UI pokazuje „~”. */
data class StepResult(val state: StepState, val stepsToday: Int, val approximate: Boolean, val note: String?, val closedDay: ClosedDay? = null)

/**
 * Liczenie kroków dziś bez serwisu w tle: czujnik TYPE_STEP_COUNTER liczy sprzętowo także wtedy, gdy aplikacja nie działa,
 * więc przy każdym otwarciu wystarczy RÓŻNICA odczytu względem zapamiętanej bazy. Czysta funkcja, bez Androida.
 */
object StepsTracker {
    private const val REBOOT_TOLERANCE_MS = 120_000L
    /** Zapisany odczyt starszy niż to jest pokazywany jako szacunek „~” (od tamtej pory mogły dojść kroki, których czujnik jeszcze nie zgłosił). */
    const val STALE_MS = 5 * 60_000L
    const val MAX_CALIBRATION_STEPS = 200_000

    /** Kroki policzone w dniu [StepState.dayKey] do ostatniego odczytu. */
    fun stepsOfSavedDay(prev: StepState): Long = prev.carried + (prev.lastTotal - prev.base).coerceAtLeast(0)

    /**
     * Stan na STARCIE aplikacji, zanim czujnik zgłosi pierwsze zdarzenie (czujnik krokomierza vivo zgłasza tylko zmiany, więc bez tego UI pokazywało 0 po każdym starcie):
     * zapisany stan z dzisiejszego dnia jest publikowany od razu; przy zmianie dnia kroki dziś nie są jeszcze znane (0, szacunek), a zamknięty dzień trafia do historii.
     * @return null, gdy nie ma zapisanego stanu (pierwsze uruchomienie).
     */
    fun restore(prev: StepState?, todayKey: String, nowMs: Long): StepResult? {
        if (prev == null) return null
        if (prev.dayKey == todayKey) {
            val steps = stepsOfSavedDay(prev).toInt()
            val stale = nowMs - prev.lastTsMs > STALE_MS
            return StepResult(prev, steps, stale || prev.carried > 0, if (stale) "Odczyt z zapisanego stanu — odświeży się przy następnym kroku." else null)
        }
        return StepResult(prev, 0, true, "Nowy dzień — kroki pojawią się po pierwszym kroku.", ClosedDay(prev.dayKey, stepsOfSavedDay(prev), true))
    }

    /**
     * @param total odczyt czujnika (kroki od startu telefonu)
     * @param midnightMs początek dzisiejszego dnia (czas lokalny, ms)
     */
    fun apply(prev: StepState?, total: Long, nowMs: Long, todayKey: String, midnightMs: Long, bootTimeMs: Long): StepResult {
        // pierwsze uruchomienie: kroków sprzed instalacji nie znamy — liczymy od teraz
        if (prev == null) {
            val st = StepState(todayKey, base = total, carried = 0, lastTotal = total, lastTsMs = nowMs, bootTimeMs = bootTimeMs)
            return StepResult(st, 0, true, "Kroki liczone od pierwszego uruchomienia (wcześniejsze nie są dostępne).")
        }

        val rebooted = total < prev.lastTotal || kotlin.math.abs(bootTimeMs - prev.bootTimeMs) > REBOOT_TOLERANCE_MS
        val sameDay = prev.dayKey == todayKey
        val stepsBefore = if (sameDay) prev.carried + (prev.lastTotal - prev.base).coerceAtLeast(0) else 0L

        if (rebooted) {
            // czujnik wystartował od zera przy starcie telefonu: total = kroki od tej chwili
            return if (sameDay) {
                val st = StepState(todayKey, base = 0, carried = stepsBefore, lastTotal = total, lastTsMs = nowMs, bootTimeMs = bootTimeMs)
                StepResult(st, (stepsBefore + total).toInt(), true, "Telefon był restartowany — kroki między ostatnim odczytem a restartem mogły zniknąć.")
            } else {
                val share = shareOfIntervalToday(midnightMs, nowMs, startMs = maxOf(bootTimeMs, 0L))
    val today = (total * share).roundToLong()
                val st = StepState(todayKey, base = total - today, carried = 0, lastTotal = total, lastTsMs = nowMs, bootTimeMs = bootTimeMs)
                StepResult(st, today.toInt(), true, "Restart telefonu i zmiana dnia — kroki rozdzielone proporcjonalnie do czasu.", ClosedDay(prev.dayKey, stepsOfSavedDay(prev) + (total - today).coerceAtLeast(0), true))
            }
        }

        if (!sameDay) {
            // aplikacja nie działała o północy: kroki od ostatniego odczytu dzielimy na wczoraj i dziś proporcjonalnie do czasu
            val since = (total - prev.lastTotal).coerceAtLeast(0)
            val share = shareOfIntervalToday(midnightMs, nowMs, startMs = prev.lastTsMs)
            val today = (since * share).roundToLong()
            val st = StepState(todayKey, base = total - today, carried = 0, lastTotal = total, lastTsMs = nowMs, bootTimeMs = bootTimeMs)
            return StepResult(
                st, today.toInt(), since > 0, if (since > 0) "Aplikacja nie działała o północy — kroki rozdzielone proporcjonalnie do czasu (szacunek)." else null,
                ClosedDay(prev.dayKey, stepsOfSavedDay(prev) + (since - today).coerceAtLeast(0), since > 0)
            )
        }

        // ten sam dzień, ta sama sesja telefonu: zwykła różnica
        val st = prev.copy(lastTotal = total, lastTsMs = nowMs, bootTimeMs = bootTimeMs)
        val today = prev.carried + (total - prev.base).coerceAtLeast(0)
        // po restarcie w tym dniu wartość pozostaje przybliżona (część kroków mogła zniknąć)
        return StepResult(st, today.toInt(), prev.carried > 0, if (prev.carried > 0) "Wartość uwzględnia restart telefonu — może być lekko zaniżona." else null)
    }

    /**
     * Ręczna korekta dzisiejszych kroków (np. przepisanie z aplikacji zdrowia telefonu po przerwie przez północ):
     * przestawia bazę czujnika tak, aby bieżący odczyt odpowiadał dokładnie [exactStepsToday], a kolejne kroki doliczały się od tej wartości.
     */
    fun calibrateToday(prev: StepState, exactStepsToday: Int, todayKey: String, nowMs: Long, bootTimeMs: Long): StepResult {
        val steps = exactStepsToday.coerceIn(0, MAX_CALIBRATION_STEPS)
        val sameBoot = kotlin.math.abs(bootTimeMs - prev.bootTimeMs) <= REBOOT_TOLERANCE_MS
        val anchorTotal = if (sameBoot) prev.lastTotal else 0L
        val st = StepState(
            dayKey = todayKey,
            base = anchorTotal - steps,
            carried = 0L,
            lastTotal = anchorTotal,
            lastTsMs = nowMs,
            bootTimeMs = bootTimeMs
        )
        return StepResult(st, steps, approximate = false, note = null)
    }

    /** Jaka część przedziału [startMs, nowMs] przypada na dzisiaj (od północy); 0..1, bez dzielenia przez zero. */
    fun shareOfIntervalToday(midnightMs: Long, nowMs: Long, startMs: Long): Double {
        val total = (nowMs - startMs).coerceAtLeast(1)
        val today = (nowMs - maxOf(midnightMs, startMs)).coerceIn(0, total)
        return today.toDouble() / total
    }
}
