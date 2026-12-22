package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import com.bioos.domain.nutrition.DayKeys
import kotlin.math.roundToInt

/** Zakres tygodniowej objętości (serie bezpośrednie na grupę mięśniową). */
object VolumeRanges {
    const val ABSOLUTE_MAX = 20
    const val MAX_SETS_PER_GROUP_PER_SESSION = 10

    /** Początkujący 6–10, średnio zaawansowany 10–16, zaawansowany 14–20 (max 20 serii/grupa/tydz.). */
    fun forExperience(e: Experience): IntRange = when (e) {
        Experience.BEGINNER -> 6..10
        Experience.INTERMEDIATE -> 10..16
        Experience.ADVANCED -> 14..ABSOLUTE_MAX
    }

    /** Duże grupy dostają pełny zakres; małe dostają część (pracują też pośrednio przy złożonych). */
    fun groupFactor(g: MuscleGroup): Float = when (g) {
        MuscleGroup.CHEST, MuscleGroup.BACK, MuscleGroup.QUADS -> 1.0f
        MuscleGroup.HAMSTRINGS, MuscleGroup.GLUTES, MuscleGroup.SHOULDERS -> 0.8f
        MuscleGroup.BICEPS, MuscleGroup.TRICEPS -> 0.7f
        MuscleGroup.CALVES -> 0.6f
        MuscleGroup.ABS -> 0.5f
    }

    /** Jak daleko w górę zakresu można dojść w bloku, zależnie od priorytetu siły 1–3. */
    fun peakFraction(strengthPriority: Int): Float = when (strengthPriority) {
        1 -> 0.4f
        2 -> 0.7f
        else -> 1.0f
    }
}

/** Tydzień w bloku treningowym. */
enum class WeekPhase { ACCUMULATION, DELOAD }

data class WeekInfo(
    val phase: WeekPhase,
    /** 1..[accumulationWeeks] w fazie narastania; w deloadzie = accumulationWeeks + 1. */
    val weekInBlock: Int,
    val accumulationWeeks: Int,
    val reason: String
) {
    val isDeload: Boolean get() = phase == WeekPhase.DELOAD
}

object VolumePlanner {
    const val DELOAD_FRACTION = 0.45f // deload = 40–50% objętości

    /**
     * Cel serii na grupę w danym tygodniu. Start przy dolnej granicy (tydzień 1), liniowy wzrost do szczytu (zależnego od priorytetu)
     * w ostatnim tygodniu narastania; w deloadzie ok. 45% szczytu.
     */
    fun weeklySets(group: MuscleGroup, experience: Experience, strengthPriority: Int, week: WeekInfo): Int {
        val range = VolumeRanges.forExperience(experience)
        val f = VolumeRanges.groupFactor(group)
        val low = (range.first * f).roundToInt().coerceAtLeast(2)
        val high = (range.last * f).roundToInt().coerceAtLeast(low).coerceAtMost(VolumeRanges.ABSOLUTE_MAX)
        val peak = (low + (high - low) * VolumeRanges.peakFraction(strengthPriority)).roundToInt()
        if (week.isDeload) return (peak * DELOAD_FRACTION).roundToInt().coerceAtLeast(2)
        val n = week.accumulationWeeks
        val progress = if (n <= 1) 1f else (week.weekInBlock - 1).coerceIn(0, n - 1).toFloat() / (n - 1)
        return (low + (peak - low) * progress).roundToInt().coerceIn(low, peak)
    }

    /**
     * Rozkłada [total] serii na [appearances] wystąpień w tygodniu (każde min. 1 seria, różnice max 1), starsze wystąpienia dostają
     * resztę. Suma zawsze = max(total, appearances).
     */
    fun distribute(total: Int, appearances: Int): List<Int> {
        if (appearances <= 0) return emptyList()
        val t = total.coerceAtLeast(appearances)
        val base = t / appearances
        val extra = t % appearances
        return List(appearances) { i -> base + if (i < extra) 1 else 0 }
    }
}

/** Blok treningowy: kilka tygodni narastania + tydzień deloadu. Stan zapisywany w bazie (start + ewentualny początek deloadu). */
data class TrainingBlock(val startDayKey: String, val accumulationWeeks: Int, val deloadStartDayKey: String?)

object Mesocycle {
    const val MIN_ACCUMULATION_WEEKS = 4
    const val MAX_ACCUMULATION_WEEKS = 6

    /** Początkujący dłużej narastają (6), zaawansowani krócej (4) — zawsze w widełkach 4–6 tygodni. */
    fun accumulationWeeks(e: Experience): Int = when (e) {
        Experience.BEGINNER -> 6
        Experience.INTERMEDIATE -> 5
        Experience.ADVANCED -> 4
    }

    /** Objawy przemęczenia liczą się dopiero po tylu tygodniach narastania (świeży blok nie wymaga deloadu). */
    const val MIN_WEEKS_BEFORE_FATIGUE_DELOAD = 3

    /** Po tylu dniach bez treningu (od końca zaplanowanego deloadu) blok startuje od nowa. */
    private const val LONG_BREAK_DAYS = 14

    data class Evaluation(val block: TrainingBlock, val week: WeekInfo, val changed: Boolean)

    fun evaluate(todayKey: String, block: TrainingBlock?, fatigueSymptoms: Boolean, experience: Experience): Evaluation {
        val accWeeks = accumulationWeeks(experience)
        if (block == null) return fresh(todayKey, accWeeks, "Nowy blok treningowy: tydzień 1 z $accWeeks, start przy dolnej granicy objętości.")

        // Zaplanowany lub wymuszony deload w toku?
        block.deloadStartDayKey?.let { deloadStart ->
            val d = DayKeys.daysBetween(deloadStart, todayKey)
            return when {
                d in 0..6 -> Evaluation(block, deloadWeek(block, "Tydzień deload (dzień ${d + 1}/7): objętość ok. 45%, ciężary bez progresji."), false)
                d in 7 until 7 + LONG_BREAK_DAYS -> {
                    val newStart = DayKeys.plusDays(deloadStart, 7)
                    val nb = TrainingBlock(newStart, accWeeks, null)
                    Evaluation(nb, accumulationWeek(nb, todayKey), true)
                }
                d >= 7 + LONG_BREAK_DAYS -> fresh(todayKey, accWeeks, "Po dłuższej przerwie zaczynamy nowy blok od tygodnia 1.")
                else -> fresh(todayKey, accWeeks, "Nowy blok treningowy.") // data deloadu z przyszłości (zmiana zegara)
            }
        }

        val weekIndex = (DayKeys.daysBetween(block.startDayKey, todayKey) / 7).toInt() + 1
        if (weekIndex < 1) return fresh(todayKey, accWeeks, "Nowy blok treningowy.")

        // Zaplanowany deload po zakończeniu narastania
        if (weekIndex > block.accumulationWeeks) {
            val plannedStart = DayKeys.plusDays(block.startDayKey, block.accumulationWeeks * 7L)
            val into = DayKeys.daysBetween(plannedStart, todayKey)
            if (into >= 7 + LONG_BREAK_DAYS) return fresh(todayKey, accWeeks, "Po dłuższej przerwie zaczynamy nowy blok od tygodnia 1.")
            val nb = block.copy(deloadStartDayKey = plannedStart)
            return evaluate(todayKey, nb, fatigueSymptoms, experience).let { it.copy(changed = true) }
        }

        // Automatyczny deload przy objawach (RPE rośnie przy spadku siły), ale nie w pierwszych tygodniach bloku
        if (fatigueSymptoms && weekIndex > MIN_WEEKS_BEFORE_FATIGUE_DELOAD - 1) {
            val nb = block.copy(deloadStartDayKey = todayKey)
            return Evaluation(nb, deloadWeek(nb, "Automatyczny deload: RPE rośnie przy spadku siły w ostatnich tygodniach. Tydzień lżejszy (ok. 45% objętości)."), true)
        }

        return Evaluation(block, accumulationWeek(block, todayKey), false)
    }

    /**
     * Wymuszony deload (np. z Tygodniowej Korekty: HRV spada + mało snu). Jeśli deload już trwa, nic nie zmienia.
     * Po 7 dniach blok startuje od nowa tak samo jak przy deloadzie automatycznym.
     */
    fun forceDeload(todayKey: String, block: TrainingBlock?, experience: Experience): Evaluation {
        val b = block ?: TrainingBlock(todayKey, accumulationWeeks(experience), null)
        val start = b.deloadStartDayKey
        if (start != null && DayKeys.daysBetween(start, todayKey) in 0..6) {
            return Evaluation(b, deloadWeek(b, "Tydzień deload trwa."), false)
        }
        val nb = b.copy(deloadStartDayKey = todayKey)
        return Evaluation(nb, deloadWeek(nb, "Tydzień deload z Tygodniowej Korekty: ok. 45% objętości, ciężary bez zwiększania."), true)
    }

    private fun fresh(todayKey: String, accWeeks: Int, reason: String): Evaluation {
        val b = TrainingBlock(todayKey, accWeeks, null)
        return Evaluation(b, WeekInfo(WeekPhase.ACCUMULATION, 1, accWeeks, reason), true)
    }

    private fun accumulationWeek(b: TrainingBlock, todayKey: String): WeekInfo {
        val w = ((DayKeys.daysBetween(b.startDayKey, todayKey) / 7).toInt() + 1).coerceIn(1, b.accumulationWeeks)
        val left = b.accumulationWeeks - w
        val txt = when (left) {
            0 -> "to ostatni tydzień narastania, od przyszłego tygodnia deload"
            1 -> "deload za 1 tydzień"
            else -> "deload za $left ${com.bioos.domain.nutrition.HistoryView.plural(left, "tydzień", "tygodnie", "tygodni")}"
        }
        return WeekInfo(WeekPhase.ACCUMULATION, w, b.accumulationWeeks, "Tydzień $w z ${b.accumulationWeeks} bloku (objętość rośnie od dolnej granicy), $txt.")
    }

    private fun deloadWeek(b: TrainingBlock, reason: String) = WeekInfo(WeekPhase.DELOAD, b.accumulationWeeks + 1, b.accumulationWeeks, reason)
}

/**
 * Wykrywanie objawów przemęczenia: w ostatnich 2 tygodniach średnie RPE wyraźnie wyższe niż w 2 poprzednich,
 * a najlepsza seria słabsza (e1RM, Epley; ruch z masą ciała — powtórzenia) — i to w co najmniej połowie porównywalnych ćwiczeń.
 * Dołożenie ciężaru roboczego (ADD_LOAD) z powtórzeniami w zakresie ćwiczenia nie jest objawem: wyższe RPE i niższe e1RM wynikają wtedy
 * z powrotu do dolnej granicy powtórzeń, a nie ze zmęczenia.
 */
object FatigueDetector {
    data class Params(
        val windowDays: Int = 14,
        val minExercises: Int = 3,
        val minSymptomatic: Int = 2,
        val minShare: Double = 0.5,
        val minSessionsPerWindow: Int = 2,
        val rpeRise: Double = 0.7,
        val strengthDrop: Double = 0.03
    )

    data class Result(val detected: Boolean, val compared: Int, val symptomatic: Int, val details: List<String>)

    private const val DAY_MS = 24L * 3600 * 1000

    fun evaluate(records: List<SetRecord>, nowMs: Long, p: Params = Params()): Result {
        val w = p.windowDays * DAY_MS
        val recentFrom = nowMs - w
        val priorFrom = nowMs - 2 * w
        var compared = 0
        val symptomatic = mutableListOf<String>()
        for ((key, rs) in records.groupBy { it.exerciseKey }) {
            val recent = rs.filter { it.timestampMs in recentFrom..nowMs }
            val prior = rs.filter { it.timestampMs in priorFrom until recentFrom }
            if (recent.map { it.sessionId }.distinct().size < p.minSessionsPerWindow) continue
            if (prior.map { it.sessionId }.distinct().size < p.minSessionsPerWindow) continue
            val range = ExerciseCatalog.get(key)?.repRange ?: ProgressionSpec.CUSTOM.repRange
            val r = summarize(recent, range)
            val pr = summarize(prior, range)
            compared++
            // ADD_LOAD: ciężar roboczy wzrósł, a wszystkie serie na nowym ciężarze mają powtórzenia w zakresie (bez porażki) — to postęp, nie zmęczenie
            val loadStepUp = r.topWeight > pr.topWeight && r.minRepsAtTop >= range.min
            if (!loadStepUp && r.rpe - pr.rpe >= p.rpeRise && r.bestE1rm < pr.bestE1rm * (1 - p.strengthDrop)) symptomatic.add(key)
        }
        val detected = compared >= p.minExercises && symptomatic.size >= p.minSymptomatic && symptomatic.size.toDouble() / compared >= p.minShare
        return Result(detected, compared, symptomatic.size, symptomatic)
    }

    /** Średnie RPE serii roboczych, najlepsza seria wg e1RM, ciężar roboczy (najcięższy) i najmniej powtórzeń w seriach na tym ciężarze. */
    private class Summary(val rpe: Double, val bestE1rm: Float, val topWeight: Float, val minRepsAtTop: Int)

    /**
     * Serie robocze wybierane OSOBNO w każdej sesji tą samą regułą co [DoubleProgression.workingSets] (bez rozgrzewek RIR ≥ 4 poniżej dolnej granicy,
     * potem ≥ 90% najcięższej w sesji) — dopiero z nich RPE, e1RM, ciężar roboczy i najmniej powtórzeń na nim. Seria wstępna (62,5 × 4 RIR 4)
     * nie zaniża więc „powtórzeń na nowym ciężarze” i nie wyłącza ochrony kroku ciężaru.
     */
    private fun summarize(rs: List<SetRecord>, range: RepRange): Summary {
        val working = rs.groupBy { it.sessionId }.values.flatMap { session ->
            DoubleProgression.workingSets(SessionSets(session.first().sessionId, session.maxOf { it.timestampMs }, session.map { LoggedSet(it.weightKg, it.reps, it.rir) }), range)
        }
        val top = working.maxOf { it.weightKg }
        val rpe = working.map { it.rpe }.average()
        val best = working.maxOf { if (it.weightKg > 0f) E1rm.epley(it.weightKg, it.reps) else it.reps.toFloat() }
        return Summary(rpe, best, top, working.filter { it.weightKg == top }.minOf { it.reps })
    }
}
