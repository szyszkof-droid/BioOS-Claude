package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import org.junit.Assert.*
import org.junit.Test

class CookingReadbackTest {
    private fun command(words: String) = CookingVoiceCommands.parse(words)
    private fun reply(step: String?) = CookingVoiceCommands.temperatureReply(step)

    @Test fun timerIsASeparateAction() {
        assertSame(CookingVoiceAction.CancelTimer, command("zatrzymaj minutnik"))
        assertSame(CookingVoiceAction.PauseSpeech, command("wstrzymaj czytanie przepisu"))
        assertSame(CookingVoiceAction.PauseSpeech, command("pauza"))
        assertSame(CookingVoiceAction.PauseSpeech, command("przerwij odczyt kroku"))
        assertNull(command("nie wyłączaj lektora"))
        assertNull(command("pauza minutnika"))
    }
    @Test fun repeatSpecificValue() {
        assertSame(CookingVoiceAction.Repeat, command("powtórz krok"))
        assertSame(CookingVoiceAction.RepeatTemperature, command("odczytaj temperaturę pieczenia"))
        assertSame(CookingVoiceAction.RepeatTemperature, command("jaka jest temperatura w piekarniku?"))
    }
    @Test fun noTimeOrWeightInReadback() {
        val result = reply("Piecz 300 g ciasta przez 15 minut w 185°C.")
        assertTrue(result.contains("185°C"))
        assertFalse(result.contains("15"))
        assertFalse(result.contains("300"))
        assertTrue(reply("Piecz w 170–190 stopniach przez 20 minut").contains("170–190 stopniach"))
    }
    @Test fun missingParameterIsNotInferred() {
        assertTrue(reply(null).contains("nie podano"))
        assertTrue(reply("Piecz przez 45 minut.").contains("nie podano"))
    }
    @Test fun preserveUnitsAndContext() {
        val result = reply("Rozgrzej do 200°C, po chwili zmniejsz do 170°C.")
        assertTrue(result.contains("zmniejsz do 170°C"))
        assertTrue(result.contains("200°C"))
        assertTrue(reply("Piecz w 350 °F").contains("350 °F"))
    }
}
