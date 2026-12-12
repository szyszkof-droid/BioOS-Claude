package com.bioos.domain.cardio

import com.bioos.domain.profile.UserProfile
import com.bioos.domain.readiness.DayPlan
import com.bioos.domain.training.WeeklySplitCalculator
import java.util.Locale

enum class CardioProgressionStatus {
    /** Stabilna baza tlenowa (≥ 75% czasu w Z2 i dryf < 5%) — wydłużenie czasu sesji o +5 min. */
    PROGRESS_DURATION,
    /** Utrzymanie bazowego lub górnego czasu sesji (brak historii tętna, powrót po przerwie, umiarkowany dryf 5–10% lub osiągnięta górna granica). */
    STEADY,
    /** Wysoki dryf tętna (> 10%) w ostatniej sesji — skrócenie lub utrzymanie krótszego czasu sesji. */
    HOLD_HIGH_DRIFT,
    /** Zbyt mały udział Strefy 2 (< 60%) w ostatniej sesji — najpierw kontrola tempa bez wydłużania czasu. */
    HOLD_LOW_Z2,
    /** Dzień odpoczynku z decyzji dnia — odpuszczenie sesji cardio. */
    REST_DAY
}

data class CardioPlanRecommendation(
    val plannedZone2Sessions: Int,
    val plannedZone2OwnDays: Int,
    val plannedZone2AfterStrength: Int,
    val plannedIntervalSessions: Int,
    val plannedWeeklyMinutes: Int,
    val completedWeeklySessions: Int,
    val completedWeeklyMinutes: Int,
    val targetMinutes: Int,
    val targetZone2: IntRange,
    val status: CardioProgressionStatus,
    val hiitAllowedToday: Boolean,
    val headline: String,
    val reason: String
)

/**
 * Autopilot i progresja cardio (Etap 2):
 * - wylicza tygodniowy plan sesji Strefy 2 i interwałów z [WeeklySplitCalculator],
 * - zlicza wykonane sesje cardio (≥ 15 min) w ostatnich 7 dniach,
 * - dobiera docelowy czas dzisiejszej sesji Strefy 2 na podstawie jakości i rzeczywistego czasu trwania sesji
 *   z ostatnich 14 dni (% w Z2 oraz dryfu Pa:HR / HR) oraz dzisiejszej gotowości ([DayPlan]).
 */
object CardioProgression {
    const val MIN_COUNTED_SESSION_MINUTES = 15
    const val MIN_QUALIFYING_PROGRESSION_MINUTES = 20
    const val PROGRESSION_WINDOW_DAYS = 14
    const val DEFAULT_BASE_MINUTES = 30
    const val MIN_TARGET_MINUTES = 25
    const val MAX_STANDARD_MINUTES = 50
    const val MAX_HIGH_PRIORITY_MINUTES = 60
    const val STEP_MINUTES = 5
    const val STABLE_Z2_MIN_PCT = 75
    const val LOW_Z2_THRESHOLD_PCT = 60
    private const val DAY_MS = 24L * 3600 * 1000L

    fun recommend(
        profile: UserProfile,
        recentSessions: List<CardioSessionRow>,
        zone2Target: IntRange,
        dayPlan: DayPlan = DayPlan.FULL,
        nowMs: Long,
        heavyLegsBlocked: Boolean = false,
        heavyLegsReason: String? = null
    ): CardioPlanRecommendation {
        val split = WeeklySplitCalculator.compute(profile.trainingDays, profile.priorities)
        val plannedZ2 = split?.zone2Sessions ?: 0
        val plannedOwn = split?.zone2OwnDays ?: 0
        val plannedAfterStrength = split?.zone2StackedSessions ?: 0
        val plannedIntervals = split?.intervalSessions ?: 0
        val plannedWeeklyMin = split?.zone2MinutesTotal ?: 0
        val baseMin = (split?.zone2MinutesPerSession?.takeIf { it > 0 } ?: DEFAULT_BASE_MINUTES)
            .coerceIn(MIN_TARGET_MINUTES, MAX_HIGH_PRIORITY_MINUTES)
        val priorityCap = if (profile.priorities.zone2 >= 3) MAX_HIGH_PRIORITY_MINUTES else MAX_STANDARD_MINUTES
        // F1: limit nigdy nie może być niższy niż czas bazowy wynikający z podziału tygodnia (np. 60 min przy priorytecie 1 i 2 sesjach)
        val maxMin = maxOf(baseMin, priorityCap)

        val window7dStartMs = nowMs - 7L * DAY_MS
        val window14dStartMs = nowMs - PROGRESSION_WINDOW_DAYS * DAY_MS
        val finished = recentSessions
            .filter { it.endedAtMs != null && it.endedAtMs > it.startedAtMs }
            .sortedByDescending { it.startedAtMs }

        val completed7d = finished.filter { row ->
            row.startedAtMs in window7dStartMs..nowMs &&
                (row.endedAtMs!! - row.startedAtMs) >= MIN_COUNTED_SESSION_MINUTES * 60_000L
        }
        val completedSessions = completed7d.size
        val completedMinutes = completed7d.sumOf { ((it.endedAtMs!! - it.startedAtMs) / 60_000L).toInt() }

        // Wszystkie sesje kwalifikujące się do oceny jakości (≥ 20 min i z pomiarem tętna)
        val allQualifying = finished.filter { row ->
            val durMin = (row.endedAtMs!! - row.startedAtMs) / 60_000L
            durMin >= MIN_QUALIFYING_PROGRESSION_MINUTES && row.zone2Pct != null
        }
        // F2: do progresji bierzemy wyłącznie sesje z ostatnich 14 dni; starsze oznaczają powrót do bazy po przerwie
        val evaluated = allQualifying.filter { it.startedAtMs in window14dStartMs..nowMs }

        val latest = evaluated.firstOrNull()
        val pl = Locale.forLanguageTag("pl-PL")

        var rawTarget = baseMin
        var status = CardioProgressionStatus.STEADY
        val baseReason: String

        if (latest == null) {
            baseReason = if (allQualifying.isNotEmpty()) {
                "Przerwa w sesjach z pomiarem tętna (> $PROGRESSION_WINDOW_DAYS dni) — wracamy do bazowego czasu $baseMin min w Strefie 2 (${zone2Target.first}–${zone2Target.last} bpm)."
            } else {
                "Buduj bazę tlenową w Strefie 2 (${zone2Target.first}–${zone2Target.last} bpm) przez ok. $baseMin min."
            }
        } else {
            val z2 = latest.zone2Pct ?: 0
            val drift = latest.hrDriftPct
            when {
                drift != null && drift > 10.0 -> {
                    rawTarget = (baseMin - STEP_MINUTES).coerceAtLeast(MIN_TARGET_MINUTES)
                    status = CardioProgressionStatus.HOLD_HIGH_DRIFT
                    baseReason = String.format(
                        pl,
                        "Ostatnia sesja miała wysoki dryf (%+.1f%% > 10%%) — cel na dziś: %d min i spokojniejsze tempo w Strefie 2.",
                        drift,
                        rawTarget
                    )
                }
                z2 < LOW_Z2_THRESHOLD_PCT -> {
                    rawTarget = baseMin
                    status = CardioProgressionStatus.HOLD_LOW_Z2
                    baseReason = "W ostatniej sesji tylko $z2% czasu w Strefie 2 — utrzymaj $rawTarget min i zwolnij, gdy tętno przekracza ${zone2Target.last} bpm."
                }
                drift != null && drift < 5.0 && z2 >= STABLE_Z2_MIN_PCT -> {
                    val stableRecent = evaluated.take(3).takeWhile { s ->
                        (s.zone2Pct ?: 0) >= STABLE_Z2_MIN_PCT && s.hrDriftPct != null && s.hrDriftPct < 5.0
                    }
                    val durations = stableRecent
                        .map { ((it.endedAtMs!! - it.startedAtMs) / 60_000L).toInt() }
                        .sorted()
                    val medianRaw = durations[(durations.size - 1) / 2]
                    val medianRounded = ((medianRaw + 2) / STEP_MINUTES) * STEP_MINUTES
                    // F2: jeśli użytkownik robił już stabilnie dłuższe sesje (np. 60 min), nie obniżamy mu celu poniżej wykonanej mediany (do MAX_HIGH_PRIORITY_MINUTES)
                    val effectiveMax = maxOf(maxMin, medianRounded.coerceAtMost(MAX_HIGH_PRIORITY_MINUTES))
                    // F2: cel = min(effectiveMax, max(baseMin, mediana_wykonanych + 5 min))
                    val candidate = (medianRounded + STEP_MINUTES).coerceAtMost(effectiveMax)
                    rawTarget = maxOf(baseMin, candidate)
                    // R1: przyrost czasu liczymy względem faktycznie wykonanego czasu (medianRounded), a nie czasu bazowego (baseMin)
                    val actualDelta = rawTarget - medianRounded
                    when {
                        medianRounded + STEP_MINUTES <= baseMin -> {
                            status = CardioProgressionStatus.STEADY
                            baseReason = String.format(
                                pl,
                                "Stabilna sesja (%d min, %d%% w Z2, dryf %+.1f%%), ale krótsza od bazy — dąż do pełnych %d min przed kolejnym wydłużeniem.",
                                medianRaw,
                                z2,
                                drift,
                                baseMin
                            )
                        }
                        actualDelta <= 0 -> {
                            status = CardioProgressionStatus.STEADY
                            baseReason = String.format(
                                pl,
                                "Stabilna baza tlenowa (%d%% w Z2, dryf %+.1f%% < 5%%) — utrzymaj %d min (górna granica celu).",
                                z2,
                                drift,
                                rawTarget
                            )
                        }
                        else -> {
                            status = CardioProgressionStatus.PROGRESS_DURATION
                            baseReason = String.format(
                                pl,
                                "Stabilna baza tlenowa (%d%% w Z2, dryf %+.1f%% < 5%%) — progresja czasu sesji o +%d min (cel: %d min).",
                                z2,
                                drift,
                                actualDelta,
                                rawTarget
                            )
                        }
                    }
                }
                else -> {
                    rawTarget = baseMin
                    status = CardioProgressionStatus.STEADY
                    baseReason = if (drift != null) {
                        String.format(
                            pl,
                            "Umiarkowany dryf (%+.1f%%) przy %d%% w Z2 — utrzymaj docelowe %d min przed kolejnym wydłużeniem.",
                            drift,
                            z2,
                            rawTarget
                        )
                    } else {
                        "Ostatnia sesja: $z2% w Strefie 2 — utrzymaj docelowe $rawTarget min."
                    }
                }
            }
        }

        val hiitAllowed = plannedIntervals > 0 &&
            dayPlan == DayPlan.FULL &&
            status != CardioProgressionStatus.HOLD_HIGH_DRIFT &&
            !heavyLegsBlocked

        val targetMinutes: Int
        val finalStatus: CardioProgressionStatus
        val headline: String
        val reason: String

        val totalPlannedSessions = plannedZ2 + plannedIntervals
        // F5: completedMinutes to łączny czas sesji cardio ≥ 15 min, więc etykieta mówi wprost „min cardio”
        val weekProgressText = if (totalPlannedSessions > 0) {
            "Tydzień (7 dni): $completedSessions/$totalPlannedSessions sesji ($completedMinutes/$plannedWeeklyMin min cardio)"
        } else {
            "Ostatnie 7 dni: $completedSessions sesji ($completedMinutes min cardio)"
        }

        when (dayPlan) {
            DayPlan.REST -> {
                targetMinutes = 0
                finalStatus = CardioProgressionStatus.REST_DAY
                headline = "$weekProgressText • dziś odpoczynek"
                reason = "Decyzja dnia: odpoczynek — pomiń dziś sesję cardio i zadbaj o regenerację."
            }
            DayPlan.LIGHT -> {
                targetMinutes = rawTarget.coerceAtMost(DEFAULT_BASE_MINUTES)
                finalStatus = status
                headline = "$weekProgressText • lekki dzień: do $targetMinutes min Z2"
                reason = "Decyzja dnia: lekki dzień — spokojny marsz lub Strefa 2 do $targetMinutes min (bez interwałów)."
            }
            DayPlan.REDUCED, DayPlan.FULL -> {
                targetMinutes = rawTarget
                finalStatus = status
                val stackedNote = if (plannedAfterStrength > 0) " (w tym ${plannedAfterStrength}× po sile)" else ""
                headline = "$weekProgressText$stackedNote • cel sesji: $targetMinutes min"
                val intervalNote = when {
                    plannedIntervals <= 0 -> ""
                    heavyLegsBlocked -> " " + (heavyLegsReason ?: "Interwały 4×4 wstrzymane w oknie 24 h od ciężkiego dnia nóg.")
                    hiitAllowed -> " Interwały 4×4 (${plannedIntervals}×/tydz.): dozwolone w osobnym dniu od siły."
                    else -> " Interwały 4×4 (${plannedIntervals}×/tydz.): odłóż na dzień z pełną gotowością i niskim dryfem."
                }
                reason = baseReason + intervalNote
            }
        }

        return CardioPlanRecommendation(
            plannedZone2Sessions = plannedZ2,
            plannedZone2OwnDays = plannedOwn,
            plannedZone2AfterStrength = plannedAfterStrength,
            plannedIntervalSessions = plannedIntervals,
            plannedWeeklyMinutes = plannedWeeklyMin,
            completedWeeklySessions = completedSessions,
            completedWeeklyMinutes = completedMinutes,
            targetMinutes = targetMinutes,
            targetZone2 = zone2Target,
            status = finalStatus,
            hiitAllowedToday = hiitAllowed,
            headline = headline,
            reason = reason
        )
    }
}
