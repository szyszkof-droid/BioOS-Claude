package com.bioos.domain.profile

/**
 * Surowe dane z formularza (tekst + wybory). Wszystkie wybory są początkowo puste (null) —
 * użytkownik musi świadomie je wskazać, nie ma ukrytych wartości domyślnych.
 */
data class ProfileDraft(
    val age: String = "",
    val height: String = "",
    val weight: String = "",
    val targetWeight: String = "",
    val goal: Goal? = null,
    val pace: String = "",
    val experience: Experience? = null,
    val trainingDays: Int? = null,
    val priorityStrength: Int? = null,
    val priorityZone2: Int? = null,
    val priorityIntervals: Int? = null,
    val equipment: Equipment? = null,
    val injuries: String = "",
    val diet: Diet? = null,
    val lactoseFree: Boolean = false,
    val maxCookMinutes: String = "",
    val hrMax: String = "",
    val allergies: String = "",
    val wontEat: String = "",
    val dislikes: String = "",
    /** null = niewybrana (brak płci domyślnej). */
    val sex: Sex? = null,
    val smallSteps: SmallStepsChoice = SmallStepsChoice.AUTO,
    val safetyAck: Boolean = false
) {
    data class Result(val profile: UserProfile?, val errors: List<ValidationError>) {
        val isValid: Boolean get() = profile != null && errors.isEmpty()
    }

    /** Parsuje i waliduje. Przy błędach [Result.profile] jest null. */
    fun build(): Result {
        val errors = mutableListOf<ValidationError>()
        fun req(field: ProfileField, msg: String) = errors.add(ValidationError(field, msg))

        val ageV = age.trim().toIntOrNull().also { if (it == null) req(ProfileField.AGE, "Podaj wiek (liczba całkowita).") }
        val heightV = height.trim().toIntOrNull().also { if (it == null) req(ProfileField.HEIGHT, "Podaj wzrost w cm.") }
        val weightV = parseDecimal(weight).also { if (it == null) req(ProfileField.WEIGHT, "Podaj wagę w kg.") }

        val targetV: Float? = if (targetWeight.isBlank()) null
        else parseDecimal(targetWeight).also { if (it == null) req(ProfileField.TARGET_WEIGHT, "Waga docelowa: podaj liczbę albo zostaw puste.") }

        val goalV = goal.also { if (it == null) req(ProfileField.GOAL, "Wybierz cel.") }
        val paceV: Float? = when (goalV) {
            Goal.MAINTAIN -> 0f
            null -> null
            else -> parseDecimal(pace).also { if (it == null) req(ProfileField.PACE, "Podaj tempo zmiany (kg/tydz.).") }
        }
        val expV = experience.also { if (it == null) req(ProfileField.EXPERIENCE, "Wybierz doświadczenie.") }
        val daysV = trainingDays.also { if (it == null) req(ProfileField.TRAINING_DAYS, "Wybierz liczbę dni treningowych.") }
        val prioritiesV: TrainingPriorities? =
            if (priorityStrength == null || priorityZone2 == null || priorityIntervals == null) {
                req(ProfileField.PRIORITIES, "Ustaw priorytet każdego z trzech elementów treningu (0–3).")
                null
            } else TrainingPriorities(priorityStrength, priorityZone2, priorityIntervals)
        val equipV = equipment.also { if (it == null) req(ProfileField.EQUIPMENT, "Wybierz sprzęt.") }
        val dietV = diet.also { if (it == null) req(ProfileField.DIET, "Wybierz dietę.") }
        val cookV = maxCookMinutes.trim().toIntOrNull().also { if (it == null) req(ProfileField.COOK_MINUTES, "Podaj maksymalny czas gotowania w minutach.") }
        val hrMaxV: Int? = if (hrMax.isBlank()) null
        else hrMax.trim().toIntOrNull().also { if (it == null) req(ProfileField.HR_MAX, "HRmax: podaj liczbę albo zostaw puste.") }

        val sexV = sex.also { if (it == null) req(ProfileField.SEX, "Wybierz płeć — od tego zależy wzór na kalorie, tętno maksymalne i normy żywienia.") }
        if (!safetyAck) req(ProfileField.SAFETY_ACK, "Zaznacz „Rozumiem”: aplikacja nie jest przeznaczona dla ciąży ani karmienia piersią.")

        if (errors.isNotEmpty()) return Result(null, errors)

        val profile = UserProfile(
            ageYears = ageV!!, heightCm = heightV!!, weightKg = weightV!!, targetWeightKg = targetV,
            goal = goalV!!, paceKgPerWeek = paceV!!, experience = expV!!, trainingDays = daysV!!,
            priorities = prioritiesV!!, equipment = equipV!!, injuries = injuries.trim(), diet = dietV!!, lactoseFree = lactoseFree,
            maxCookMinutes = cookV!!, hrMaxBpm = hrMaxV,
            allergies = FoodTerms.parse(allergies), wontEat = FoodTerms.parse(wontEat), dislikes = FoodTerms.parse(dislikes),
            sex = sexV, safetyAcknowledged = true,
            smallStepsOverride = when (smallSteps) { SmallStepsChoice.AUTO -> null; SmallStepsChoice.ON -> true; SmallStepsChoice.OFF -> false }
        )
        val validation = ProfileValidation.validate(profile)
        return Result(if (validation.isEmpty()) profile else null, validation)
    }

    /**
     * Zmiana celu w formularzu. Logika jest tutaj (a nie w Composable), żeby była testowalna:
     *  - tempo: podpowiedź dla nowego celu, chyba że użytkownik wpisał własną wartość,
     *  - waga docelowa: czyszczona, gdy przestaje pasować do nowego celu (masa: wyższa, redukcja: niższa
     *    niż obecna; wydolność: brak). Wcześniej zostawała stara wartość, walidacja odrzucała cały zapis,
     *    a błąd był widoczny tylko przy polu poza ekranem — zmiana celu "nie zapisywała się".
     */
    fun withGoal(picked: Goal): ProfileDraft {
        val previousSuggestion = goal?.let { paceText(ProfileValidation.suggestedPace(it)) }
        val userTypedOwnPace = pace.isNotBlank() && pace != previousSuggestion
        val newPace = when {
            picked == Goal.MAINTAIN -> ""
            userTypedOwnPace -> pace
            else -> paceText(ProfileValidation.suggestedPace(picked))
        }

        val current = parseDecimal(weight)
        val target = parseDecimal(targetWeight)
        val targetStillFits = when {
            targetWeight.isBlank() -> true
            target == null || current == null -> true // niepoprawny tekst zgłosi walidacja, nie ruszamy
            picked == Goal.MASS -> target > current
            picked == Goal.CUT -> target < current
            else -> false
        }
        return copy(goal = picked, pace = newPace, targetWeight = if (targetStillFits) targetWeight else "")
    }

    companion object {
        private fun paceText(v: Float): String =
            if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()

        /** Akceptuje przecinek i kropkę jako separator dziesiętny ("78,5"). */
        fun parseDecimal(raw: String): Float? =
            raw.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }

        fun fromProfile(p: UserProfile): ProfileDraft = ProfileDraft(
            age = p.ageYears.toString(),
            height = p.heightCm.toString(),
            weight = fmt(p.weightKg),
            targetWeight = p.targetWeightKg?.let { fmt(it) } ?: "",
            goal = p.goal,
            pace = if (p.goal == Goal.MAINTAIN) "" else fmt(p.paceKgPerWeek),
            experience = p.experience,
            trainingDays = p.trainingDays,
            priorityStrength = p.priorities.strength,
            priorityZone2 = p.priorities.zone2,
            priorityIntervals = p.priorities.intervals,
            equipment = p.equipment,
            injuries = p.injuries,
            diet = p.diet,
            lactoseFree = p.lactoseFree,
            maxCookMinutes = p.maxCookMinutes.toString(),
            hrMax = p.hrMaxBpm?.toString() ?: "",
            allergies = FoodTerms.format(p.allergies),
            wontEat = FoodTerms.format(p.wontEat),
            dislikes = FoodTerms.format(p.dislikes),
            sex = p.sex,
            smallSteps = when (p.smallStepsOverride) { null -> SmallStepsChoice.AUTO; true -> SmallStepsChoice.ON; false -> SmallStepsChoice.OFF },
            safetyAck = p.safetyAcknowledged
        )

        private fun fmt(v: Float): String =
            if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
    }
}
