package com.bioos.data.profile

import com.bioos.data.db.FoodExclusionEntity
import com.bioos.data.db.UserProfileEntity
import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.ExclusionKind
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.UserProfile

/** Mapowanie model domenowy ↔ encje Room (czysty Kotlin, testowane na JVM). */
object ProfileMapper {

    fun toEntity(p: UserProfile, disclaimerAcceptedAtMs: Long, createdAtMs: Long, nowMs: Long) = UserProfileEntity(
        id = 1,
        ageYears = p.ageYears,
        heightCm = p.heightCm,
        weightKg = p.weightKg,
        targetWeightKg = p.targetWeightKg,
        goal = p.goal.name,
        paceKgPerWeek = p.paceKgPerWeek,
        experience = p.experience.name,
        trainingDays = p.trainingDays,
        equipment = p.equipment.name,
        injuries = p.injuries,
        diet = p.diet.name,
        lactoseFree = p.lactoseFree,
        maxCookMinutes = p.maxCookMinutes,
        hrMaxBpm = p.hrMaxBpm,
        disclaimerAcceptedAtMs = disclaimerAcceptedAtMs,
        createdAtMs = createdAtMs,
        updatedAtMs = nowMs,
        priorityStrength = p.priorities.strength,
        priorityZone2 = p.priorities.zone2,
        priorityIntervals = p.priorities.intervals,
        sex = p.sex?.name,
        smallStepsOverride = p.smallStepsOverride,
        safetyAck = p.safetyAcknowledged
    )

    fun toExclusions(p: UserProfile): List<FoodExclusionEntity> =
        ExclusionKind.entries.flatMap { kind ->
            p.exclusions(kind).map { FoodExclusionEntity(kind = kind.name, term = it) }
        }

    /** null, gdy w bazie jest nieznana wartość enuma (uszkodzony wiersz) — wtedy profil traktujemy jak brakujący. */
    fun toDomain(e: UserProfileEntity, exclusions: List<FoodExclusionEntity>): UserProfile? {
        // "ENDURANCE" to stary cel sprzed v10 (migracja go przepisuje; tu tylko dla bezpieczeństwa).
        val goal = (if (e.goal == "ENDURANCE") Goal.MAINTAIN else enumOrNull<Goal>(e.goal)) ?: return null
        val experience = enumOrNull<Experience>(e.experience) ?: return null
        val equipment = enumOrNull<Equipment>(e.equipment) ?: return null
        val diet = enumOrNull<Diet>(e.diet) ?: return null

        fun terms(kind: ExclusionKind) = exclusions.filter { it.kind == kind.name }.map { it.term }

        return UserProfile(
            ageYears = e.ageYears,
            heightCm = e.heightCm,
            weightKg = e.weightKg,
            targetWeightKg = e.targetWeightKg,
            goal = goal,
            paceKgPerWeek = e.paceKgPerWeek,
            experience = experience,
            trainingDays = e.trainingDays,
            priorities = TrainingPriorities(e.priorityStrength, e.priorityZone2, e.priorityIntervals),
            equipment = equipment,
            injuries = e.injuries,
            diet = diet,
            lactoseFree = e.lactoseFree,
            maxCookMinutes = e.maxCookMinutes,
            hrMaxBpm = e.hrMaxBpm,
            allergies = terms(ExclusionKind.ALLERGY),
            wontEat = terms(ExclusionKind.WONT_EAT),
            dislikes = terms(ExclusionKind.DISLIKE),
            sex = e.sex?.let { enumOrNull<com.bioos.domain.profile.Sex>(it) }, // nieznana wartość = jak brak wyboru (wymusi uzupełnienie)
            smallStepsOverride = e.smallStepsOverride,
            safetyAcknowledged = e.safetyAck
        )
    }

    private inline fun <reified E : Enum<E>> enumOrNull(name: String): E? =
        enumValues<E>().firstOrNull { it.name == name }
}
