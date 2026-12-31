package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

/** Kontrakty bezpieczeństwa produktu. Zmiana rekomendacji wymaga uzasadnienia w raporcie. */
class Etap14LoadBoundsTest {
    private fun scan(hrr: Int?, rir: Int?) {
        val errors = mutableListOf<String>()
        for (i in 1..1000) {
            val current = i / 100f
            val lower = LiveCoach.suggestedWeight(current, hrr, rir)
            if (lower != null && (!lower.isFinite() || lower <= 0f || lower >= current))
                errors += "$current -> $lower"
        }
        assertTrue("Błędne sugestie " + errors.size + " / 1000, przykłady " + errors.take(6), errors.isEmpty())
    }

    @Test fun noIncreaseOrFakeDecreaseFromRir() = scan(null, 0)
    @Test fun noIncreaseOrFakeDecreaseFromRecovery() = scan(8, 3)
    @Test fun simultaneousSignalsNeverIncreaseLoad() = scan(8, 0)

    @Test fun valueRejectedByEditorDoesNotGenerateLiveSuggestion() {
        for (w in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 501f, -1f)) {
            assertTrue(SetEntry.validate("Wyciskanie", w.toString(), "8", "2") is SetEntryResult.Error)
            for (h in listOf<Int?>(null, 8)) {
                assertNull("Nieprawidłowy ciężar $w HRR $h", LiveCoach.suggestedWeight(w, h, 0))
            }
        }
    }

    @Test fun liveAdviceAndSuggestionDoNotThrowForTransientTextInput() {
        for (s in listOf("NaN", "Infinity", "1e50", "-1", "", ",", "1,4")) {
            val w = s.replace(',', '.').toFloatOrNull() ?: 0f
            LiveCoach.advice(0, 8, w, 2, 100)
            val proposed = LiveCoach.suggestedWeight(w, 8, 2)
            if (!w.isFinite() || w <= 0f) assertNull(proposed)
            else assertTrue(proposed == null || proposed > 0f && proposed < w)
        }
    }

    @Test fun progressionMustStayLoggableAtTheMaximum() {
        val upper = SetEntry.MAX_WEIGHT_KG
        val spec = ProgressionSpec(RepRange(6, 12), 2.5f, 20f)
        for (exp in listOf(Experience.BEGINNER, Experience.INTERMEDIATE)) {
            for (kg in listOf(upper - 2.5f, upper - 1.25f, upper)) {
                val h = listOf(SessionSets(1L, 123L, List(3) { LoggedSet(kg, 15, 5) }))
                val p = DoubleProgression.next(spec, h, experience = exp)
                assertTrue("$exp $kg -> $p", p.weightKg.isFinite() && p.weightKg in 0f..upper)
                if (p.kind == ProgressionKind.ADD_LOAD) assertTrue(p.weightKg > kg)
                assertTrue(SetEntry.validate("Przysiad", p.weightKg.toString(),
                    p.targetReps.toString(), "2") is SetEntryResult.Ok)
            }
        }
    }
}
