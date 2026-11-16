package com.bioos.domain.strength

/**
 * Zmiana siły w ostatnich 4 tygodniach względem poprzednich 4 (do reguły 9: „siła wyraźnie spada”).
 * Dla każdego ćwiczenia z katalogu porównujemy wynik najlepszej serii (ciężar × powtórzenia; dla ruchu z masą ciała — powtórzenia)
 * w oknie ostatnim i poprzednim (min. 2 sesje w każdym). Wynik = średnia zmian; [weakestGroup] = grupa ćwiczenia z największym spadkiem.
 */
object StrengthTrend {
    data class Result(val changePct: Double?, val weakestGroup: MuscleGroup?, val compared: Int)

    private const val DAY_MS = 24L * 3600 * 1000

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

    private fun best(rs: List<SetRecord>): Float = rs.maxOf { if (it.weightKg > 0f) it.weightKg * it.reps else it.reps.toFloat() }
}
