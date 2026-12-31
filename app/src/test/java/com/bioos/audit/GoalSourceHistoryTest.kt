package com.bioos.audit

import com.bioos.data.db.DailyGoalSnapshotEntity
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.ui.nutrition.goalHistoryText
import org.junit.Assert.*
import org.junit.Test

class GoalSourceHistoryTest {
    private val yesterday = DailyGoalSnapshotEntity("2026-03-31", 3080, 130, 95, 220,
        "FORMULA", "MASS", "AUTO", 12L)

    @Test fun previousFormulaIncludesItsOwnStepsAndIsNotRecreatedFromTheStepLimit() {
        val text = goalHistoryText("2026-04-01", 2820, CalorieMode.ADAPTIVE, yesterday)
        assertTrue(text, "3080 kcal" in text && "2820 kcal" in text)
        assertTrue(text, "krok" in text && "adaptac" in text && "2026-03-31" in text)
    }

    @Test fun manualFormulaAndPreviousAdaptiveGoalAreDistinct() {
        val text = goalHistoryText("2026-04-01", 2115, CalorieMode.FORMULA,
            yesterday.copy(targetKcal = 2244, mode = "ADAPTIVE"))
        assertTrue(text, "2115 kcal" in text && "2244 kcal" in text)
        assertTrue(text, "adaptac" in text && "wzór" in text)
        val manual = goalHistoryText("2026-04-01", 2115, CalorieMode.FORMULA,
            yesterday.copy(source = "USER_OVERRIDE"))
        assertTrue(manual, "ręczn" in manual)
    }

    @Test fun missingOrUnrelatedDayHasNoInventedPriorTarget() {
        for (row in listOf(null, yesterday.copy(dayKey = "2026-03-30"),
            yesterday.copy(dayKey = "2026-04-01"), yesterday.copy(dayKey = "2026-04-02"))) {
            val text = goalHistoryText("2026-04-01", 2777, CalorieMode.FORMULA, row)
            assertFalse(text, "3080" in text)
            assertTrue(text, "2777" in text && "Brak" in text)
        }
    }
}
