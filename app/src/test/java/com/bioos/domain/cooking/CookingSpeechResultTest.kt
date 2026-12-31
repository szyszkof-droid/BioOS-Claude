package com.bioos.domain.cooking

import org.junit.Assert.*
import org.junit.Test

class CookingSpeechResultTest {
    private fun bothOrders(a: String, b: String) {
        for (pair in listOf(listOf(a, b), listOf(b, a))) {
            assertEquals(pair.toString(), CookingSpeechResult.NoAction, CookingSpeechResult.from(pair))
        }
    }

    @Test fun missingOrEmptyFirstResultCannotExecute() {
        for (input in listOf(emptyList(), listOf(""), listOf("", "cofnij"), listOf("  ", "anuluj minutnik"))) {
            assertEquals(CookingSpeechResult.NoAction, CookingSpeechResult.from(input))
        }
    }

    @Test fun noSilentReversalOrLostNegation() {
        bothOrders("poprzedni krok", "następny krok")
        bothOrders("nie cofaj", "cofnij")
        bothOrders("nie, wyłącz minutnik", "wyłącz minutnik")
        bothOrders("bez minutnika", "anuluj minutnik")
        bothOrders("dalej", "zakończ gotowanie")
    }

    @Test fun clockTimesAndDifferentStepsRequireClarification() {
        bothOrders("krok 18:00", "krok 18")
        bothOrders("krok dwunasty", "krok osiemnasty")
        bothOrders("przejdź do kroku 7", "krok 7:30")
        bothOrders("minutnik na pięć minut", "minutnik na piętnaście minut")
    }

    @Test fun alternativesCannotStopAnAlarmOrCloseTheScreen() {
        bothOrders("usłyszałem szum", "anuluj stopper")
        bothOrders("krok wstecz", "zatrzymaj stoper")
        bothOrders("zamknij korek", "zamknij przepis")
        bothOrders("minutnik na chwilę", "minutnik na 5 minut")
    }

    @Test fun previousAlternativeIsOnlyAQuestion() {
        for (a in listOf("poprzedni rok", "obcy dźwięk", "crop wstecz")) {
            assertEquals(CookingSpeechResult.AskPrevious, CookingSpeechResult.from(listOf(a, "poprzedni krok")))
            assertEquals(CookingSpeechResult.Command(CookingVoiceAction.Previous),
                CookingSpeechResult.from(listOf("poprzedni krok", a)))
        }
    }

    @Test fun equivalentCommandsCanProceed() {
        assertEquals(CookingSpeechResult.Command(CookingVoiceAction.CancelTimer),
            CookingSpeechResult.from(listOf("anuluj stopper", "wyłącz minutnik")))
        assertEquals(CookingSpeechResult.Command(CookingVoiceAction.GoToStep(12)),
            CookingSpeechResult.from(listOf("krok dwunasty", "krok 12")))
    }

    @Test fun timerSpellingIsStrictAndInflects() {
        for (name in listOf("stoper", "stopper", "timer", "czasomierz")) {
            assertEquals(CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse("usuń ${name}a"))
            assertEquals(CookingVoiceAction.StartTimer(2.0), CookingVoiceCommands.parse("ustaw $name na dwie minuty"))
        }
        for (text in listOf("anuluj stopkę", "stopper albo stoper", "cofnij i wyłącz stopper",
            "włącz stopień", "zatrzymaj stoppera jutro", "nie anuluj stoppera", "nie, anuluj stopper")) {
            assertNull(text, CookingVoiceCommands.parse(text))
        }
    }

    @Test fun standaloneCorrectionAndNegatedInstructionStayDistinct() {
        for (request in listOf("nie, wróć do kroku 6", "nie — przejdź do szóstego kroku")) {
            assertEquals(CookingSpeechResult.Command(CookingVoiceAction.GoToStep(6)),
                CookingSpeechResult.from(listOf(request)))
        }
        for (text in listOf("nie przechodź do kroku 6", "nie, zamknij przepis", "nie, stoper 5 minut",
            "nie, nie wracaj", "nie, nie, dalej")) {
            assertNull(text, CookingVoiceCommands.parse(text))
        }
    }
}
