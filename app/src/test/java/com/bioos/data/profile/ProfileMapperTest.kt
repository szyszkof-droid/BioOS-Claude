package com.bioos.data.profile

import com.bioos.data.db.FoodExclusionEntity
import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileMapperTest {

    private val full = validProfile().copy(
        targetWeightKg = null, hrMaxBpm = 190, injuries = "bark prawy",
        lactoseFree = true, diet = Diet.VEGETARIAN,
        allergies = listOf("orzechy"), wontEat = listOf("wątróbka", "ryby"), dislikes = listOf("brokuły")
    )

    @Test fun `profil - encja - profil bez utraty danych`() {
        val entity = ProfileMapper.toEntity(full, disclaimerAcceptedAtMs = 10, createdAtMs = 20, nowMs = 30)
        val back = ProfileMapper.toDomain(entity, ProfileMapper.toExclusions(full))
        assertEquals(full, back)
        assertEquals(1, entity.id)
        assertEquals(10L, entity.disclaimerAcceptedAtMs)
        assertEquals(20L, entity.createdAtMs)
        assertEquals(30L, entity.updatedAtMs)
    }

    @Test fun `wykluczenia trafiaja do osobnych rodzajow`() {
        val ex = ProfileMapper.toExclusions(full)
        assertEquals(listOf("orzechy"), ex.filter { it.kind == "ALLERGY" }.map { it.term })
        assertEquals(listOf("wątróbka", "ryby"), ex.filter { it.kind == "WONT_EAT" }.map { it.term })
        assertEquals(listOf("brokuły"), ex.filter { it.kind == "DISLIKE" }.map { it.term })
    }

    @Test fun `profil bez wykluczen daje pusta liste`() {
        assertEquals(emptyList<FoodExclusionEntity>(), ProfileMapper.toExclusions(validProfile()))
    }

    @Test fun `nieznany enum w bazie to brak profilu a nie crash`() {
        val entity = ProfileMapper.toEntity(validProfile(), 1, 1, 1).copy(goal = "NIEZNANY")
        assertNull(ProfileMapper.toDomain(entity, emptyList()))
    }

    @Test fun `priorytety treningu przechodza przez encje`() {
        val p = validProfile().copy(priorities = TrainingPriorities(1, 3, 2))
        val e = ProfileMapper.toEntity(p, 1, 1, 1)
        assertEquals(Triple(1, 3, 2), Triple(e.priorityStrength, e.priorityZone2, e.priorityIntervals))
        assertEquals(TrainingPriorities(1, 3, 2), ProfileMapper.toDomain(e, emptyList())!!.priorities)
    }

    @Test fun `stary cel ENDURANCE z bazy jest czytany jako utrzymanie`() {
        val entity = ProfileMapper.toEntity(validProfile(), 1, 1, 1).copy(goal = "ENDURANCE")
        assertEquals(Goal.MAINTAIN, ProfileMapper.toDomain(entity, emptyList())!!.goal)
    }

    @Test fun `wszystkie cele sa mapowane`() {
        Goal.entries.forEach { g ->
            val entity = ProfileMapper.toEntity(validProfile().copy(goal = g), 1, 1, 1)
            assertNotNull(ProfileMapper.toDomain(entity, emptyList()))
        }
    }

    @Test fun `pelne wykluczenia po zapisie sa twardym filtrem`() {
        val back = ProfileMapper.toDomain(
            ProfileMapper.toEntity(full, 1, 1, 1), ProfileMapper.toExclusions(full)
        )!!
        assertEquals(setOf("orzechy", "wątróbka", "ryby", "brokuły"), back.allExcludedTerms())
    }
}
