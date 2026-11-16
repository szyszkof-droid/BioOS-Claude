package com.bioos.domain.strength

import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.training.WeeklySplitCalculator

/** Z profilu do wejścia generatora: dni siłowe z podziału tygodnia (priorytety), sprzęt, ograniczenia i wykluczenia. */
object PlanInputs {
    fun tierOf(e: Equipment): EquipmentTier = when (e) {
        Equipment.GYM -> EquipmentTier.GYM
        Equipment.DUMBBELLS -> EquipmentTier.DUMBBELLS
        Equipment.HOME -> EquipmentTier.HOME
    }

    fun strengthDaysOf(p: UserProfile): Int =
        WeeklySplitCalculator.compute(p.trainingDays, p.priorities)?.strengthDays ?: 0

    fun from(p: UserProfile): PlanInput = PlanInput(
        strengthDays = strengthDaysOf(p),
        tier = tierOf(p.equipment),
        blockedJoints = InjuryFlags.parse(p.injuries),
        excludedTerms = p.allExcludedTerms()
    )
}
