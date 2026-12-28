package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Parametry silnika (wszystko w jednym miejscu, żeby testy i ewentualne ustawienia nie szukały stałych po kodzie). */
data class AdaptiveParams(
    /** Okno spożycia: tyle ostatnich pełnych dni (do wczoraj włącznie; dziś jest niepełny). */
    val intakeWindowDays: Int = 14,
    /** Okno, w którym liczymy dni z wagą. */
    val weightLookbackDays: Int = 21,
    val minWeightDays: Int = 14,
    /** Min. wpisów wagi w każdym z dwóch ostatnich tygodni (do średnich 7-dniowych). */
    val minWeightPerWeek: Int = 3,
    val minFoodDays: Int = 10,
    val minAdherence: Double = 0.70,
    /** Dzień z mniejszą sumą kcal uznajemy za niekompletnie zalogowany i nie liczymy do średniej. */
    val minLoggedDayKcal: Int = 1000,
    val kcalPerKg: Double = 7700.0,
    /** Wpis odstający od mediany sąsiadów (±3 dni, przy mniej niż 4 sąsiadach ±5 dni) o więcej niż tyle to woda/sól, nie tkanka. */
    val spikeKg: Float = 1.5f,
    /** Wzór nigdy nie znika całkiem — zostaje kotwicą przeciw błędom logowania. */
    val maxDataWeight: Double = 0.9,
    val minChangeIntervalDays: Int = 7,
    val maxStepKcal: Int = 250,
    /** null = dolna granica zależna od płci ([SexParams.kcalFloor]); wartość nadpisuje ją (testy). */
    val floorKcal: Int? = null,
    val ceilingKcal: Int = 4500,
    /** TDEE z danych poza tym zakresem względem wzoru uznajemy za błąd danych i przycinamy. */
    val plausibleMin: Double = 0.7,
    val plausibleMax: Double = 1.5
) {
    fun floorFor(sex: com.bioos.domain.profile.Sex?): Int = floorKcal ?: com.bioos.domain.profile.SexParams.kcalFloor(sex)

    /** Granica użyta w obliczeniach: wyższa z [floorFor] i BMR (cel nigdy poniżej podstawowej przemiany materii). */
    fun effectiveFloor(sex: com.bioos.domain.profile.Sex?, bmrKcal: Int): Int = maxOf(floorFor(sex), bmrKcal)
}

/** Ostatnio zastosowany cel kcal w trybie adaptacyjnym (zapisywany w bazie). */
data class CalorieTargetState(val targetKcal: Int, val changedOnDayKey: String, val goal: Goal, val previousKcal: Int)

/** Wyliczony krok adaptacji można dokończyć po przerwie, nawet gdy zmienił się dzień. */
data class CalorieTargetUpdate(val before: CalorieTargetState?, val after: CalorieTargetState)

enum class CalorieMode { FORMULA, ADAPTIVE }

/**
 * Wynik oceny. W trybie [CalorieMode.ADAPTIVE] [targetKcal] jest gotowym celem dnia (kroki są już w zmierzonym TDEE);
 * w [CalorieMode.FORMULA] jest null — cel liczy się jak dotąd ze wzoru razem z krokami ([DailyTargets.today]).
 * [newState] != null oznacza, że trzeba zapisać nowy stan (zmiana celu lub celu żywieniowego).
 */
data class CalorieDecision(
    val mode: CalorieMode,
    val targetKcal: Int?,
    val maintenanceKcal: Int,
    val newState: CalorieTargetState?,
    val explanation: List<String>
)

/**
 * Adaptacyjne TDEE i cel kalorii (czysty Kotlin, deterministyczny, bez LLM).
 *
 * Idea: rzeczywiste TDEE ≈ średnie spożycie − bilans z trendu wagi (średnia 7 dni vs poprzednie 7 dni, 7700 kcal/kg),
 * mieszane ze wzorem Mifflin-St Jeor × 1,35 tym mocniej, im mniej danych. Cel = TDEE + naddatek/deficyt dla celu.
 * Zabezpieczenia: za mało danych → wzór; zmiana najwyżej raz na 7 dni i o max ±250 kcal; dolna/górna granica.
 */
object AdaptiveCalories {

    data class Input(
        val profile: UserProfile,
        val todayKey: String,
        val weights: List<WeightEntry>,
        val intake: List<DayIntake>,
        val state: CalorieTargetState?,
        val userOverrideKcal: Int?,
        val params: AdaptiveParams = AdaptiveParams(),
        /** Reguła bezpieczeństwa (np. „Przerwa” z dziennika cyklu) przy deficycie: cel nie jest dalej obniżany. Powód nie jest zapisywany w wyjaśnieniu. */
        val holdLowering: Boolean = false,
        /** Akceptacja w Check-in może uzupełnić ostatni krok adaptacji w tym samym oknie. */
        val amendLastStep: Boolean = false
    )

    /**
     * Aktualny naddatek (+) / deficyt (−) względem TDEE, którym posługuje się silnik: ręczne nadpisanie (w tym to ustawiane przez
     * zaakceptowaną Tygodniową Korektę) albo wartość z celu i tempa. W trybie wzoru działa to samo nadpisanie jako „korekta kcal”.
     */
    fun effectiveOffset(profile: UserProfile, userOverrideKcal: Int?, adaptiveMode: Boolean): Int =
        userOverrideKcal ?: if (adaptiveMode) goalOffsetKcal(profile) else DailyTargets.interimAdjustmentKcal(profile.goal)

    /** Czy wolno teraz zmienić cel kcal (zasada „raz na 7 dni”, z odblokowaniem po zmianie celu żywieniowego). */
    fun changeAllowed(state: CalorieTargetState?, todayKey: String, goal: Goal, params: AdaptiveParams = AdaptiveParams()): Boolean {
        if (state == null || state.goal != goal) return true
        val since = DayKeys.daysBetween(state.changedOnDayKey, todayKey)
        return since !in 0 until params.minChangeIntervalDays
    }

    /** Naddatek (masa) / deficyt (redukcja) względem TDEE z tempa z profilu, w granicach z CLAUDE.md. */
    fun goalOffsetKcal(profile: UserProfile, kcalPerKg: Double = 7700.0): Int {
        val fromPace = (profile.paceKgPerWeek * kcalPerKg / 7.0).roundToInt()
        return when (profile.goal) {
            Goal.MASS -> fromPace.coerceIn(200, 350)
            Goal.CUT -> -fromPace.coerceIn(300, 500)
            Goal.MAINTAIN -> 0
        }
    }

    /**
     * Usuwa wpisy odstające o > [spikeKg] od mediany sąsiadów w ±3 dniach (potrzeba min. 3 sąsiadów). Gdy w ±3 dniach jest mniej niż 4 sąsiadów,
     * okno poszerza się do ±5 dni: inaczej dzień powrotu do wagi bazowej po 2-dniowym skoku wody (dwóch z trzech sąsiadów to skok) wypadał jako „skok”.
     */
    fun removeWaterSpikes(entries: List<WeightEntry>, spikeKg: Float): List<WeightEntry> =
        entries.filter { e ->
            fun within(days: Int) = entries.filter { o -> o !== e && abs(DayKeys.daysBetween(o.dayKey, e.dayKey)) <= days }
            val near = within(3)
            val neighbours = (if (near.size < 4) within(5) else near).map { it.weightKg }
            if (neighbours.size < 3) true else abs(e.weightKg - median(neighbours)) <= spikeKg
        }

    private fun median(v: List<Float>): Float {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
    }

    fun evaluate(i: Input): CalorieDecision {
        val p = i.params
        val profile = i.profile
        val today = DayKeys.parse(i.todayKey)
        val formulaMaintenance = (DailyTargets.bmrKcal(profile) * DailyTargets.ACTIVITY_FACTOR).roundToInt()

        // --- waga: jeden wpis na dzień (ostatni), okno, bez odstających ---
        val lookbackStart = today.minusDays(p.weightLookbackDays - 1L)
        val weightsInWindow = i.weights
            .filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(lookbackStart) && !d.isAfter(today) }
            .associateBy { it.dayKey }.values.sortedBy { it.dayKey }
        val weights = removeWaterSpikes(weightsInWindow, p.spikeKg)
        val recent = weights.filter { !DayKeys.parse(it.dayKey).isBefore(today.minusDays(6)) }
        val previous = weights.filter {
            val d = DayKeys.parse(it.dayKey); !d.isBefore(today.minusDays(13)) && d.isBefore(today.minusDays(6))
        }

        // --- jedzenie: pełne dni do wczoraj ---
        val intakeStart = today.minusDays(p.intakeWindowDays.toLong())
        val loggedDays = i.intake
            .filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(intakeStart) && d.isBefore(today) && it.kcal >= p.minLoggedDayKcal }
            .associateBy { it.dayKey }.values.toList()
        val adherence = loggedDays.size.toDouble() / p.intakeWindowDays

        val missing = buildList {
            if (weights.size < p.minWeightDays)
                add("waga: ${weights.size} z ${p.minWeightDays} wymaganych dni z pomiarem w ostatnich ${p.weightLookbackDays} dniach")
            if (recent.size < p.minWeightPerWeek || previous.size < p.minWeightPerWeek)
                add("do trendu trzeba min. ${p.minWeightPerWeek} pomiarów wagi w każdym z dwóch ostatnich tygodni (jest: ${recent.size} i ${previous.size})")
            if (loggedDays.size < p.minFoodDays)
                add("jedzenie: ${loggedDays.size} z ${p.minFoodDays} wymaganych dni zalogowanych (liczą się dni od ${p.minLoggedDayKcal} kcal)")
            else if (adherence < p.minAdherence)
                add("zalogowane jedzenie w ${pct(adherence)} dni, wymagane min. ${pct(p.minAdherence)}")
        }
        if (missing.isNotEmpty()) {
            return CalorieDecision(
                mode = CalorieMode.FORMULA,
                targetKcal = null,
                maintenanceKcal = formulaMaintenance,
                newState = null,
                explanation = listOfNotNull(
                    com.bioos.domain.profile.SexParams.sexNote(profile.sex),
                    "Za mało danych na adaptacyjny cel kalorii — cel z wzoru (Mifflin-St Jeor × ${n2(DailyTargets.ACTIVITY_FACTOR)} + kroki + korekta dla celu).",
                    "Brakuje: " + missing.joinToString("; ") + "."
                )
            )
        }

        // --- szacunek TDEE z danych ---
        val meanRecent = recent.map { it.weightKg.toDouble() }.average()
        val meanPrevious = previous.map { it.weightKg.toDouble() }.average()
        val deltaKgPerWeek = meanRecent - meanPrevious
        val dailyBalance = deltaKgPerWeek * p.kcalPerKg / 7.0
        val avgIntake = loggedDays.map { it.kcal }.average()
        val rawData = avgIntake - dailyBalance
        val lo = formulaMaintenance * p.plausibleMin
        val hi = formulaMaintenance * p.plausibleMax
        val dataTdee = rawData.coerceIn(lo, hi)
        val dataClamped = dataTdee != rawData

        val dataWeight = minOf(p.maxDataWeight, minOf(loggedDays.size.toDouble() / p.intakeWindowDays, weights.size.toDouble() / p.weightLookbackDays))
        val maintenance = (dataWeight * dataTdee + (1 - dataWeight) * formulaMaintenance).roundToInt()

        val offset = i.userOverrideKcal ?: goalOffsetKcal(profile, p.kcalPerKg)
        val rawTarget = maintenance.toLong() + offset
        val floor = p.effectiveFloor(profile.sex, DailyTargets.bmrKcal(profile))
        val proposal = rawTarget.coerceIn(floor.toLong(), p.ceilingKcal.toLong()).toInt()

        val lines = mutableListOf<String>()
        com.bioos.domain.profile.SexParams.sexNote(profile.sex)?.let { lines += it }
        lines += "Cel adaptacyjny uwzględnia aktywność pośrednio przez zmiany masy i zapisane spożycie. Nie doliczam drugi raz dzisiejszych kroków."
        lines += "Średnie spożycie: ${avgIntake.roundToInt()} kcal/dzień (zalogowane ${loggedDays.size} z ${p.intakeWindowDays} dni)."
        lines += "Trend wagi (średnia 7 dni): ${n1(meanPrevious)} → ${n1(meanRecent)} kg (${signed1(deltaKgPerWeek)} kg/tydz.), czyli bilans ok. ${signed0(dailyBalance)} kcal/dzień."
        lines += "TDEE z danych: ${dataTdee.roundToInt()} kcal" + (if (dataClamped) " (przycięte do rozsądnego zakresu względem wzoru ${lo.roundToInt()}–${hi.roundToInt()})" else "") +
            ", ze wzoru: $formulaMaintenance kcal; mieszam ${pct(dataWeight)} dane / ${pct(1 - dataWeight)} wzór → $maintenance kcal."
        lines += if (i.userOverrideKcal != null) "Twoja ręczna korekta: ${signed0(offset.toDouble())} kcal → $rawTarget kcal."
        else "${profile.goal.label}: ${signed0(offset.toDouble())} kcal względem TDEE → $rawTarget kcal."
        if (proposal.toLong() != rawTarget) {
            lines += if (proposal == floor) "Dolna granica bezpieczeństwa to $floor kcal — cel podniesiony."
            else "Górna granica to ${p.ceilingKcal} kcal — cel obniżony."
        }

        val state = i.state
        val previousTarget = state?.targetKcal ?: (formulaMaintenance.toLong() +
            DailyTargets.adjustmentFor(profile.goal, i.userOverrideKcal))
            .coerceIn(floor.toLong(), p.ceilingKcal.toLong()).toInt()
        lines += if (state == null)
            "Pierwszą zmianę liczę od wzoru bez kroków ($previousTarget kcal). Wczorajszy cel z historii może się różnić."
        else "Porównanie poniżej dotyczy kolejnych wartości w adaptacji, w tym jej początkowej podstawy bez kroków."
        val sinceChange = state?.let { DayKeys.daysBetween(it.changedOnDayKey, i.todayKey) }
        val goalSame = state?.goal == profile.goal
        val locked = state != null && goalSame && sinceChange != null && sinceChange in 0 until p.minChangeIntervalDays

        if (locked && !i.amendLastStep) {
            val left = p.minChangeIntervalDays - sinceChange!!.toInt()
            lines += "Cel kcal ${state!!.targetKcal} kcal zmieniony ${if (sinceChange == 0L) "dziś" else "$sinceChange ${dni(sinceChange.toInt())} temu"} " +
                "(z ${state.previousKcal} kcal, ${signed0((state.targetKcal - state.previousKcal).toDouble())} kcal). " +
                "Zmieniam najwyżej raz na ${p.minChangeIntervalDays} dni — kolejna możliwa za $left ${dni(left)}. Dane sugerują obecnie $proposal kcal."
            // Granice bezpieczeństwa obowiązują ZAWSZE, także w czasie blokady: po zmianie profilu (waga, wiek, płeć) zapisany cel może wypaść poza nie.
            // Korekta do granicy zachowuje datę ostatniej zmiany, więc blokada „raz na 7 dni” dalej liczy się od niej.
            val clamped = state.targetKcal.coerceIn(floor, p.ceilingKcal)
            if (clamped != state.targetKcal) {
                lines += if (clamped > state.targetKcal)
                    "Zapisany cel ${state.targetKcal} kcal jest poniżej aktualnej dolnej granicy bezpieczeństwa ($floor kcal: granica dla płci albo BMR z profilu) — cel podniesiony do $clamped kcal."
                else "Zapisany cel ${state.targetKcal} kcal przekracza górną granicę ${p.ceilingKcal} kcal — cel obniżony do $clamped kcal."
                return CalorieDecision(CalorieMode.ADAPTIVE, clamped, maintenance, state.copy(targetKcal = clamped, previousKcal = state.targetKcal), lines)
            }
            return CalorieDecision(CalorieMode.ADAPTIVE, state.targetKcal, maintenance, null, lines)
        }

        // Odświeżenie i świadoma korekta w tym samym kierunku dzielą jeden limit.
        // Cofnięcie zmiany pozostaje możliwe. Granice bezpieczeństwa stosujemy na końcu.
        val used = if (locked) previousTarget.toLong() - state!!.previousKcal else 0L
        val continuing = (used > 0 && proposal > previousTarget) || (used < 0 && proposal < previousTarget)
        val limit = if (continuing) (p.maxStepKcal - abs(used)).coerceAtLeast(0L).toInt() else p.maxStepKcal
        val rawStep = (proposal.toLong() - previousTarget).coerceIn(-limit.toLong(), limit.toLong()).toInt()
        val holdApplied = i.holdLowering && offset < 0 && rawStep < 0
        val step = if (holdApplied) 0 else rawStep
        val newTarget = (previousTarget + step).coerceIn(floor, p.ceilingKcal)
        val changed = newTarget != previousTarget

        val newState = when {
            changed -> CalorieTargetState(newTarget, i.todayKey, profile.goal, previousTarget)
            // Przy pełnym wykorzystaniu limitu zachowaj poprzednią wartość i odmierzaj
            // następny odstęp od akceptacji, także na przełomie tygodni.
            locked && state != null && state.changedOnDayKey != i.todayKey ->
                state.copy(changedOnDayKey = i.todayKey)
            state != null && !goalSame -> state.copy(goal = profile.goal)
            else -> null
        }

        lines += when {
            !changed && continuing && limit == 0 ->
                "Cel kcal bez zmian: $previousTarget kcal. Wykorzystano limit zmiany o ${p.maxStepKcal} kcal."
            !changed && holdApplied -> "Cel kcal bez zmian: $previousTarget kcal."
            !changed -> "Cel kcal bez zmian: $previousTarget kcal (zgodny z propozycją $proposal kcal)."
            newTarget == proposal -> "Zmieniam cel kcal: $previousTarget → $newTarget (${signed0((newTarget - previousTarget).toDouble())} kcal)."
            newTarget == floor -> "Zmieniam cel kcal: $previousTarget → $newTarget (dolna granica $floor kcal)."
            else -> "Zmieniam cel kcal: $previousTarget → $newTarget (${signed0((newTarget - previousTarget).toDouble())} kcal) — " +
                "największa dozwolona zmiana na raz to ±${p.maxStepKcal} kcal; docelowo $proposal kcal."
        }
        if (state != null && !goalSame) lines += "Zmienił się cel żywieniowy (${state.goal.label} → ${profile.goal.label}), więc ocena jest od razu, ale nadal małymi krokami."
        if (holdApplied) lines += "Reguła bezpieczeństwa: dalsze obniżanie kalorii jest wstrzymane. Skonsultuj się z lekarzem lub dietetykiem."
        lines += "Kroki są już w zmierzonym TDEE — nie dodaję ich osobno."
        return CalorieDecision(CalorieMode.ADAPTIVE, newTarget, maintenance, newState, lines)
    }

    private fun dni(n: Int) = if (n == 1) "dzień" else "dni"
    private fun pct(v: Double) = "${(v * 100).roundToInt()}%"
    private val PL = Locale.forLanguageTag("pl-PL")
    private fun n1(v: Double) = String.format(PL, "%.1f", v)
    private fun n2(v: Double) = String.format(PL, "%.2f", v)
    private fun signed1(v: Double) = String.format(PL, "%+.1f", v)
    private fun signed0(v: Double) = String.format(PL, "%+d", v.roundToInt())
}

/** Średnia z ostatnich dni — do wyświetlania („Średnia 7 dni”). */
object WeightTrend {
    fun meanLastDays(weights: List<WeightEntry>, todayKey: String, days: Int): Double? {
        val today = DayKeys.parse(todayKey)
        val from = today.minusDays(days - 1L)
        val inWindow = weights.filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(from) && !d.isAfter(today) }
        return if (inWindow.isEmpty()) null else inWindow.map { it.weightKg.toDouble() }.average()
    }
}
