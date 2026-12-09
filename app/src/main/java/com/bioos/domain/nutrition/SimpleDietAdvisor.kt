package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tryb prowadzenia diety (sekcja 5 planu): Dokładny (liczenie kcal/makro) lub Prosty (waga, talia, sytość i konkretne korekty jedzeniowe). */
enum class DietTrackingMode(val label: String) {
    DETAILED("Dokładny"),
    SIMPLE("Prosty")
}

/** Jednodotykowy sygnał sytości 1–5 (sekcja 5 planu). */
enum class SatietyLevel(val score: Int, val label: String) {
    VERY_HUNGRY(1, "Głodny"),
    SLIGHTLY_HUNGRY(2, "Lekki głód"),
    JUST_RIGHT(3, "W sam raz"),
    FULL(4, "Syty"),
    OVERFULL(5, "Przejedzony");

    companion object {
        fun fromScore(score: Int?): SatietyLevel? = entries.firstOrNull { it.score == score }
    }
}

/** Dzienny wpis sytości (jeden na dzień). */
data class SatietyEntry(val dayKey: String, val score: Int)

/** Zakres białka (Morton et al. 2018: 1,6–2,0 g/kg w masie/utrzymaniu, 1,8–2,2 g/kg na redukcji). */
data class ProteinRange(val minG: Int, val maxG: Int, val minPerKg: Double, val maxPerKg: Double)

enum class SimpleDietAction {
    COLLECT_DATA,
    KEEP_CURRENT,
    ADD_FOOD,
    REDUCE_FOOD,
    REDISTRIBUTE_OVERFULL
}

data class SimpleDietAdvice(
    val action: SimpleDietAction,
    val headline: String,
    val foodAction: String,
    val explanation: String,
    val weeklyRatePct: Double?,
    val weeklyDeltaKg: Double?,
    val avgSatiety7d: Double?,
    val proteinRange: ProteinRange
)

/**
 * Tryb prosty diety + sygnał sytości 1–5 + zakres białka 1,6–2,0 g/kg (czysty Kotlin, deterministyczny, bez AI).
 * Pozwala sterować masą/redukcją bez codziennego ważenia każdego produktu — na podstawie trendu wagi (% masy/tydz.),
 * zmiany talii (cm) oraz sygnału sytości 1–5.
 */
object SimpleDietAdvisor {
    private val PL = Locale.forLanguageTag("pl-PL")

    /** Praktyczny zakres białka (Morton et al. 2018): 1,6–2,0 g/kg (masa/utrzymanie) lub 1,8–2,2 g/kg (redukcja). */
    fun proteinRangeFor(weightKg: Float, goal: Goal): ProteinRange {
        val w = weightKg.coerceAtLeast(35f).toDouble()
        val (lo, hi) = when (goal) {
            Goal.MASS, Goal.MAINTAIN -> 1.6 to 2.0
            Goal.CUT -> 1.8 to 2.2
        }
        return ProteinRange((w * lo).roundToInt(), (w * hi).roundToInt(), lo, hi)
    }

    data class Input(
        val profile: UserProfile,
        val todayKey: String,
        val weights: List<WeightEntry>,
        val waistDeltaCm: Double? = null,
        val satietyEntries: List<SatietyEntry> = emptyList()
    )

    fun evaluate(input: Input): SimpleDietAdvice {
        val today = DayKeys.parse(input.todayKey)
        val lookbackStart = today.minusDays(20)
        val weightsInWindow = input.weights
            .filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(lookbackStart) && !d.isAfter(today) }
            .associateBy { it.dayKey }.values.sortedBy { it.dayKey }
        val cleanWeights = AdaptiveCalories.removeWaterSpikes(weightsInWindow, spikeKg = 1.5f)
        val recent = cleanWeights.filter { !DayKeys.parse(it.dayKey).isBefore(today.minusDays(6)) }
        val previous = cleanWeights.filter {
            val d = DayKeys.parse(it.dayKey); !d.isBefore(today.minusDays(13)) && d.isBefore(today.minusDays(6))
        }

        val satiety7d = input.satietyEntries
            .filter { val d = DayKeys.parse(it.dayKey); !d.isBefore(today.minusDays(6)) && !d.isAfter(today) && it.score in 1..5 }
            .associateBy { it.dayKey }.values.toList()
        val avgSatiety = if (satiety7d.isNotEmpty()) satiety7d.map { it.score }.average() else null
        val overfull = satiety7d.size >= 3 && avgSatiety != null && avgSatiety >= 4.2
        val veryHungry = satiety7d.size >= 3 && avgSatiety != null && avgSatiety <= 2.0

        val currentWeightKg = recent.lastOrNull()?.weightKg ?: input.profile.weightKg
        val pRange = proteinRangeFor(currentWeightKg, input.profile.goal)

        if (recent.size < 3 || previous.size < 3) {
            val satNote = when {
                overfull -> " Zgłaszasz przejedzenie (${n1(avgSatiety!!)}/5) — rozłóż jedzenie na więcej posiłków i nie przekraczaj ${pRange.maxG} g białka."
                veryHungry -> " Zgłaszasz duży głód (${n1(avgSatiety!!)}/5) — zwiększ objętość warzyw i pilnuj min. ${pRange.minG} g białka."
                else -> ""
            }
            return SimpleDietAdvice(
                action = SimpleDietAction.COLLECT_DATA,
                headline = "Zbieram trend wagi (${recent.size}/3 w tym tyg., ${previous.size}/3 w poprz.)",
                foodAction = "Waż się codziennie rano (min. 3× w tygodniu) i mierz talię raz w tygodniu.$satNote",
                explanation = "Optymalny przedział białka dla ${n1(currentWeightKg.toDouble())} kg: ${pRange.minG}–${pRange.maxG} g/dzień (${n1(pRange.minPerKg)}–${n1(pRange.maxPerKg)} g/kg).",
                weeklyRatePct = null,
                weeklyDeltaKg = null,
                avgSatiety7d = avgSatiety,
                proteinRange = pRange
            )
        }

        val meanRecent = recent.map { it.weightKg.toDouble() }.average()
        val meanPrevious = previous.map { it.weightKg.toDouble() }.average()
        val deltaKg = meanRecent - meanPrevious
        val ratePct = if (meanPrevious > 0.0) (deltaKg / meanPrevious) * 100.0 else 0.0
        val waistDelta = input.waistDeltaCm
        val waistGrowingFast = waistDelta != null && waistDelta >= 0.6

        val rateText = "Waga ${signed2(deltaKg)} kg/tydz. (${signed2(ratePct)}%/tydz.)" +
            (waistDelta?.let { ", talia ${signed1(it)} cm" } ?: "")

        return when (input.profile.goal) {
            Goal.MASS -> when {
                ratePct > 0.50 || (ratePct > 0.25 && waistGrowingFast) -> SimpleDietAdvice(
                    action = SimpleDietAction.REDUCE_FOOD,
                    headline = "Przyrost zbyt szybki — lekko zmniejsz porcje",
                    foodAction = "$rateText → od jutra usuń ok. 150–200 kcal (np. 1 kromkę pieczywa z masłem lub garść orzechów mniej).",
                    explanation = "Cel masy to +0,25–0,50% masy ciała/tydz. Ograniczamy odkładanie tkanki tłuszczowej w pasie.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                overfull && ratePct >= 0.15 -> SimpleDietAdvice(
                    action = SimpleDietAction.REDISTRIBUTE_OVERFULL,
                    headline = "Tempo dobre, ale zgłaszasz przejedzenie",
                    foodAction = "$rateText · sytość ${n1(avgSatiety!!)}/5 → nie dokładaj kalorii; rozłóż jedzenie na więcej posiłków albo zamień część objętości na gęstsze produkty (oliwa, ryż, masło orzechowe) i trzymaj białko w przedziale ${pRange.minG}–${pRange.maxG} g.",
                    explanation = "Zbyt dużo białka (> 2,0 g/kg) i objętościowych posiłków nie przyspiesza masy, a pogarsza komfort.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                ratePct < 0.15 -> {
                    val overfullHint = if (overfull) " Ponieważ zgłaszasz przejedzenie (${n1(avgSatiety!!)}/5), dodaj kalorie płynne lub gęste (np. łyżka oliwy do obiadu albo koktajl z bananem i masłem orzechowym)."
                    else " Np. łyżka oliwy do obiadu, banan z masłem orzechowym albo większa porcja ryżu/kaszy."
                    SimpleDietAdvice(
                        action = SimpleDietAction.ADD_FOOD,
                        headline = "Waga stoi — dołóż ok. +150–200 kcal",
                        foodAction = "$rateText → dołóż dziennie ok. 150–200 kcal.$overfullHint",
                        explanation = "Cel masy to +0,25–0,50%/tydz. Mała zmiana raz w tygodniu pozwala kontrolować talię.",
                        weeklyRatePct = ratePct,
                        weeklyDeltaKg = deltaKg,
                        avgSatiety7d = avgSatiety,
                        proteinRange = pRange
                    )
                }
                else -> SimpleDietAdvice(
                    action = SimpleDietAction.KEEP_CURRENT,
                    headline = "Tempo masy w celu (+0,25–0,50%/tydz.)",
                    foodAction = "$rateText → utrzymaj obecne posiłki bez zmian.",
                    explanation = "Białko w przedziale ${pRange.minG}–${pRange.maxG} g/dzień (${n1(pRange.minPerKg)}–${n1(pRange.maxPerKg)} g/kg) w pełni wystarcza.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
            }
            Goal.CUT -> when {
                ratePct < -1.0 || (ratePct <= -0.5 && veryHungry) -> SimpleDietAdvice(
                    action = SimpleDietAction.ADD_FOOD,
                    headline = if (ratePct < -1.0) "Redukcja zbyt szybka — zwolnij tempo" else "Duży głód przy dobrym tempie redukcji",
                    foodAction = "$rateText → dołóż ok. 150 kcal z białka i warzyw objętościowych (np. porcja twarogu lub ziemniaki gotowane), aby chronić mięśnie i regenerację.",
                    explanation = "Bezpieczne tempo redukcji to −0,5% do −1,0%/tydz. Cel białka: ${pRange.minG}–${pRange.maxG} g/dzień.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                ratePct > -0.35 -> SimpleDietAdvice(
                    action = SimpleDietAction.REDUCE_FOOD,
                    headline = "Redukcja zwolniła — odejmij ok. 150–200 kcal",
                    foodAction = "$rateText → od jutra zmniejsz dodatki tłuszczowe/skrobiowe o ok. 150–200 kcal (np. 1 łyżka oleju mniej lub o 1 kromkę pieczywa mniej).",
                    explanation = "Docelowe tempo redukcji to −0,5% do −1,0%/tydz. przy zachowaniu min. ${pRange.minG} g białka.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                else -> SimpleDietAdvice(
                    action = SimpleDietAction.KEEP_CURRENT,
                    headline = "Tempo redukcji w celu (−0,5% do −1,0%/tydz.)",
                    foodAction = "$rateText → utrzymaj obecne posiłki i pilnuj białka ${pRange.minG}–${pRange.maxG} g/dzień.",
                    explanation = "Stabilny spadek masy bez nadmiernego głodu.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
            }
            Goal.MAINTAIN -> when {
                ratePct > 0.30 || waistGrowingFast -> SimpleDietAdvice(
                    action = SimpleDietAction.REDUCE_FOOD,
                    headline = "Waga lekko rośnie — drobna korekta w dół",
                    foodAction = "$rateText → odejmij ok. 150 kcal dziennie (np. 1 mniejsza przekąska lub 1 kromka pieczywa mniej).",
                    explanation = "Cel to utrzymanie stabilnej masy (±0,25%/tydz.) i obwodu talii.",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                ratePct < -0.30 -> SimpleDietAdvice(
                    action = SimpleDietAction.ADD_FOOD,
                    headline = "Waga lekko spada — drobna korekta w górę",
                    foodAction = "$rateText → dołóż ok. 150 kcal dziennie (np. dodatkowy owoc z jogurtem lub garść orzechów).",
                    explanation = "Cel to utrzymanie stabilnej masy (±0,25%/tydz.).",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
                else -> SimpleDietAdvice(
                    action = SimpleDietAction.KEEP_CURRENT,
                    headline = "Waga stabilna — bez zmian w diecie",
                    foodAction = "$rateText → utrzymaj obecny sposób jedzenia.",
                    explanation = "Optymalny zakres białka: ${pRange.minG}–${pRange.maxG} g/dzień (${n1(pRange.minPerKg)}–${n1(pRange.maxPerKg)} g/kg).",
                    weeklyRatePct = ratePct,
                    weeklyDeltaKg = deltaKg,
                    avgSatiety7d = avgSatiety,
                    proteinRange = pRange
                )
            }
        }
    }

    /** Prosta serializacja ostatnich 14 wpisów sytości do SharedPreferences (bez migracji Room): `2026-12-09=3;2026-12-08=4`. */
    fun encodeSatiety(entries: List<SatietyEntry>): String =
        entries.filter { it.score in 1..5 }
            .associateBy { it.dayKey }
            .values
            .sortedByDescending { it.dayKey }
            .take(14)
            .joinToString(";") { "${it.dayKey}=${it.score}" }

    fun decodeSatiety(raw: String?): List<SatietyEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').mapNotNull { token ->
            val parts = token.split('=')
            if (parts.size != 2) return@mapNotNull null
            val day = parts[0].trim()
            val score = parts[1].trim().toIntOrNull()?.takeIf { it in 1..5 } ?: return@mapNotNull null
            if (day.length != 10) return@mapNotNull null
            SatietyEntry(day, score)
        }.sortedByDescending { it.dayKey }
    }

    private fun n1(v: Double) = String.format(PL, "%.1f", v)
    private fun signed1(v: Double) = String.format(PL, "%+.1f", v)
    private fun signed2(v: Double) = String.format(PL, "%+.2f", v)
}
