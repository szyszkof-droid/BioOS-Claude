package com.bioos.domain.strength

import java.util.Locale

/** Grupy mięśniowe, na których liczymy objętość (serie bezpośrednie/tydzień). */
enum class MuscleGroup(val label: String, val lowerBody: Boolean) {
    CHEST("Klatka piersiowa", false),
    BACK("Plecy", false),
    SHOULDERS("Barki", false),
    QUADS("Czworogłowe uda", true),
    HAMSTRINGS("Dwugłowe uda", true),
    GLUTES("Pośladki", true),
    BICEPS("Biceps", false),
    TRICEPS("Triceps", false),
    CALVES("Łydki", true),
    ABS("Brzuch", false)
}

enum class MuscleRole(val label: String, val percent: Int) {
    PRIMARY("Główna", 100), ASSISTING("Pomocnicza", 50), STABILIZING("Stabilizująca", 0)
}

enum class ExerciseType(val label: String) { COMPOUND("złożone"), ISOLATION("izolowane") }

/** Minimalny sprzęt: HOME (bez sprzętu / improwizacja) < DUMBBELLS (hantle + ławka) < GYM (pełna siłownia). */
enum class EquipmentTier(val label: String) { HOME("Dom"), DUMBBELLS("Hantle"), GYM("Siłownia") }

/** Stawy, które ćwiczenie wyraźnie obciąża — do pomijania ćwiczeń przy zgłoszonym ograniczeniu. */
enum class Joint(val label: String) {
    KNEE("kolana"),
    SHOULDER("barki"),
    LOWER_BACK("dolny odcinek pleców"),
    ELBOW("łokcie"),
    WRIST("nadgarstki")
}

data class RepRange(val min: Int, val max: Int) {
    operator fun contains(reps: Int) = reps in min..max
    override fun toString() = "$min–$max"
}

/**
 * Ćwiczenie z katalogu. [id] jest STAŁY (klucz w bazie, planie i ulubionych) — nazwa po polsku może się zmieniać.
 * [aliases] to dawne nazwy zapisane w historii serii (migracja mapuje je na [id]).
 */
data class Exercise(
    val id: String,
    val namePl: String,
    val group: MuscleGroup,
    val type: ExerciseType,
    val tier: EquipmentTier,
    /** Ciężar startowy jako ułamek masy ciała (0 = ruch z masą ciała, dodatkowe obciążenie zaczyna od 0 kg). */
    val startBodyweightFraction: Float,
    val jointStress: Set<Joint>,
    val secondaryGroups: List<MuscleGroup>,
    val aliases: List<String>,
    /** Zamienniki (id) — ta sama grupa mięśniowa; pierwszy to domyślny „podmień jednym tapnięciem”. */
    val alternatives: List<String>,
    /** Nazwy z free-exercise-db do znalezienia zdjęć (dokładne dopasowanie nazwy, nie podciągi polskich nazw). */
    val freeDbNames: List<String>,
    val musclesText: String,
    val steps: List<String>,
    /** Trzy wskazówki techniki (neutralne, bez obietnic zdrowotnych). */
    val cues: List<String>,
    val videoQuery: String
) {
    /** Złożone 6–12, izolowane 8–15 (CLAUDE.md). */
    val repRange: RepRange = if (type == ExerciseType.COMPOUND) RepRange(6, 12) else RepRange(8, 15)

    /** Zalecana przerwa między seriami: złożone 120–180 s, izolowane 60–90 s. */
    val restSeconds: IntRange = if (type == ExerciseType.COMPOUND) 120..180 else 60..90

    /** Skok ciężaru po dobiciu górnej granicy: +2,5 kg górne ćwiczenia, +5 kg dolne. */
    val loadStepKg: Float = if (group.lowerBody) 5f else 2.5f

    val isBodyweight: Boolean get() = startBodyweightFraction == 0f

    /**
     * Skok ciężaru z uwzględnieniem ustawienia „małe skoki” z profilu: dla ćwiczeń z hantlami (poziom sprzętu hantle) i izolowanych
     * [com.bioos.domain.profile.SexParams.SMALL_STEP_KG] (1,25 kg); pozostałe ćwiczenia zostają przy standardowym skoku.
     */
    fun loadStep(smallSteps: Boolean): Float =
        if (smallSteps && (type == ExerciseType.ISOLATION || tier == EquipmentTier.DUMBBELLS)) com.bioos.domain.profile.SexParams.SMALL_STEP_KG else loadStepKg
}

/** Normalizacja nazw do porównań (małe litery, pojedyncze spacje). */
object NameNorm {
    private val PL = Locale("pl", "PL")
    private val spaces = Regex("\\s+")
    fun of(raw: String): String = raw.trim().lowercase(PL).replace(spaces, " ")
}
