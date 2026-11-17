package com.bioos.domain.profile

/**
 * Płeć użytkownika (do wzorów BMR, tętna maksymalnego i progów). [UNDISCLOSED] = „nie podaję”.
 * W profilu `null` znaczy „jeszcze nie wybrano” (profile sprzed tej funkcji) — NIE ma płci domyślnej; aplikacja wymusza wybór.
 */
enum class Sex(val label: String) {
    FEMALE("Kobieta"),
    MALE("Mężczyzna"),
    UNDISCLOSED("Nie podaję")
}

/** Wybór wielkości skoku ciężaru w profilu: AUTO = domyślnie wg płci i doświadczenia (edytowalne). */
enum class SmallStepsChoice(val label: String) {
    AUTO("Automatycznie"),
    ON("Małe skoki (1,25 kg)"),
    OFF("Standardowe skoki")
}

/**
 * WSZYSTKIE progi i wzory zależne od płci w jednym miejscu (czysty Kotlin; testowane w SexParamsTest).
 *
 * Źródła wzorów:
 *  - BMR: Mifflin-St Jeor 1990: 10·m + 6,25·h − 5·wiek + s, gdzie s = +5 (mężczyźni), −161 (kobiety).
 *    „Nie podaję” i brak wyboru: średnia obu stałych (−78) — wynik leży między wzorami (różnica ok. 83 kcal).
 *  - HRmax kobiet: Gulati i in. 2010 (Circulation): 206 − 0,88·wiek. Pozostali: Tanaka 2001: 208 − 0,7·wiek. Użytkownik może wpisać własne HRmax.
 */
object SexParams {
    const val MIFFLIN_MALE = 5.0
    const val MIFFLIN_FEMALE = -161.0
    const val MIFFLIN_UNKNOWN = (MIFFLIN_MALE + MIFFLIN_FEMALE) / 2.0

    fun mifflinConstant(sex: Sex?): Double = when (sex) {
        Sex.MALE -> MIFFLIN_MALE
        Sex.FEMALE -> MIFFLIN_FEMALE
        Sex.UNDISCLOSED, null -> MIFFLIN_UNKNOWN
    }

    const val GULATI_INTERCEPT = 206.0
    const val GULATI_SLOPE = 0.88
    const val TANAKA_INTERCEPT = 208.0
    const val TANAKA_SLOPE = 0.7

    fun estimatedMaxHr(ageYears: Int, sex: Sex?): Int = when (sex) {
        Sex.FEMALE -> Math.round(GULATI_INTERCEPT - GULATI_SLOPE * ageYears).toInt()
        else -> Math.round(TANAKA_INTERCEPT - TANAKA_SLOPE * ageYears).toInt()
    }

    /**
     * Dolna granica dziennego celu kcal (adaptacyjny cel i Tygodniowa Korekta nie schodzą poniżej). OBECNIE 1800 dla wszystkich —
     * bez zmiany względem poprzednich wersji. Propozycja osobnych wartości czeka na potwierdzenie użytkownika: [PROPOSED_FLOOR_FEMALE] itd.
     * (zmiana = podmiana trzech stałych poniżej, nic więcej).
     */
    const val KCAL_FLOOR_MALE = 1800
    const val KCAL_FLOOR_FEMALE = 1800
    const val KCAL_FLOOR_UNDISCLOSED = 1800

    /** PROPOZYCJA (nieużywana w obliczeniach do czasu potwierdzenia): ostrożne, niemedyczne wartości. */
    const val PROPOSED_FLOOR_MALE = 1800
    const val PROPOSED_FLOOR_FEMALE = 1400
    const val PROPOSED_FLOOR_UNDISCLOSED = 1600

    fun kcalFloor(sex: Sex?): Int = when (sex) {
        Sex.MALE -> KCAL_FLOOR_MALE
        Sex.FEMALE -> KCAL_FLOOR_FEMALE
        Sex.UNDISCLOSED, null -> KCAL_FLOOR_UNDISCLOSED
    }

    /** Mały skok ciężaru (kg) dla ćwiczeń z hantlami i izolacji, gdy małe skoki są włączone. */
    const val SMALL_STEP_KG = 1.25f

    /**
     * Domyślnie małe skoki mają: kobiety (mniejsze bezwzględne ciężary) oraz osoby zaawansowane (wolniejszy przyrost, drobniejsze kroki).
     * Można to zmienić w profilu ([UserProfile.smallStepsOverride]).
     */
    fun smallStepsDefault(sex: Sex?, experience: Experience): Boolean = sex == Sex.FEMALE || experience == Experience.ADVANCED

    fun smallStepsEnabled(p: UserProfile): Boolean = p.smallStepsOverride ?: smallStepsDefault(p.sex, p.experience)

    /** Informacja pokazywana przy celu kalorii, gdy wzór nie zna płci (null gdy płeć podana). */
    fun sexNote(sex: Sex?): String? = when (sex) {
        Sex.MALE, Sex.FEMALE -> null
        Sex.UNDISCLOSED -> "Płeć: „nie podaję” — do wzoru BMR użyto średniej wzorów dla kobiet i mężczyzn, więc cel kalorii jest przybliżony."
        null -> "Brakuje wyboru płci — cele kalorii liczone ostrożnie ze średniej wzorów dla kobiet i mężczyzn. Uzupełnij profil."
    }
}
