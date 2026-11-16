package com.bioos.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileValidationTest {

    private fun fields(p: UserProfile) = ProfileValidation.validate(p).map { it.field }

    @Test fun `poprawny profil nie ma bledow`() = assertTrue(ProfileValidation.validate(validProfile()).isEmpty())

    // wiek 18..80
    @Test fun `wiek na granicach jest poprawny`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(ageYears = 18)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(ageYears = 80)).isEmpty())
    }

    @Test fun `wiek poza zakresem to blad`() {
        assertEquals(listOf(ProfileField.AGE), fields(validProfile().copy(ageYears = 17)))
        assertEquals(listOf(ProfileField.AGE), fields(validProfile().copy(ageYears = 81)))
    }

    // wzrost 140..230
    @Test fun `wzrost na granicach`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(heightCm = 140)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(heightCm = 230)).isEmpty())
        assertEquals(listOf(ProfileField.HEIGHT), fields(validProfile().copy(heightCm = 139)))
        assertEquals(listOf(ProfileField.HEIGHT), fields(validProfile().copy(heightCm = 231)))
    }

    // waga 40..250
    @Test fun `waga na granicach`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(weightKg = 40f, targetWeightKg = null)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(weightKg = 250f, targetWeightKg = null)).isEmpty())
        assertEquals(listOf(ProfileField.WEIGHT), fields(validProfile().copy(weightKg = 39.9f, targetWeightKg = null)))
        assertEquals(listOf(ProfileField.WEIGHT), fields(validProfile().copy(weightKg = 250.1f, targetWeightKg = null)))
    }

    // waga docelowa vs cel
    @Test fun `masa - waga docelowa musi byc wyzsza`() {
        assertEquals(listOf(ProfileField.TARGET_WEIGHT), fields(validProfile().copy(targetWeightKg = 80f)))
        assertEquals(listOf(ProfileField.TARGET_WEIGHT), fields(validProfile().copy(targetWeightKg = 75f)))
        assertTrue(ProfileValidation.validate(validProfile().copy(targetWeightKg = 80.1f)).isEmpty())
    }

    @Test fun `redukcja - waga docelowa musi byc nizsza`() {
        val cut = validProfile().copy(goal = Goal.CUT, paceKgPerWeek = 0.5f)
        assertEquals(listOf(ProfileField.TARGET_WEIGHT), fields(cut.copy(targetWeightKg = 80f)))
        assertTrue(ProfileValidation.validate(cut.copy(targetWeightKg = 75f)).isEmpty())
    }

    @Test fun `utrzymanie - waga docelowa dowolna w zakresie lub brak`() {
        val end = validProfile().copy(goal = Goal.MAINTAIN, paceKgPerWeek = 0f)
        assertTrue(ProfileValidation.validate(end.copy(targetWeightKg = 70f)).isEmpty())
        assertTrue(ProfileValidation.validate(end.copy(targetWeightKg = null)).isEmpty())
    }

    @Test fun `waga docelowa poza zakresem to blad`() =
        assertEquals(listOf(ProfileField.TARGET_WEIGHT), fields(validProfile().copy(targetWeightKg = 300f)))

    // tempo
    @Test fun `tempo masy na granicach 0,1-0,5`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(paceKgPerWeek = 0.1f)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(paceKgPerWeek = 0.5f)).isEmpty())
        assertEquals(listOf(ProfileField.PACE), fields(validProfile().copy(paceKgPerWeek = 0.09f)))
        assertEquals(listOf(ProfileField.PACE), fields(validProfile().copy(paceKgPerWeek = 0.51f)))
    }

    @Test fun `tempo redukcji 0,1-0,7 oraz limit 1 procent masy`() {
        val cut = validProfile().copy(goal = Goal.CUT, weightKg = 100f, targetWeightKg = 90f)
        assertTrue(ProfileValidation.validate(cut.copy(paceKgPerWeek = 0.7f)).isEmpty())
        assertEquals(listOf(ProfileField.PACE), fields(cut.copy(paceKgPerWeek = 0.71f)))
        // 60 kg -> 1% = 0,6 kg/tydz.; 0,65 mieści się w 0,7, ale przekracza 1% masy
        val light = cut.copy(weightKg = 60f, targetWeightKg = 55f)
        assertTrue(ProfileValidation.validate(light.copy(paceKgPerWeek = 0.6f)).isEmpty())
        assertEquals(listOf(ProfileField.PACE), fields(light.copy(paceKgPerWeek = 0.65f)))
    }

    @Test fun `utrzymanie ignoruje tempo`() =
        assertTrue(ProfileValidation.validate(validProfile().copy(goal = Goal.MAINTAIN, paceKgPerWeek = 5f, targetWeightKg = null)).isEmpty())

    // priorytety treningu
    @Test fun `priorytety 0-3 - granice`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(priorities = TrainingPriorities(0, 0, 1))).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(priorities = TrainingPriorities(3, 3, 3))).isEmpty())
        assertEquals(listOf(ProfileField.PRIORITIES), fields(validProfile().copy(priorities = TrainingPriorities(4, 0, 0))))
        assertEquals(listOf(ProfileField.PRIORITIES), fields(validProfile().copy(priorities = TrainingPriorities(1, -1, 0))))
    }

    @Test fun `wszystkie priorytety zerowe to blad`() =
        assertEquals(listOf(ProfileField.PRIORITIES), fields(validProfile().copy(priorities = TrainingPriorities(0, 0, 0))))

    // dni, gotowanie, HRmax
    @Test fun `dni treningowe 3-5`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(trainingDays = 3)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(trainingDays = 5)).isEmpty())
        assertEquals(listOf(ProfileField.TRAINING_DAYS), fields(validProfile().copy(trainingDays = 2)))
        assertEquals(listOf(ProfileField.TRAINING_DAYS), fields(validProfile().copy(trainingDays = 6)))
    }

    @Test fun `czas gotowania 5-120`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(maxCookMinutes = 5)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(maxCookMinutes = 120)).isEmpty())
        assertEquals(listOf(ProfileField.COOK_MINUTES), fields(validProfile().copy(maxCookMinutes = 4)))
        assertEquals(listOf(ProfileField.COOK_MINUTES), fields(validProfile().copy(maxCookMinutes = 121)))
    }

    @Test fun `HRmax opcjonalne a gdy podane 120-230`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(hrMaxBpm = null)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(hrMaxBpm = 120)).isEmpty())
        assertTrue(ProfileValidation.validate(validProfile().copy(hrMaxBpm = 230)).isEmpty())
        assertEquals(listOf(ProfileField.HR_MAX), fields(validProfile().copy(hrMaxBpm = 119)))
        assertEquals(listOf(ProfileField.HR_MAX), fields(validProfile().copy(hrMaxBpm = 231)))
    }

    // limity tekstów
    @Test fun `kontuzje maks 500 znakow`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(injuries = "a".repeat(500))).isEmpty())
        assertEquals(listOf(ProfileField.INJURIES), fields(validProfile().copy(injuries = "a".repeat(501))))
    }

    @Test fun `wykluczenia - limity ilosci i dlugosci`() {
        assertTrue(ProfileValidation.validate(validProfile().copy(allergies = List(30) { "x$it" })).isEmpty())
        assertEquals(listOf(ProfileField.EXCLUSIONS), fields(validProfile().copy(allergies = List(31) { "x$it" })))
        assertEquals(listOf(ProfileField.EXCLUSIONS), fields(validProfile().copy(wontEat = listOf("a".repeat(41)))))
    }

    @Test fun `proponowane tempo startowe`() {
        assertEquals(0.25f, ProfileValidation.suggestedPace(Goal.MASS))
        assertEquals(0.5f, ProfileValidation.suggestedPace(Goal.CUT))
        assertEquals(0f, ProfileValidation.suggestedPace(Goal.MAINTAIN))
    }
}
