package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.nutrition.DietSpeechResult
import org.junit.Assert.*
import org.junit.Test

/** Jedna transkrypcja po STT. Test nie symuluje mikrofonu, sieci ani Androida. */
class Etap15VoiceTest {
    private fun expect(action: CookingVoiceAction?, vararg phrases: String) {
        for (phrase in phrases) assertEquals(phrase, action, CookingVoiceCommands.parse(phrase))
    }

    @Test fun previousIsRelative() = expect(CookingVoiceAction.Previous,
        "poprzedni krok", "cofnij krok", "wróć o jeden krok", "krok wstecz",
        "wróć o 1 krok", "proszę, cofnij się o jeden krok", "punkt do tyłu")
    @Test fun nextIsRelative() = expect(CookingVoiceAction.Next,
        "następny krok", "przeczytaj następny krok", "kolejny punkt")
    @Test fun absoluteStep() = expect(CookingVoiceAction.GoToStep(1),
        "krok pierwszy", "wróć do kroku pierwszego", "krok 1")
    @Test fun numbersAreNotHours() = expect(null,
        "krok 18:00", "krok 12:00", "krok 7:30", "o 12:00 krok 3", "krok 5 minut")
    @Test fun brokenOrMissingText() = expect(null,
        "", "   ", "poprzedni rok", "o jeden krok", "w niej krok", "crop wstecz")
    @Test fun mentionsAreNotCommands() = expect(null,
        "jak anulować stoper", "czy ten krok jest poprzedni", "powiedział następny krok",
        "anuluj stoper albo zamknij przepis", "wstecz i dalej", "to jest minutnik")
    @Test fun negationSurvives() = expect(null,
        "nie cofaj kroku", "nie przechodź dalej", "nie anuluj stopper", "nie anuluj stopera",
        "nie uruchamiaj minutnika", "nie zamykaj przepisu")
    @Test fun oldCancel() = expect(CookingVoiceAction.CancelTimer,
        "anuluj stoper", "wyłącz minutnik", "stoper stop")
    @Test fun doubledConsonantCancel() = expect(CookingVoiceAction.CancelTimer, "anuluj stopper")
    @Test fun doubledConsonantGeneralizes() = expect(CookingVoiceAction.CancelTimer,
        "zatrzymaj stoppera", "stopper wyłącz", "proszę, wyłącz stopper")
    @Test fun noBroadFuzzyCancel() = expect(null,
        "anuluj stopkę", "stopper", "wyłącz stopień", "zatrzymaj stopera po chwili",
        "poprzedni krok anuluj stopper", "zamknij korek")
    @Test fun timerIsNotStep() = expect(CookingVoiceAction.StartTimer(0.5),
        "minutnik na pół minuty", "timer na 30 sekund")
    @Test fun conflictingRice() {
        val variants = listOf("dodaj 100 gramów ryżu nie jednak 150", "dodaj 100 gramów ryżu nie jednak 15")
        for (v in listOf(variants, variants.reversed())) {
            assertTrue(DietSpeechResult.from(v) is DietSpeechResult.Review)
        }
    }
    @Test fun negationCannotVanish() {
        val variants = listOf("bez 100 g ryżu", "100 g ryżu")
        for (v in listOf(variants, variants.reversed())) {
            assertTrue(DietSpeechResult.from(v) is DietSpeechResult.Review)
        }
    }
    @Test fun emptyLeadingCandidateRequiresChoice() {
        assertTrue(DietSpeechResult.from(listOf("", "dwa banany")) is DietSpeechResult.Review)
        assertEquals(DietSpeechResult.Empty, DietSpeechResult.from(listOf("", "  ")))
    }
    @Test fun duplicateDoesNotBlock() {
        assertEquals(DietSpeechResult.Single("150 g ryżu"),
            DietSpeechResult.from(listOf("150 g ryżu", " 150 g ryżu ", "150 g ryżu")))
    }
}
