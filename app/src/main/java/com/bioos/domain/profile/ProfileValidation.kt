package com.bioos.domain.profile

enum class ProfileField {
    AGE, HEIGHT, WEIGHT, TARGET_WEIGHT, GOAL, PACE, EXPERIENCE, TRAINING_DAYS,
    PRIORITIES, EQUIPMENT, INJURIES, DIET, COOK_MINUTES, HR_MAX, EXCLUSIONS, SEX, SAFETY_ACK
}

data class ValidationError(val field: ProfileField, val message: String)

/** Zakresy i reguły walidacji profilu (czysty Kotlin, testowane w ProfileValidationTest). */
object ProfileValidation {
    val AGE_RANGE = 18..80
    val HEIGHT_RANGE = 140..230
    const val WEIGHT_MIN = 40f
    const val WEIGHT_MAX = 250f
    val TRAINING_DAYS_RANGE = 3..5
    val COOK_MINUTES_RANGE = 5..120
    val HR_MAX_RANGE = 120..230
    const val MASS_PACE_MIN = 0.1f
    const val MASS_PACE_MAX = 0.5f
    const val CUT_PACE_MIN = 0.1f
    const val CUT_PACE_MAX = 0.7f
    /** Redukcja: tempo nie większe niż ~1% masy ciała na tydzień. */
    const val CUT_MAX_PERCENT_OF_BODYWEIGHT = 1.0f
    const val MAX_INJURIES_LENGTH = 500

    /** Proponowane tempo startowe (pokazywane użytkownikowi jako podpowiedź, nie ukryty default). */
    fun suggestedPace(goal: Goal): Float = when (goal) {
        Goal.MASS -> 0.25f
        Goal.CUT -> 0.5f
        Goal.MAINTAIN -> 0f
    }

    fun validate(p: UserProfile): List<ValidationError> = buildList {
        if (p.ageYears !in AGE_RANGE)
            add(ValidationError(ProfileField.AGE, "Wiek: ${AGE_RANGE.first}–${AGE_RANGE.last} lat."))
        if (p.heightCm !in HEIGHT_RANGE)
            add(ValidationError(ProfileField.HEIGHT, "Wzrost: ${HEIGHT_RANGE.first}–${HEIGHT_RANGE.last} cm."))
        if (p.weightKg !in WEIGHT_MIN..WEIGHT_MAX)
            add(ValidationError(ProfileField.WEIGHT, "Waga: ${WEIGHT_MIN.toInt()}–${WEIGHT_MAX.toInt()} kg."))

        p.targetWeightKg?.let { t ->
            if (t !in WEIGHT_MIN..WEIGHT_MAX) {
                add(ValidationError(ProfileField.TARGET_WEIGHT, "Waga docelowa: ${WEIGHT_MIN.toInt()}–${WEIGHT_MAX.toInt()} kg."))
            } else if (p.goal == Goal.MASS && t <= p.weightKg) {
                add(ValidationError(ProfileField.TARGET_WEIGHT, "Przy celu „masa” waga docelowa musi być wyższa niż obecna."))
            } else if (p.goal == Goal.CUT && t >= p.weightKg) {
                add(ValidationError(ProfileField.TARGET_WEIGHT, "Przy celu „redukcja” waga docelowa musi być niższa niż obecna."))
            }
        }

        when (p.goal) {
            Goal.MASS -> if (p.paceKgPerWeek !in MASS_PACE_MIN..MASS_PACE_MAX)
                add(ValidationError(ProfileField.PACE, "Tempo przyrostu: $MASS_PACE_MIN–$MASS_PACE_MAX kg/tydz."))
            Goal.CUT -> {
                val maxByPercent = p.weightKg * CUT_MAX_PERCENT_OF_BODYWEIGHT / 100f
                if (p.paceKgPerWeek !in CUT_PACE_MIN..CUT_PACE_MAX)
                    add(ValidationError(ProfileField.PACE, "Tempo redukcji: $CUT_PACE_MIN–$CUT_PACE_MAX kg/tydz."))
                else if (p.paceKgPerWeek > maxByPercent)
                    add(ValidationError(ProfileField.PACE, "Tempo redukcji nie powinno przekraczać ~1%% masy ciała na tydzień (maks. %.2f kg).".format(java.util.Locale.US, maxByPercent)))
            }
            Goal.MAINTAIN -> Unit
        }

        if (p.trainingDays !in TRAINING_DAYS_RANGE)
            add(ValidationError(ProfileField.TRAINING_DAYS, "Dni treningowe: ${TRAINING_DAYS_RANGE.first}–${TRAINING_DAYS_RANGE.last}."))
        val pr = p.priorities
        if (listOf(pr.strength, pr.zone2, pr.intervals).any { it !in TrainingPriorities.RANGE })
            add(ValidationError(ProfileField.PRIORITIES, "Priorytety treningu: każdy w zakresie 0–3."))
        else if (pr.total == 0)
            add(ValidationError(ProfileField.PRIORITIES, "Ustaw co najmniej jeden priorytet treningu powyżej 0."))
        if (p.maxCookMinutes !in COOK_MINUTES_RANGE)
            add(ValidationError(ProfileField.COOK_MINUTES, "Czas gotowania: ${COOK_MINUTES_RANGE.first}–${COOK_MINUTES_RANGE.last} min."))
        p.hrMaxBpm?.let {
            if (it !in HR_MAX_RANGE)
                add(ValidationError(ProfileField.HR_MAX, "HRmax: ${HR_MAX_RANGE.first}–${HR_MAX_RANGE.last} BPM (albo zostaw puste)."))
        }
        if (p.injuries.length > MAX_INJURIES_LENGTH)
            add(ValidationError(ProfileField.INJURIES, "Kontuzje: maks. $MAX_INJURIES_LENGTH znaków."))

        val lists = listOf(p.allergies, p.wontEat, p.dislikes)
        if (lists.any { it.size > FoodTerms.MAX_TERMS } || lists.any { l -> l.any { it.length > FoodTerms.MAX_TERM_LENGTH } })
            add(ValidationError(ProfileField.EXCLUSIONS, "Wykluczenia: maks. ${FoodTerms.MAX_TERMS} pozycji, każda do ${FoodTerms.MAX_TERM_LENGTH} znaków."))
    }
}
