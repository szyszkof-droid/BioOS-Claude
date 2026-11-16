package com.bioos.domain.training

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.TrainingPriorities

/** Ostrzeżenia o sprzecznych ustawieniach celu żywieniowego i priorytetów treningu (czysty Kotlin). */
object GoalConflicts {
    const val ADVICE = "Wyniki będą wolniejsze, rozważ jeden priorytet."

    /** Od tylu sesji cardio w tygodniu (strefa 2 + interwały) uznajemy plan za obciążający regenerację. */
    const val HEAVY_CARDIO_SESSIONS = 4

    fun warnings(goal: Goal, trainingDays: Int, p: TrainingPriorities): List<String> {
        val split = WeeklySplitCalculator.compute(trainingDays, p) ?: return emptyList()
        val cardio = split.cardioSessions
        return buildList {
            if (goal == Goal.CUT && p.strength == 3 && cardio >= HEAVY_CARDIO_SESSIONS) {
                add("Redukcja + maksymalny priorytet siły i masy mięśniowej + $cardio sesji cardio w tygodniu: $ADVICE")
            }
            if (goal == Goal.MASS && cardio >= HEAVY_CARDIO_SESSIONS) {
                add("Budowa masy + $cardio sesji cardio w tygodniu utrudnia nadwyżkę kalorii i przyrosty: $ADVICE")
            }
            if (listOf(p.strength, p.zone2, p.intervals).count { it == 3 } >= 2) {
                add("Kilka priorytetów ustawionych na maksimum naraz: $ADVICE")
            }
            if (p.strength == 0 && goal == Goal.MASS) {
                add("Cel „masa” bez priorytetu siły: bez treningu siłowego przyrost masy mięśniowej będzie minimalny.")
            }
            if (p.strength == 0 && goal == Goal.CUT) {
                add("Redukcja bez priorytetu siły: rośnie ryzyko utraty mięśni razem z tłuszczem.")
            }
        }
    }
}
