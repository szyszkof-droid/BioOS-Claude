package com.bioos.domain.checkin

import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup

/** Progi z CLAUDE.md (sekcja TYGODNIOWA KOREKTA) w jednym miejscu — testy i opis algorytmu odwołują się do tych samych liczb. */
object Thresholds {
    const val MIN_ADHERENCE = 0.70
    const val STEPS_MIN_ADHERENCE = 0.80
    const val MAX_CHANGES = 2

    // MASA
    const val MASS_RATE_MIN = 0.25         // kg/tydz.
    const val MASS_RATE_MAX = 0.5
    const val WAIST_STABLE_CM = 0.5        // ±cm / 2 tyg.
    const val MUSCLE_GROWTH_CM = 0.2       // „rośnie” = co najmniej +0,2 cm
    const val FAT_WAIST_RISE_CM = 1.0
    const val STALL_RATE = 0.1             // |zmiana| < 0,1 kg/tydz. = „stoi”
    const val BICEPS_STABLE_CM = 0.5
    const val LAG_GAP_CM = 1.0             // klatka − biceps w 4 tyg.
    const val LAG_GAP_BIG_CM = 1.5
    const val LAG_GAP_HUGE_CM = 2.0

    // REDUKCJA
    const val CUT_RATE_MIN = 0.25
    const val CUT_RATE_MAX = 0.5
    const val CUT_TOO_FAST = 0.7
    const val CUT_VERY_FAST = 1.0
    const val CUT_WAIST_FALL_CM = 0.3
    const val MUSCLE_LOSS_CM = 0.5
    const val STRENGTH_DROP = 0.05         // −5% siły w 4 tyg.

    // UTRZYMANIE (M1–M5)
    const val MAINT_RATE = 0.25            // ±kg/tydz.
    const val MAINT_MAX_OFFSET = 300       // korekta utrzymania nie schodzi poza ±300 kcal względem TDEE
    const val MAINT_MIN_OFFSET = -300

    // Zmiany
    const val KCAL_SMALL = 150
    const val KCAL_BIG = 200
    const val STEPS_EXTRA = 2000
    const val MASS_MIN_OFFSET = 100        // po obniżce naddatku nadal nadwyżka
    const val MASS_MAX_OFFSET = 350
    const val CUT_MIN_DEFICIT = -100       // po podwyżce nadal deficyt
    const val CUT_MAX_DEFICIT = -500
    const val VOLUME_SMALL = 2
    const val MAX_EXTRA_SETS_PER_GROUP = 4

    // Bezpieczeństwo i wskaźniki ciała (Etap 1)
    const val HRV_DROP = 0.03              // spadek tydzień do tygodnia o ≥ 3%
    const val SLEEP_MIN_HOURS = 6.0
    const val WHTR_CAUTION = 0.50          // stosunek talia / wzrost ≥ 0,50 (próg ostrzegawczy na masie)
}

/** Wynik adherence: [ratio] null = brak danych (nie da się ocenić, więc nie zmieniamy diety). */
data class Adherence(val done: Int, val total: Int) {
    val ratio: Double? get() = if (total <= 0) null else done.toDouble() / total
}

/** Sygnały policzone z surowych danych (wartości zaokrąglone: kg/tydz. do 0,01; cm do 0,1). null = brak danych na tę miarę. */
data class Signals(
    val weightRate: Double? = null,
    val prevWeightRate: Double? = null,
    val waist2w: Double? = null,
    val bicepsDelta: Double? = null,
    val chestDelta: Double? = null,
    val thighDelta: Double? = null,
    val calfDelta: Double? = null,
    val chestDelta4w: Double? = null,
    val bicepsDelta4w: Double? = null,
    /** Aktualna średnia masa ciała z ostatniego tygodnia (lub ostatni pomiar) — do wyliczenia tempa w % masy/tydz. */
    val currentWeightKg: Double? = null,
    /** Aktualny obwód talii (cm) z ostatniego pomiaru — do wskaźnika talia/wzrost (WHtR). */
    val currentWaistCm: Double? = null,
    /** Wzrost z profilu (cm) — do wskaźnika talia/wzrost (WHtR). */
    val heightCm: Int? = null
) {
    /** Tempo zmiany masy ciała jako % masy ciała na tydzień (np. +0.35 = +0,35%/tydz.). */
    val weightRatePct: Double?
        get() = if (weightRate != null && currentWeightKg != null && currentWeightKg > 0.0) {
            Math.round((weightRate / currentWeightKg) * 10000.0) / 100.0
        } else null

    /** Stosunek obwodu talii do wzrostu (WHtR, np. 0.51). */
    val waistToHeightRatio: Double?
        get() = if (currentWaistCm != null && heightCm != null && heightCm > 0 && currentWaistCm > 0.0) {
            Math.round((currentWaistCm / heightCm.toDouble()) * 1000.0) / 1000.0
        } else null
}

data class CorrectionContext(
    val goal: Goal,
    /** Aktualny naddatek (+) / deficyt (−) względem TDEE w kcal. */
    val currentKcalOffset: Int,
    val targetKcal: Int? = null,
    /** false = cel kcal zmieniono < 7 dni temu (zasada: raz na 7 dni). */
    val kcalChangeAllowed: Boolean = true,
    /** Dolna granica kcal zależna od płci ([com.bioos.domain.profile.SexParams.kcalFloor]); korekta nigdy nie schodzi poniżej. */
    val kcalFloor: Int = com.bioos.domain.profile.SexParams.kcalFloor(null),
    val diet: Adherence? = null,
    val training: Adherence? = null,
    /** Zmiana siły w 4 tyg. (−0,06 = −6%) i grupa z największym spadkiem. */
    val strengthChangePct: Double? = null,
    val weakestGroup: MuscleGroup? = null,
    /** Średnie HRV (RMSSD) z 3 ostatnich tygodni: [ten, poprzedni, wcześniejszy]. */
    val hrvWeekly: List<Double?> = emptyList(),
    val sleepHours: Double? = null,
    /** Już aktywne dodatkowe serie na grupę (limit [Thresholds.MAX_EXTRA_SETS_PER_GROUP]). */
    val activeExtraSets: Map<MuscleGroup, Int> = emptyMap(),
    /** Sygnały z dziennika cyklu (null = śledzenie wyłączone). Bez dat — raport jest zapisywany w bazie i nie może ujawniać danych cyklu. */
    val cycle: CycleCorrectionInput? = null,
    /** Grupy mięśniowe obecne w aktualnym planie treningowym (C18: nie dokładamy serii grupom nieobecnym w planie, np. czworogłowym przy blokadzie kolan). */
    val plannedGroups: Set<MuscleGroup> = MuscleGroup.entries.toSet(),
    val unknownDietDays: Int = 0
)

/**
 * Wejście z dziennika cyklu dla Tygodniowej Korekty. [gapHold]: status „Przerwa” (śledzenie włączone, prognozy nie wyłączone ręcznie) — reguła bezpieczeństwa
 * o NAJWYŻSZYM priorytecie. [weightPhasesDiffer]: porównywane tygodnie wagi wypadają w różnych fazach (sygnał wagi niepewny).
 */
data class CycleCorrectionInput(
    val gapHold: Boolean = false,
    val weightPhasesDiffer: Boolean = false,
    val policy: com.bioos.domain.cycle.UncertainWeightPolicy = com.bioos.domain.cycle.UncertainWeightPolicy.WAIT_WEEK,
    /** Trend wagi z ~4 tygodni (kg/tydz.) do potwierdzenia sygnału; null = za mało danych. */
    val weight4wRate: Double? = null
)

/** Proponowana zmiana. [priority]: mniejszy = ważniejszy (przy limicie 2 zmian). */
sealed interface Change {
    val rule: Int
    val priority: Int
    val text: String

    /** Nowy naddatek/deficyt względem TDEE; wykonuje go istniejący silnik [com.bioos.domain.nutrition.AdaptiveCalories] (nie drugi mechanizm). */
    data class KcalOffset(override val rule: Int, val newOffsetKcal: Int, val deltaKcal: Int, override val text: String) : Change {
        override val priority get() = 10
    }

    /** Dodatkowe serie tygodniowo dla grupy (+ ewentualnie na początek sesji) — wykonuje je istniejący planer objętości. */
    data class Volume(override val rule: Int, val group: MuscleGroup, val extraSets: Int, val moveFirst: Boolean, override val text: String, val lagging: Boolean = false) : Change {
        override val priority get() = if (lagging) 19 else 20
    }

    /** Tydzień deload (blok treningowy). */
    data class Deload(override val rule: Int = 0, override val text: String) : Change {
        override val priority get() = 0
    }

    /** Zalecenie kroków zamiast cięcia kalorii (nie ma docelowej liczby kroków w apce — to rekomendacja do potwierdzenia). */
    data class StepsAdvice(override val rule: Int, val extraSteps: Int, override val text: String) : Change {
        override val priority get() = 10
    }
}

data class Deferred(val text: String, val reason: String)

enum class VerdictKind { IDEAL, CHANGES, ADHERENCE_FIRST, DELOAD, INSUFFICIENT_DATA, NO_CHANGE, NO_RULES_FOR_GOAL, SAFETY_HOLD }

data class CorrectionReport(
    val goal: Goal,
    val verdictKind: VerdictKind,
    /** Werdykt w jednym zdaniu. */
    val verdict: String,
    /** Zmiany do zaakceptowania (max [Thresholds.MAX_CHANGES]). */
    val changes: List<Change>,
    /** Zmiany, które wynikały z reguł, ale zostały odłożone (z powodem). */
    val deferred: List<Deferred>,
    /** „Co zostaje bez zmian i dlaczego”. */
    val unchanged: List<String>,
    /** Zalecenia bez zmiany ustawień (np. sprawdź białko, sen). */
    val advice: List<String>,
    /** Liczby, na których oparto werdykt (do wyświetlenia). */
    val trends: List<String>,
    val matchedRules: List<Int>,
    /** Zerowa wersja to zapis sprzed kontroli aktualności pomiarów. */
    val signalsVersion: Int = SIGNALS_VERSION,
    val offsetAtGeneration: OffsetSnapshot? = null,
    val proteinWindow: List<Int?>? = null,
    val proteinWindowEnd: String? = null,
    /** Dni zawierające co najmniej jeden niepotwierdzony szacunek. Null dla starszych raportów. */
    val estimatedProteinDays: List<String>? = null,
    val intakeFingerprint: String? = null,
    val intakeWarning: String? = null
) {
    companion object { const val SIGNALS_VERSION = 1 }
    val currentSignals: Boolean get() = signalsVersion == SIGNALS_VERSION
}

/** null w manualKcal oznacza automatyczny dobór. Brak migawki to inny stan. */
data class OffsetSnapshot(val manualKcal: Int?)
