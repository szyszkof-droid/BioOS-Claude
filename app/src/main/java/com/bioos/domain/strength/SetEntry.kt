package com.bioos.domain.strength


/**
 * Czysta logika ekranu Siła wyciągnięta z `StrengthModule` (etap 3.0, bez zmiany zachowania): sprawdzenie wpisanej serii, automatyczne przejście do następnego ćwiczenia z planu,
 * podpowiedzi „trenera live” i tekst wiersza planu. Teksty i progi są DOKŁADNIE te, które były w composable (pilnują ich testy charakteryzujące).
 */
object StrengthFormat {
    /** Nie zaokrąglaj mikrokroków przed wstawieniem do formularza. */
    fun kg(v: Float): String = v.toString().removeSuffix(".0")

    /** Zamienia kropkę dziesiętną między cyframi na przecinek w tekstach wyświetlanych użytkownikowi (np. „47.5 kg” → „47,5 kg”). */
    fun polishReason(reason: String): String = Regex("""(\d)\.(\d)""").replace(reason, "$1,$2")
}

sealed class SetEntryResult {
    data class Ok(val weightKg: Float, val reps: Int, val rir: Int) : SetEntryResult()
    data class Error(val message: String) : SetEntryResult()
}

object SetEntry {
    const val MAX_WEIGHT_KG = 500f

    /** Walidacja pól „Ciężar / Powt. / RIR” i nazwy ćwiczenia; kolejność sprawdzeń i komunikaty jak w dotychczasowym przycisku „Zapisz serię”. */
    fun validate(exerciseName: String, weightText: String, repsText: String, rirText: String): SetEntryResult {
        val kg = weightText.trim().replace(",", ".").toFloatOrNull()
        val reps = repsText.trim().toIntOrNull()
        val rir = rirText.trim().toIntOrNull()
        return when {
            exerciseName.isBlank() -> SetEntryResult.Error("Wybierz ćwiczenie.")
            kg == null || !kg.isFinite() || kg < 0f -> SetEntryResult.Error("Podaj ciężar w kg (0 dla ruchu z masą ciała).")
            kg > MAX_WEIGHT_KG -> SetEntryResult.Error("Podaj realistyczny ciężar (maks. 500 kg).")
            reps == null || reps !in 1..200 -> SetEntryResult.Error("Podaj liczbę powtórzeń (1–200).")
            rir == null || rir !in 0..10 -> SetEntryResult.Error("RIR (zapas powtórzeń) musi być w zakresie 0–10.")
            else -> SetEntryResult.Ok(kg, reps, rir)
        }
    }

    /** Czy wpisany ciężar przekracza dwukrotność zalecenia (ochrona przed literówką typu 250 zamiast 25). */
    fun isSuspiciousWeight(enteredKg: Float, recommendedKg: Float?): Boolean =
        recommendedKg != null && recommendedKg > 0f && enteredKg > recommendedKg * 2f

    /** Czy wpisano 0 kg dla ćwiczenia z dodatnim zalecanym obciążeniem. */
    fun isZeroOnWeighted(enteredKg: Float, recommendedKg: Float?): Boolean =
        enteredKg == 0f && recommendedKg != null && recommendedKg > 0f

    /**
     * Po zapisie serii: gdy bieżące ćwiczenie jest w planie i ma komplet serii — pierwsze ćwiczenie planu z niekompletną liczbą serii (w kolejności planu); inaczej null.
     * [doneByKey]: klucz ćwiczenia → liczba zapisanych serii w trwającej sesji.
     */
    fun nextAfterSet(workout: List<PlannedExercise>, doneByKey: Map<String, Int>, currentKey: String): PlannedExercise? {
        val planned = workout.firstOrNull { it.ref.key == currentKey } ?: return null
        if ((doneByKey[planned.ref.key] ?: 0) < planned.sets) return null
        return workout.firstOrNull { (doneByKey[it.ref.key] ?: 0) < it.sets }
    }
}

/** Korekta live i komunikaty „TRENER LIVE” (te same progi i teksty co dotąd; korekta tylko W DÓŁ — dokładanie ciężaru robi progresja między sesjami). */
object LiveCoach {
    fun suggestedWeight(currentWeight: Float, hrr60Drop: Int?, latestRir: Int?, equipment: LoadOptions? = null): Float? = when {
        hrr60Drop != null && hrr60Drop < 12 -> LoadOptions.lighter(currentWeight, 0.92f, equipment)
        latestRir == 0 -> LoadOptions.reduce(currentWeight, (currentWeight - 2.5f).coerceAtLeast(2.5f), equipment)
        else -> null
    }

    fun advice(
        rhythmJumps: Int, hrr60Drop: Int?, currentWeight: Float, latestRir: Int?, restGateBpm: Int,
        equipment: LoadOptions? = null
    ): String {
        val correction = suggestedWeight(currentWeight, hrr60Drop, latestRir, equipment)
        return when {
            rhythmJumps > 0 ->
                "NADZOR RYTMU: wykryto $rhythmJumps skok(i) odstępu R-R. Pilnuj płynnego wydechu i poczekaj na uspokojenie tętna."
            (hrr60Drop != null && hrr60Drop < 12 || latestRir == 0) && correction == null ->
                "ADAPTACJA LIVE: wydłuż przerwę. Brak potwierdzonego mniejszego obciążenia. Sprawdź wpis i sprzęt."
            hrr60Drop != null && hrr60Drop < 12 ->
                "ADAPTACJA LIVE: wolny spadek tętna w 60 s (−$hrr60Drop BPM). Wydłuż przerwę do 180 s i rozważ ciężar ${StrengthFormat.kg(requireNotNull(correction))} kg."
            latestRir == 0 -> {
                val lower = requireNotNull(correction)
                // Przy dostępnym pomiarze podaj zmianę. Bez odczytu pokaż samodzielny cel.
                val action = if (hrr60Drop != null) "Zdejmij ok. ${StrengthFormat.kg(currentWeight - lower).replace('.', ',')} kg"
                    else "Rozważ ciężar ${StrengthFormat.kg(lower)} kg"
                "ADAPTACJA LIVE: poprzednia seria na 0 RIR (RPE 10). $action albo wydłuż przerwę."
            }
            else ->
                "TRENER LIVE: wykonuj ruch płynnie i kontrolowanie. Start serii poniżej $restGateBpm BPM. Ból lub dyskomfort w stawie → przerwij i skonsultuj się z lekarzem lub fizjoterapeutą."
        }
    }
}

/** Tekst wiersza ćwiczenia w planie dnia (stary układ i podstawa nowego). */
object PlanRowText {
    /** „1. Przysiad ze sztangą”. */
    fun title(item: PlannedExercise): String = "${item.position + 1}. ${item.ref.name}"

    /** „0/6 serii • 47.5 kg × 9 (zakres 6–12) • przerwa 120–180 s” (+ „ • −10%” przy „Czuję się słabiej”); 0 kg = „masa ciała”. [shownKg]: ciężar po ewentualnej korekcie −10%. */
    fun detail(done: Int, item: PlannedExercise, shownKg: Float, feelWeak: Boolean): String {
        val d = item.decision
        val wTxt = if (d.weightKg == 0f && shownKg == 0f) "masa ciała" else "${StrengthFormat.kg(shownKg)} kg"
        return "$done/${item.sets} serii • $wTxt × ${d.targetReps} (zakres ${d.repRange}) • przerwa ${item.restSeconds.first}–${item.restSeconds.last} s" +
            if (feelWeak && d.weightKg > 0f) " • −10%" else ""
    }
}
