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
 * Dla każdego ćwiczenia z katalogu porównujemy najlepszą serię wg e1RM (Epley; dla ruchu z masą ciała — powtórzenia; lżejsze rozgrzewki
 * mają niższe e1RM, więc nie decydują) w oknie ostatnim i poprzednim (min. 2 sesje w każdym). Wynik = średnia zmian;
 * [weakestGroup] = grupa ćwiczenia z największym spadkiem.
 * Dołożenie ciężaru (ADD_LOAD w double progression, np. 60 kg × 12 → 62,5 kg × 8) obniża e1RM tylko przez powrót do dolnej granicy powtórzeń —
 * gdy ciężar wzrósł, a powtórzenia są w zakresie ćwiczenia (≥ dolna granica), nie jest to regresja (zmiana ≥ 0).
 */
object StrengthTrend {
    data class Result(val changePct: Double?, val weakestGroup: MuscleGroup?, val compared: Int)

    private const val DAY_MS = 24L * 3600 * 1000
    private const val REGRESSION_DROP_THRESHOLD = -0.05

    /** Najlepsza seria wg siły: ciężar, powtórzenia i wynik (e1RM albo powtórzenia dla masy ciała). */
    private data class Best(val weightKg: Float, val reps: Int, val score: Float)

    private fun score(weightKg: Float, reps: Int): Float = if (weightKg > 0f) E1rm.epley(weightKg, reps) else reps.toFloat()

    private fun best(sets: List<Pair<Float, Int>>): Best = sets.map { (w, r) -> Best(w, r, score(w, r)) }.maxWith(compareBy({ it.score }, { it.weightKg }))

    private fun working(session: SessionSets, range: RepRange) =
        DoubleProgression.workingSets(session, range).map { it.weightKg to it.reps }

    private fun rangeOf(exerciseKey: String): RepRange = ExerciseCatalog.get(exerciseKey)?.repRange ?: ProgressionSpec.CUSTOM.repRange

    /** Wyższy ciężar przy powtórzeniach w zakresie (bez porażki): spadek e1RM wynika tylko z powrotu do dolnej granicy powtórzeń. */
    private fun isLoadStepUp(newer: Best, older: Best, range: RepRange): Boolean =
        newer.weightKg > older.weightKg && newer.reps >= range.min

    /** Względna zmiana siły [newer] względem [older]; po dołożeniu ciężaru z powtórzeniami w zakresie spadek e1RM nie jest regresją. */
    private fun strengthChange(newer: Best, older: Best, range: RepRange): Double {
        val raw = ((newer.score - older.score) / older.score).toDouble()
        return if (raw < 0 && isLoadStepUp(newer, older, range)) 0.0 else raw
    }

    fun compute(records: List<SetRecord>, nowMs: Long, windowDays: Int = 28, minExercises: Int = 2, minSessions: Int = 2): Result {
        val w = windowDays * DAY_MS
        val changes = mutableListOf<Pair<MuscleGroup, Double>>()
        for ((key, rs) in records.comparableSets().groupBy { it.exerciseKey }) {
            val group = ExerciseCatalog.get(key)?.group ?: continue // ćwiczenia własne nie mają grupy
            val recent = rs.filter { it.timestampMs in (nowMs - w)..nowMs }
            val prior = rs.filter { it.timestampMs in (nowMs - 2 * w) until (nowMs - w) }
            if (recent.map { it.sessionId }.distinct().size < minSessions) continue
            if (prior.map { it.sessionId }.distinct().size < minSessions) continue
            val range = rangeOf(key)
            fun workInWindow(rows: List<SetRecord>) = SessionGrouper.group(rows).flatMap { working(it, range) }
            val r = best(workInWindow(recent))
            val p = best(workInWindow(prior))
            if (p.score <= 0f) continue
            changes += group to strengthChange(r, p, rangeOf(key))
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
        return records.comparableSets().groupBy { it.exerciseKey }.map { (key, rs) ->
            val group = ExerciseCatalog.get(key)?.group
            val sessions = SessionGrouper.group(rs).filter { it.sets.isNotEmpty() }
            if (sessions.size < 2) {
                val singleE1rm = sessions.firstOrNull()?.let { best(working(it, rangeOf(key))).score }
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
                val range = rangeOf(key)
                val stalled = DoubleProgression.stalledSessions(sessions, range)   // ta sama reguła postępu co w progresji (krok ciężaru ≠ stagnacja)
                val latest = best(working(sessions[0], range))
                val prev = best(working(sessions[1], range))
                val latestE1rm = latest.score
                val prevE1rm = prev.score
                val changePct = if (prev.score > 0f) {
                    Math.round(strengthChange(latest, prev, range) * 1000.0) / 1000.0
                } else null
                val kind = when {
                    stalled >= stallThreshold -> ExerciseTrendKind.STAGNANT
                    changePct != null && changePct <= REGRESSION_DROP_THRESHOLD -> ExerciseTrendKind.REGRESSING
                    DoubleProgression.workingSets(sessions[0], range).any { it.reps < range.min } -> ExerciseTrendKind.STEADY
                    DoubleProgression.isProgress(sessions[0], sessions[1], range) -> ExerciseTrendKind.PROGRESSING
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

}
