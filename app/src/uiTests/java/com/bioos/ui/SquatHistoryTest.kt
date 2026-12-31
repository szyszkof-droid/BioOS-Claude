package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.*
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.WeekExercise
import com.bioos.ui.newui.WeekExerciseSetsScreen
import com.bioos.ui.newui.StrengthHistoryScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class SquatHistoryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun selectedWeekShowsOnlyFinishedSessionsAndResolvesLegacyExerciseNames() {
        val db = Room.inMemoryDatabaseBuilder(rule.activity, BioDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.bioDao()
            val zone = ZoneId.of("Europe/Warsaw")
            val start = LocalDate.of(2026, 10, 21)
            val title = "Wyciskanie sztangi leżąc"
            runBlocking(Dispatchers.IO) {
                suspend fun set(day: LocalDate, name: String, kg: Float, finished: Boolean, id: String?) {
                    val time = day.atStartOfDay(zone).toInstant().toEpochMilli()
                    val session = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = time,
                        endedAtMs = if (finished) time + 60000 else null))
                    dao.insertStrengthSet(StrengthSetEntity(sessionId = session, exerciseId = id, exerciseName = name,
                        weightKg = kg, reps = 8, rir = 2, restSecondsBeforeSet = 90, peakBpm = null,
                        startBpm = null, timestampMs = time + 30000))
                }
                set(start.minusDays(1), title, 90f, true, "bench_bb")
                set(start, title, 42.5f, true, null)
                set(start.plusDays(6), title, 45f, true, "bench_bb")
                set(start.plusWeeks(1), title, 91f, true, null)
                set(start, title, 92f, false, "bench_bb")
                set(start, "Wiosłowanie", 93f, true, "row_bb")
            }
            rule.setContent {
                BioThemeSwitch(NewUiFlag(initial = true)) {
                    WeekExerciseSetsScreen(dao, WeekExercise("bench_bb", title, "Triceps", start), zone) {}
                }
            }
            for (value in listOf("42,5", "45")) {
                val row = hasText("Seria 1 · $value kg × 8 powt.")
                rule.waitUntil(5000) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()
                }
            }
            rule.onNodeWithText("WYKONANE SERIE · 2").assertExists()
            for ((day, expectedWeight) in listOf("21.10.2026" to "42,5", "27.10.2026" to "45")) {
                rule.onNodeWithText("$day · 00:00").performClick()
                val expectedSet = hasText("1. $expectedWeight kg × 8 · RIR 2")
                rule.waitUntil(5000) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    rule.onAllNodes(expectedSet).fetchSemanticsNodes().isNotEmpty()
                }
                rule.onNodeWithTag("strength_summary").assertExists()
                rule.onNodeWithText("Wróć do serii ćwiczenia").performClick()
                rule.onNodeWithText(title).assertExists()
                rule.onNodeWithText("WYKONANE SERIE · 2").assertExists()
            }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
        }
    }

    private fun awaitCard(id: Long, content: SemanticsMatcher) {
        val tag = "progress_session_$id"
        try {
            rule.onNodeWithTag("progress_history").performScrollToKey(id)
            rule.waitUntil(10000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                rule.onAllNodes(hasTestTag(tag) and content).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        } catch (failure: Throwable) {
            for (raw in listOf(false, true)) {
                runCatching { println(rule.onRoot(useUnmergedTree = raw).printToString()) }
            }
            throw failure
        }
    }

    @Test fun olderSetArrivesAfterFilteringAndNewerCardGrows() {
        val db = Room.inMemoryDatabaseBuilder(rule.activity, BioDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.bioDao()
            suspend fun add(id: Long, time: Long, kg: Float) {
                dao.insertStrengthSet(StrengthSetEntity(sessionId = id, exerciseId = "squat_bb",
                    exerciseName = "Przysiad ze sztangą", weightKg = kg, reps = 8, rir = 2,
                    restSecondsBeforeSet = 60, peakBpm = null, startBpm = null, timestampMs = time))
            }
            val (old, recent) = runBlocking(Dispatchers.IO) {
                suspend fun finished(time: Long) = dao.insertSession(WorkoutSessionEntity(
                    type = SessionType.STRENGTH, startedAtMs = time, endedAtMs = time + 600000))
                val old = finished(1000)
                val recent = finished(90000000)
                add(old, 1100, 40f)
                add(recent, 90000100, 50f)
                old to recent
            }
            rule.runOnUiThread { rule.activity.setContent {
                BioThemeSwitch(NewUiFlag(initial = true)) { StrengthHistoryScreen(dao, emptySet()) }
            } }
            rule.onNodeWithText("Cały okres").performClick()
            rule.onNodeWithTag("history_pick_exercise").performClick()
            rule.onNodeWithTag("extra_exercise_search").performTextInput("przysiad ze sztanga")
            rule.onNodeWithText("Przysiad ze sztangą").performClick()
            val first = hasText("Seria 1 · 40 kg × 8 powt.")
            val second = hasText("Seria 2 · 45 kg × 8 powt.")
            awaitCard(old, first)
            rule.onNodeWithTag("progress_session_$old").assert(!second)
            runBlocking(Dispatchers.IO) { add(old, 1200, 45f) }
            awaitCard(old, first and second)
            runBlocking(Dispatchers.IO) { repeat(6) { add(recent, 90000200L + it, 55f) } }
            awaitCard(recent, hasText("Seria 7 · 55 kg × 8 powt."))
            awaitCard(old, first and second)
            rule.onNodeWithTag("progress_session_$old").assert(!hasText("55 kg", substring = true))
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
        }
    }

    @Test fun squatSetsAppearInOrderUnderTheCorrectTrainingDate() {
        val db = Room.inMemoryDatabaseBuilder(rule.activity, BioDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.bioDao()
            val (older, newer) = runBlocking(Dispatchers.IO) {
                suspend fun workout(day: Int, firstKg: Float, firstReps: Int, lastKg: Float, lastReps: Int): Long {
                    val time = LocalDate.of(2026, 12, day).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val id = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = time, endedAtMs = time + 600000))
                    suspend fun add(key: String?, name: String, weight: Float, reps: Int, offset: Long) {
                        dao.insertStrengthSet(StrengthSetEntity(sessionId = id, exerciseId = key, exerciseName = name,
                            weightKg = weight, reps = reps, rir = 2, restSecondsBeforeSet = 60, peakBpm = null,
                            startBpm = null, timestampMs = time + offset))
                    }
                    add("squat_bb", "Przysiad ze sztangą", lastKg, lastReps, 300000)
                    add("row_bb", "Wiosłowanie", 90f, 3, 120000)
                    add(null, "Przysiad ze sztangą", firstKg, firstReps, 60000)
                    add(null, "Wyciskanie hantli na skosie 30°", if (day == 2) 20f else 22.5f, 10, 360000)
                    add(null, "Wyciskanie hantli na skosie 45°", 32f, 6, 400000)
                    add(null, "Wyciskanie hantli na skosie 30°", if (day == 2) 22.5f else 24f, 8, 420000)
                    return id
                }
                workout(2, 40f, 10, 45f, 8) to workout(5, 47.5f, 8, 50f, 6)
            }
            rule.runOnUiThread { rule.activity.setContent {
                BioThemeSwitch(NewUiFlag(initial = true)) { StrengthHistoryScreen(dao, emptySet()) }
            } }
            rule.onNodeWithText("Cały okres").performClick()
            rule.onNodeWithTag("history_pick_exercise").performClick()
            rule.onNodeWithTag("extra_exercise_search").performTextInput("przysiad ze sztanga")
            rule.onNodeWithText("Przysiad ze sztangą").performClick()
            val list = rule.onNodeWithTag("progress_history")
            fun checkSession(id: Long, date: String, first: String, second: String) {
                val tag = "progress_session_$id"
                // Klucz jest stabilny przy zmianie wysokości kart. Nie szukaj celu przez
                // kolejne przewinięcia w czasie, gdy dopiero montuje się lista po filtrze.
                awaitCard(id, hasText(date) and hasText(first) and hasText(second))
                rule.onNodeWithTag(tag).assert(hasText(date) and hasText(first) and hasText(second))
                    .assert(!hasText("90 kg", substring = true))
                    .assert(!hasText("Seria 3", substring = true))
            }
            checkSession(newer, "05.12.2026 · 18:00", "Seria 1 · 47,5 kg × 8 powt.", "Seria 2 · 50 kg × 6 powt.")
            checkSession(older, "02.12.2026 · 18:00", "Seria 1 · 40 kg × 10 powt.", "Seria 2 · 45 kg × 8 powt.")
            list.performScrollToIndex(0)
            rule.onNodeWithText("Wyczyść filtr ćwiczenia").performClick()
            rule.onNodeWithText("Własne ćwiczenia").performClick()
            rule.onNodeWithText("Własne").assertIsSelected()
            // Otwarcie selektora rozpoczyna nową obserwację Room z pustą listą początkową.
            rule.waitUntil(10_000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                rule.onAllNodes(hasText("Wyciskanie hantli na skosie 45°")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Wyciskanie hantli na skosie 45°").assertExists()
            rule.onNodeWithText("Wyciskanie hantli na skosie 30°").performClick()
            rule.onNodeWithText("Historia własnego ćwiczenia").assertExists()
            checkSession(newer, "05.12.2026 · 18:00", "Seria 1 · 22,5 kg × 10 powt.", "Seria 2 · 24 kg × 8 powt.")
            checkSession(older, "02.12.2026 · 18:00", "Seria 1 · 20 kg × 10 powt.", "Seria 2 · 22,5 kg × 8 powt.")
        } finally {
            rule.runOnUiThread { rule.activity.setContent { } }
            rule.waitForIdle()
            db.close()
        }
    }
}
