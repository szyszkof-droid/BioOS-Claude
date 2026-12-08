package com.bioos.domain.strength

/** Klasyfikacja trendu pojedynczego ćwiczenia na podstawie ostatnich sesji. */
enum class ExerciseTrendKind {
    PROGRESSING,
    /** 1–2 sesje bez nowego rekordu (normalna faza budowania powtórzeń przed osiągnięciem progu stagnacji 3 sesji). */
    STEADY,
    /** Co najmniej 3 kolejne sesje bez poprawy wyniku — sygnał do podmiany ćwiczenia lub deloadu. */
    STAGNANT,
    REGRESSING,
    INSUFFICIENT_DATA
}

/** Trend ćwiczenia: liczba sesji bez progresu, e1RM z ostatniej i poprzedniej sesji oraz sygnał do rotacji / deloadu. */
data class ExerciseTrend(
    val exerciseKey: String,
    val group: MuscleGroup?,
    val kind: ExerciseTrendKind,
    val sessionsCount: Int,
    val stalledSessions: Int,
    val latestBestE1rm: Float?,
    val previousBestE1rm: Float?,
    val changePct: Double?,
    val needsSwapOrDeload: Boolean
)

/**
 * Zmiana siły w ostatnich 4 tygodniach względem poprzednich 4 (do reguły 9: „siła wyraźnie spada”)
 * oraz analiza trendu progresji / stagnacji ćwiczeń (Etap 1).
 * Dla każdego ćwiczenia z katalogu porównujemy wynik najlepszej serii (ciężar × powtórzenia; dla ruchu z masą ciała — powtórzenia)
 * w oknie ostatnim i poprzednim (min. 2 sesje w każdym). Wynik = średnia zmian; [weakestGroup] = grupa ćwiczenia z największym spadkiem.
 */
object StrengthTrend {
    data class Result(val changePct: Double?, val weakestGroup: MuscleGroup?, val compared: Int)

    private const val DAY_MS = 24L * 3600 * 1000
    private const val REGRESSION_DROP_THRESHOLD = -0.05

    fun compute(records: List<SetRecord>, nowMs: Long, windowDays: Int = 28, minExercises: Int = 2, minSessions: Int = 2): Result {
        val w = windowDays * DAY_MS
        val changes = mutableListOf<Pair<MuscleGroup, Double>>()
        for ((key, rs) in records.groupBy { it.exerciseKey }) {
            val group = ExerciseCatalog.get(key)?.group ?: continue // ćwiczenia własne nie mają grupy
            val recent = rs.filter { it.timestampMs in (nowMs - w)..nowMs }
            val prior = rs.filter { it.timestampMs in (nowMs - 2 * w) until (nowMs - w) }
            if (recent.map { it.sessionId }.distinct().size < minSessions) continue
            if (prior.map { it.sessionId }.distinct().size < minSessions) continue
            val r = best(recent); val p = best(prior)
            if (p <= 0f) continue
            changes += group to ((r - p) / p).toDouble()
        }
        if (changes.size < minExercises) return Result(null, null, changes.size)
        val avg = changes.map { it.second }.average()
        val weakest = changes.minByOrNull { it.second }?.takeIf { it.second < 0 }?.first
        return Result(Math.round(avg * 1000) / 1000.0, weakest, changes.size)
    }

    /**
     * Analizuje trend progresji/stagnacji dla każdego ćwiczenia z historii serii.
     * Gdy ćwiczenie nie notuje progresu przez co najmniej [stallThreshold] kolejne sesje ([DoubleProgression.STALL_NOTICE_AFTER] = 3),
     * otrzymuje status [ExerciseTrendKind.STAGNANT] oraz `needsSwapOrDeload = true` (gotowe wejście do propozycji rotacji w Etapie 2).
     */
    fun analyzeExercises(
        records: List<SetRecord>,
        stallThreshold: Int = DoubleProgression.STALL_NOTICE_AFTER
    ): List<ExerciseTrend> {
        return records.groupBy { it.exerciseKey }.map { (key, rs) ->
            val group = ExerciseCatalog.get(key)?.group
            val sessions = SessionGrouper.group(rs).filter { it.sets.isNotEmpty() }
            if (sessions.size < 2) {
                val singleE1rm = sessions.firstOrNull()?.let(::bestE1rm)
                ExerciseTrend(
                    exerciseKey = key,
                    group = group,
                    kind = ExerciseTrendKind.INSUFFICIENT_DATA,
                    sessionsCount = sessions.size,
                    stalledSessions = 0,
                    latestBestE1rm = singleE1rm,
                    previousBestE1rm = null,
                    changePct = null,
                    needsSwapOrDeload = false
                )
            } else {
                val stalled = DoubleProgression.stalledSessions(sessions)
                val latestScore = DoubleProgression.bestScore(sessions[0])
                val prevScore = DoubleProgression.bestScore(sessions[1])
                val latestE1rm = bestE1rm(sessions[0])
                val prevE1rm = bestE1rm(sessions[1])
                val changePct = if (prevScore > 0f) {
                    Math.round(((latestScore - prevScore) / prevScore).toDouble() * 1000.0) / 1000.0
                } else null
                val kind = when {
                    stalled >= stallThreshold -> ExerciseTrendKind.STAGNANT
                    changePct != null && changePct <= REGRESSION_DROP_THRESHOLD -> ExerciseTrendKind.REGRESSING
                    latestScore > prevScore -> ExerciseTrendKind.PROGRESSING
                    else -> ExerciseTrendKind.STEADY
                }
                ExerciseTrend(
                    exerciseKey = key,
                    group = group,
                    kind = kind,
                    sessionsCount = sessions.size,
                    stalledSessions = stalled,
                    latestBestE1rm = latestE1rm,
                    previousBestE1rm = prevE1rm,
                    changePct = changePct,
                    needsSwapOrDeload = stalled >= stallThreshold
                )
            }
        }.sortedBy { it.exerciseKey }
    }

    private fun bestE1rm(session: SessionSets): Float =
        session.sets.maxOf { set ->
            if (set.weightKg > 0f) E1rm.epley(set.weightKg, set.reps) else set.reps.toFloat()
        }

    private fun best(rs: List<SetRecord>): Float = rs.maxOf { if (it.weightKg > 0f) it.weightKg * it.reps else it.reps.toFloat() }
}
