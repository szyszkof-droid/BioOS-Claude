package com.bioos.domain.checkin

import com.bioos.domain.cycle.UncertainWeightPolicy
import kotlin.math.abs

/**
 * Korekty raportu wynikające z dziennika cyklu. Teksty są NEUTRALNE (bez dat, statusów i prognoz) — raport trafia do bazy, a dane cyklu mają osobną
 * ścieżkę (przełącznik kopii, brak w AI i logach). Kolejność: 1) reguła bezpieczeństwa „Przerwa” (najwyższy priorytet), 2) niepewny sygnał wagi (opóźnia wyłącznie zmiany OBNIŻAJĄCE kalorie).
 */
object CycleAdjust {
    const val SAFETY_VERDICT = "Reguła bezpieczeństwa: dalsze obniżanie kalorii jest wstrzymane. Skonsultuj się z lekarzem lub dietetykiem (to nie jest diagnoza)."
    const val SAFETY_ADVICE = "Dalsze obniżanie kalorii wstrzymano ze względów bezpieczeństwa. Skonsultuj się z lekarzem lub dietetykiem — aplikacja niczego nie diagnozuje."
    const val UNCERTAIN_REASON = "sygnał wagi niepewny (możliwe wahania wagi między porównywanymi tygodniami) — zmiana czeka"
    const val UNCERTAIN_TREND = "Sygnał wagi jest niepewny (możliwe wahania wagi między porównywanymi tygodniami)."

    private fun isLowering(ch: Change) = (ch is Change.KcalOffset && ch.deltaKcal < 0) || ch is Change.StepsAdvice

    fun apply(base: CorrectionReport, s: Signals, c: CorrectionContext, cy: CycleCorrectionInput): CorrectionReport {
        // 1) Przerwa + deficyt: wstrzymanie obniżania kalorii (najwyższy priorytet; nic innego tego nie odblokuje)
        if (cy.gapHold && c.currentKcalOffset < 0) {
            val lowering = base.changes.filter(::isLowering)
            return base.copy(
                verdictKind = VerdictKind.SAFETY_HOLD, verdict = SAFETY_VERDICT,
                changes = base.changes - lowering.toSet(),
                deferred = base.deferred + lowering.map { Deferred(it.text, "reguła bezpieczeństwa: dalsze obniżanie kalorii wstrzymane") },
                advice = listOf(SAFETY_ADVICE) + base.advice
            )
        }
        // 2) waga z różnych faz = niepewna: zmiana kalorii wynikająca z wagi czeka tydzień albo wymaga trendu 4 tygodni
        if (!cy.weightPhasesDiffer || cy.policy == UncertainWeightPolicy.OFF) return base
        val trends = base.trends + UNCERTAIN_TREND
        // opóźnienie dotyczy TYLKO zmian obniżających kalorie (mniejsza nadwyżka, większy deficyt, kroki zamiast cięcia); podwyższenie kalorii nie czeka
        val kcal = base.changes.filter(::isLowering)
        if (kcal.isEmpty()) return base.copy(trends = trends)
        val confirmed = cy.policy == UncertainWeightPolicy.TREND_4_WEEKS && cy.weight4wRate != null && s.weightRate != null &&
            abs(cy.weight4wRate - s.weightRate) <= com.bioos.domain.cycle.CycleParams.TREND_CONFIRM_TOLERANCE
        if (confirmed) return base.copy(trends = trends + "Trend wagi z 4 tygodni potwierdza sygnał tygodniowy.")
        val remaining = base.changes - kcal.toSet()
        val deferred = base.deferred + kcal.map {
            Deferred(it.text, if (cy.policy == UncertainWeightPolicy.TREND_4_WEEKS) "$UNCERTAIN_REASON do potwierdzenia trendem z 4 tygodni" else "$UNCERTAIN_REASON do kolejnego tygodnia")
        }
        val (kind, verdict) = when {
            remaining.isEmpty() -> VerdictKind.NO_CHANGE to "Zmiana kalorii wstrzymana: sygnał wagi jest niepewny — wrócę do niej w kolejnym tygodniu."
            else -> base.verdictKind to (base.verdict + " (zmiana kalorii wstrzymana — sygnał wagi niepewny)")
        }
        return base.copy(verdictKind = kind, verdict = verdict, changes = remaining, deferred = deferred, trends = trends)
    }
}
