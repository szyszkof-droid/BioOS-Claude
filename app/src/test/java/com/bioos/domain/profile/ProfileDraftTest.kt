package com.bioos.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileDraftTest {

    private fun fullDraft() = ProfileDraft(
        age = "30", height = "180", weight = "80,5", targetWeight = "88", goal = Goal.MASS, pace = "0,25",
        experience = Experience.BEGINNER, trainingDays = 3,
        priorityStrength = 3, priorityZone2 = 1, priorityIntervals = 0, equipment = Equipment.HOME,
        injuries = " kolano ", diet = Diet.VEGETARIAN, lactoseFree = true, maxCookMinutes = "30",
        hrMax = "", allergies = "Orzechy, jaja", wontEat = "", dislikes = "brokuły",
        sex = Sex.FEMALE, safetyAck = true
    )

    @Test fun `pusty formularz - wszystkie wybory wymagane, brak ukrytych domyslnych`() {
        val r = ProfileDraft().build()
        assertNull(r.profile)
        val fields = r.errors.map { it.field }.toSet()
        assertTrue(
            fields.containsAll(
                setOf(
                    ProfileField.AGE, ProfileField.HEIGHT, ProfileField.WEIGHT, ProfileField.GOAL,
                    ProfileField.EXPERIENCE, ProfileField.TRAINING_DAYS, ProfileField.EQUIPMENT,
                    ProfileField.DIET, ProfileField.COOK_MINUTES
                )
            )
        )
    }

    @Test fun `poprawny formularz buduje profil, przecinek dziesietny dziala`() {
        val r = fullDraft().build()
        assertTrue(r.isValid)
        val p = r.profile!!
        assertEquals(80.5f, p.weightKg)
        assertEquals(0.25f, p.paceKgPerWeek)
        assertEquals("kolano", p.injuries)
        assertEquals(listOf("orzechy", "jaja"), p.allergies)
        assertTrue(p.lactoseFree)
        assertNull(p.hrMaxBpm)
    }

    @Test fun `utrzymanie nie wymaga tempa`() {
        val r = fullDraft().copy(goal = Goal.MAINTAIN, pace = "", targetWeight = "").build()
        assertTrue(r.isValid)
        assertEquals(0f, r.profile!!.paceKgPerWeek)
    }

    @Test fun `priorytety treningu sa wymagane - brak ukrytych domyslnych`() {
        val r = fullDraft().copy(priorityZone2 = null).build()
        assertEquals(listOf(ProfileField.PRIORITIES), r.errors.map { it.field })
        assertEquals(TrainingPriorities(3, 1, 0), fullDraft().build().profile!!.priorities)
    }

    @Test fun `trzy zerowe priorytety to blad walidacji`() {
        val r = fullDraft().copy(priorityStrength = 0, priorityZone2 = 0, priorityIntervals = 0).build()
        assertEquals(listOf(ProfileField.PRIORITIES), r.errors.map { it.field })
    }

    @Test fun `masa wymaga tempa`() {
        val r = fullDraft().copy(pace = "").build()
        assertEquals(listOf(ProfileField.PACE), r.errors.map { it.field })
    }

    @Test fun `smieci w polach liczbowych daja bledy`() {
        val r = fullDraft().copy(age = "abc", weight = "x", hrMax = "ok").build()
        assertEquals(setOf(ProfileField.AGE, ProfileField.WEIGHT, ProfileField.HR_MAX), r.errors.map { it.field }.toSet())
    }

    @Test fun `bledy zakresu z walidacji sa zwracane`() {
        val r = fullDraft().copy(age = "12").build()
        assertFalse(r.isValid)
        assertEquals(listOf(ProfileField.AGE), r.errors.map { it.field })
    }

    @Test fun `profil do szkicu i z powrotem daje ten sam profil`() {
        val p = fullDraft().build().profile!!
        val again = ProfileDraft.fromProfile(p).build().profile
        assertNotNull(again)
        assertEquals(p, again)
    }

    @Test fun `parseDecimal`() {
        assertEquals(78.5f, ProfileDraft.parseDecimal(" 78,5 "))
        assertNull(ProfileDraft.parseDecimal("NaN"))
        assertNull(ProfileDraft.parseDecimal(""))
    }
}
