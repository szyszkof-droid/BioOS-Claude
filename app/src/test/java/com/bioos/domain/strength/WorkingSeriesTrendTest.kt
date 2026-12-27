package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

class WorkingSeriesTrendTest {
    private val now = 1_798_000_000_000L
    private val day = 86_400_000L
    private val bench = checkNotNull(ExerciseCatalog.get("bench_bb"))
    private val keys = listOf("bench_bb", "row_bb", "lat_pulldown")
    private fun session(daysAgo: Int, vararg sets: LoggedSet) =
        SessionSets(daysAgo.toLong() + 1, now - day * daysAgo, sets.toList())
    private fun records(key: String, vararg sessions: SessionSets) =
        sessions.flatMap { s -> s.sets.map { SetRecord(key, s.sessionId, s.timestampMs, it.weightKg, it.reps, it.rir) } }
    private fun set(w: Float, reps: Int, rir: Int = 2) = LoggedSet(w, reps, rir)

    private fun trend(key: String, previous: LoggedSet, vararg latest: LoggedSet) =
        StrengthTrend.analyzeExercises(records(key, session(2, *latest), session(8, previous))).single()

    @Test fun lightRow() {
        val work = set(80f, 9)
        assertEquals(0.0, checkNotNull(trend("row_bb", work, set(70f, 24, 6), work).changePct), 0.001)
    }
    @Test fun lateLightSet() {
        val work = set(70f, 10)
        assertEquals(0.0, checkNotNull(trend("bench_bb", work, work, set(60f, 22, 5)).changePct), 0.001)
    }
    @Test fun lastSetMissed() = assertNotEquals(ExerciseTrendKind.PROGRESSING,
        trend(bench.id, set(80f, 12), set(82.5f, 9), set(82.5f, 4, 0)).kind)
    @Test fun twoOfThreeSetsCompleted() = assertNotEquals(ExerciseTrendKind.PROGRESSING,
        trend(bench.id, set(70f, 12), set(72.5f, 10), set(72.5f, 9), set(72.5f, 3, 0)).kind)
    @Test fun allSetsCompleted() = assertEquals(ExerciseTrendKind.PROGRESSING,
        trend(bench.id, set(70f, 12), set(72.5f, 10), set(72.5f, 9)).kind)

    private fun historyAge(ago: Int, recent: Boolean) {
        val history = listOf(session(ago, set(60f, 12))) + if (recent) listOf(session(1, set(62.5f, 8))) else emptyList()
        val proposed = DoubleProgression.next(bench, history.sortedByDescending { it.timestampMs }, 80f)
        val explained = proposed.withHistoryAge(history, now)
        assertEquals(proposed, explained.copy(reason = proposed.reason))
        if (ago >= 21 && !recent) assertTrue(explained.reason.contains("$ago dni"))
        else assertEquals(proposed.reason, explained.reason)
    }
    @Test fun threeWeeks() = historyAge(21, false)
    @Test fun longPause() = historyAge(45, false)
    @Test fun shorterBreak() = historyAge(19, false)
    @Test fun returnedToExercise() = historyAge(40, true)
}
