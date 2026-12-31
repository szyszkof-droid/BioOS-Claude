package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import org.junit.Assert.*
import org.junit.Test

class CookingTimerGrammarTest {
    private val plurals = listOf(
        "anuluj timery", "wyłącz stopery", "anuluj minutniki", "anuluj wszystkie minutniki",
        "zatrzymaj oba czasomierze", "stoppery stop", "proszę, usuń obydwa timery",
        "skasuj wszystkich stoperów", "minutniki wyłącz", "kasuj timerów",
        "wyłącz czasomierzy", "anuluj wszystkich minutników"
    )

    private fun checkSelection(count: Int) {
        val controller = CookingController(RecipeSnapshot("Przepis", 1, emptyList(), listOf("Gotuj"))) { 0L }
        repeat(count) { controller.handle(CookingCommand.StartTimer(4.0 + it)) }
        for (text in plurals) {
            assertSame(text, CookingVoiceAction.ChooseTimer, CookingVoiceCommands.parse(text))
        }
        val message = controller.timerChoiceMessage()
        when (count) {
            0 -> assertTrue(message, message.contains("Nie ma aktywnych"))
            1 -> assertTrue(message, message.contains("nadal działa") && message.contains("Wyłącz"))
            else -> assertTrue(message, message.contains("Który") && message.contains("Wyłącz"))
        }
        assertEquals(count, controller.timers.size)
    }

    @Test fun pluralWithoutTimers() = checkSelection(0)
    @Test fun pluralWithOneTimer() = checkSelection(1)
    @Test fun pluralWithTwoTimers() = checkSelection(2)

    @Test fun singularImperativesStillCancel() {
        for (word in listOf("timer", "minutnik", "stoper", "stopper", "czasomierz")) {
            for (text in listOf("anuluj $word", "zatrzymaj ${word}a", "$word wyłącz", "proszę, usuń $word")) {
                assertSame(text, CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse(text))
            }
        }
    }

    @Test fun questionsNegationAndMentionsDoNotAct() {
        for (text in listOf(
            "nie anuluj timery", "nie, wyłącz stopery", "nie wyłączaj minutników",
            "anuluj wszystkie minutniki?", "czy mam wyłączyć stopery?", "wyłącz stoper?",
            "pokaż czasomierze", "w przepisie są dwa timery", "minutniki",
            "następny krok i wyłącz timery", "stopień", "zatrzymaj stopkę", "nie anuluj stoppera"
        )) assertNull(text, CookingVoiceCommands.parse(text))
    }

    @Test fun singularAndPluralHypothesesCannotAuthorizeCancellation() {
        val pair = listOf("anuluj timer", "anuluj timery")
        assertSame(CookingSpeechResult.NoAction, CookingSpeechResult.from(pair))
        assertSame(CookingSpeechResult.NoAction, CookingSpeechResult.from(pair.reversed()))
    }

    @Test fun pluralNeverStartsOneTimer() {
        assertNull(CookingVoiceCommands.parse("ustaw timery na pięć minut"))
        assertNull(CookingVoiceCommands.parse("stoppery na pół godziny"))
        assertEquals(CookingVoiceAction.StartTimer(5.0), CookingVoiceCommands.parse("ustaw timer na pięć minut"))
    }
}
