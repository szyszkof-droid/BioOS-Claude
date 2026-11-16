package com.bioos.domain.training

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.TrainingPriorities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalConflictsTest {

    private fun w(goal: Goal, days: Int, s: Int, z: Int, i: Int) =
        GoalConflicts.warnings(goal, days, TrainingPriorities(s, z, i))

    @Test fun `redukcja + maksymalna sila + 5 sesji cardio ostrzega i radzi jeden priorytet`() {
        val warnings = w(Goal.CUT, 5, 3, 2, 3)
        assertTrue(warnings.any { it.startsWith("Redukcja") && "5 sesji cardio" in it && GoalConflicts.ADVICE in it })
    }

    @Test fun `granica - 3 sesje cardio przy redukcji i sile 3 nie ostrzegaja, 4 ostrzegaja`() {
        assertTrue(w(Goal.CUT, 5, 3, 1, 1).none { it.startsWith("Redukcja +") })
        assertTrue(w(Goal.CUT, 5, 3, 1, 3).any { it.startsWith("Redukcja +") })
    }

    @Test fun `redukcja z sila ponizej maksimum nie ostrzega o cardio`() =
        assertTrue(w(Goal.CUT, 5, 2, 2, 3).none { it.startsWith("Redukcja +") })

    @Test fun `masa z duza iloscia cardio ostrzega`() =
        assertTrue(w(Goal.MASS, 5, 1, 3, 3).any { it.startsWith("Budowa masy") })

    @Test fun `dwa priorytety na maksimum naraz ostrzegaja, jeden nie`() {
        assertTrue(w(Goal.MAINTAIN, 4, 3, 3, 0).any { "maksimum" in it })
        assertTrue(w(Goal.MAINTAIN, 4, 3, 1, 0).none { "maksimum" in it })
    }

    @Test fun `masa lub redukcja bez priorytetu sily ostrzega, utrzymanie nie`() {
        assertTrue(w(Goal.MASS, 4, 0, 3, 1).any { it.startsWith("Cel „masa”") })
        assertTrue(w(Goal.CUT, 4, 0, 3, 1).any { it.startsWith("Redukcja bez") })
        assertTrue(w(Goal.MAINTAIN, 4, 0, 3, 1).isEmpty())
    }

    @Test fun `spojny plan nie daje ostrzezen`() =
        assertEquals(emptyList<String>(), w(Goal.MASS, 4, 3, 1, 0))

    @Test fun `zerowe priorytety nie daja ostrzezen`() =
        assertEquals(emptyList<String>(), w(Goal.CUT, 4, 0, 0, 0))
}
