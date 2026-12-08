package com.bioos.ui.newui

import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.MuscleRole
import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklyMuscleSummaryTest {
    @Test fun countsThePerformedSetOnceAndResolvesEachGroupLikeAtlas() {
        val own = CustomExerciseDefinition("Nowa nazwa", "", "", null, null, historyName = "Własny skos",
            muscleRoles = mapOf(MuscleGroup.CHEST to MuscleRole.PRIMARY, MuscleGroup.TRICEPS to MuscleRole.ASSISTING))
        val external = FreeDbExerciseEntry("external", "External row", "middle back, lats", "", emptyList(), emptyList(), listOf("biceps"))
        val counts = listOf(ExerciseSetCount(own.ref, 3), ExerciseSetCount(ExerciseRef.fromKey("bench_bb"), 2),
            ExerciseSetCount(ExerciseRef(null, external.name), 1), ExerciseSetCount(ExerciseRef(null, "Nieprzypisane"), 2))
        val summary = weeklyMuscleSummary(counts, mapOf(own.ref.key to own), listOf(external))
        fun sum(group: MuscleGroup) = summary.byGroup.getValue(group.label).sumOf { it.credited.toDouble() }
        assertEquals(8, summary.performed)
        assertEquals(2, summary.unassigned)
        assertEquals(5.0, sum(MuscleGroup.CHEST), 0.0)
        assertEquals(2.5, sum(MuscleGroup.TRICEPS), 0.0)
        assertEquals(1.0, sum(MuscleGroup.BACK), 0.0)
        assertEquals(0.5, sum(MuscleGroup.BICEPS), 0.0)
        assertEquals(0.0, sum(MuscleGroup.GLUTES), 0.0)
        assertEquals("Nowa nazwa", summary.byGroup.getValue("Klatka piersiowa").first().name)
    }
}
