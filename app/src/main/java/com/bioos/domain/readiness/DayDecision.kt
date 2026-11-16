package com.bioos.domain.readiness

import java.util.Locale
import kotlin.math.roundToInt

enum class DayPlan { FULL, REDUCED, LIGHT, REST }

/** Próg trzystopniowy: wartość ≥ [ok] → poziom 0, ≥ [low] → 1, ≥ [veryLow] → 2, poniżej → 3. */
data class Steps3(val ok: Double, val low: Double, val veryLow: Double) {
    fun level(v: Double): Int = when { v >= ok -> 0; v >= low -> 1; v >= veryLow -> 2; else -> 3 }
}

/** Wszystkie progi decyzji dnia w jednym miejscu (parametry, nie na sztywno). */
data class DayDecisionParams(
    /** HRV względem normy 7 dni (iloraz). */
    val hrvRatio: Steps3 = Steps3(ok = 0.90, low = 0.80, veryLow = 0.70),
    /** Sen w godzinach. */
    val sleepHours: Steps3 = Steps3(ok = 7.0, low = 6.0, veryLow = 5.0),
    /** Subiektywna gotowość 1–10. */
    val readiness: Steps3 = Steps3(ok = 7.0, low = 5.0, veryLow = 3.0),
    /** Ile czynników na poziomie ≥ 2 musi się zgadzać, by ze „słabego dnia” zrobić odpoczynek (pojedynczy alarm to lekki dzień). */
    val restNeedsFactors: Int = 2,
    /** Objętość w dniu „−20%”. */
    val reducedVolumeFactor: Double = 0.8
)

data class DayInputs(
    val hrvMs: Double? = null,
    val hrvBaselineMs: Double? = null,
    val sleepHours: Double? = null,
    val readiness: Int? = null
)

/**
 * Decyzja dnia.
 * [factors] ile czynników (HRV, sen, gotowość) faktycznie wzięto pod uwagę; 0 = brak danych (plan bez zmian, powiedziane wprost).
 */
data class DayDecision(val plan: DayPlan, val title: String, val reasons: List<String>, val factors: Int, val hrvRatio: Double?)

object DayDecider {
    private val PL = Locale.forLanguageTag("pl-PL")
    private fun n0(v: Double) = String.format(PL, "%.0f", v)
    private fun n1(v: Double) = String.format(PL, "%.1f", v)

    fun decide(i: DayInputs, p: DayDecisionParams = DayDecisionParams()): DayDecision {
        val reasons = mutableListOf<String>()
        val levels = mutableListOf<Int>()

        // HRV względem normy (bez normy — nie oceniamy, tylko mówimy dlaczego)
        var ratio: Double? = null
        if (i.hrvMs != null && i.hrvBaselineMs != null && i.hrvBaselineMs > 0) {
            val r = i.hrvMs / i.hrvBaselineMs
            ratio = r
            val lv = p.hrvRatio.level(r)
            levels += lv
            val pct = (r * 100).roundToInt()
            reasons += when (lv) {
                0 -> "HRV ${n0(i.hrvMs)} ms to $pct% normy (${n0(i.hrvBaselineMs)} ms, średnia 7 dni) — w normie (próg ${(p.hrvRatio.ok * 100).roundToInt()}%)."
                else -> "HRV ${n0(i.hrvMs)} ms to $pct% normy (${n0(i.hrvBaselineMs)} ms, średnia 7 dni) — poniżej ${(thresholdBelow(lv, p.hrvRatio) * 100).roundToInt()}%."
            }
        } else if (i.hrvMs != null) {
            reasons += "HRV ${n0(i.hrvMs)} ms — zbieram normę (potrzebne min. ${ReadinessMath.BASELINE_MIN_DAYS} dni pomiarów), więc jeszcze jej nie oceniam."
        } else {
            reasons += "Brak porannego pomiaru HRV."
        }

        i.sleepHours?.let {
            val lv = p.sleepHours.level(it)
            levels += lv
            reasons += if (lv == 0) "Sen ${n1(it)} h — w normie (min. ${n0(p.sleepHours.ok)} h)."
            else "Sen ${n1(it)} h — poniżej ${n0(thresholdBelow(lv, p.sleepHours))} h."
        } ?: run { reasons += "Brak wpisu snu." }

        i.readiness?.let {
            val lv = p.readiness.level(it.toDouble())
            levels += lv
            reasons += if (lv == 0) "Gotowość $it/10 — dobra (min. ${n0(p.readiness.ok)})."
            else "Gotowość $it/10 — poniżej ${n0(thresholdBelow(lv, p.readiness))}."
        } ?: run { reasons += "Brak oceny gotowości." }

        if (levels.isEmpty()) {
            return DayDecision(DayPlan.FULL, "Pełny plan (brak danych porannych)", reasons + "Bez danych nie zmieniam planu — zmierz HRV, wpisz sen i gotowość, żeby dostać decyzję.", 0, ratio)
        }
        val worst = levels.max()
        val strong = levels.count { it >= 2 }
        val plan = when {
            worst >= 3 && strong >= p.restNeedsFactors -> DayPlan.REST
            worst >= 2 -> DayPlan.LIGHT
            worst == 1 -> DayPlan.REDUCED
            else -> DayPlan.FULL
        }
        if (plan == DayPlan.LIGHT && worst >= 3) reasons += "Jeden czynnik jest bardzo niski, ale inne nie potwierdzają zmęczenia — lekki dzień zamiast odpoczynku."
        val title = when (plan) {
            DayPlan.FULL -> "Pełny plan"
            DayPlan.REDUCED -> "Plan −${((1 - p.reducedVolumeFactor) * 100).roundToInt()}% objętości"
            DayPlan.LIGHT -> "Lekki dzień"
            DayPlan.REST -> "Odpoczynek"
        }
        return DayDecision(plan, title, reasons, levels.size, ratio)
    }

    /** Próg, którego dotyczy komunikat „poniżej …” dla poziomu 1–3. */
    private fun thresholdBelow(level: Int, s: Steps3): Double = when (level) { 1 -> s.ok; 2 -> s.low; else -> s.veryLow }
}
