package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.DictationReview
import org.junit.Assert.*
import org.junit.Test

class VoiceScopeFollowUpTest {
    @Test fun trailingStateBelongsToTheWeighedItem() {
        val line = "kurczak zagrodowy pierś 180 g ryż basmati 70 g suchego i brokuł na parze 200 g"
        val entries = IngredientDictation.parse(line, true).entries
        assertEquals(listOf(180.0, 70.0, 200.0), entries.map { it.amount.quantity.grams })
        assertTrue(entries[1].name.contains("basmati"))
        assertTrue(entries[1].name.contains("suchego"))
        assertEquals("brokuł na parze", entries[2].name)
    }

    @Test fun trailingCookingStateInDiet() {
        val rows = DietaVoiceMatcher.parseSpeechResult("makaron 120 g ugotowanego i marchew 80 g")
        assertEquals(2, rows.size)
        assertTrue(rows.first().rawText.contains("ugotowanego"))
        assertFalse(rows.last().rawText.contains("ugotowanego"))
        assertEquals(listOf(120.0, 80.0), rows.map { it.parsedGrams })
    }

    @Test fun leadingStateStillDescribesTheSameProduct() {
        val entries = IngredientDictation.parse("60 g suchego makaronu i 200 g gotowanej marchewki", true).entries
        assertEquals(listOf("suchego makaronu", "gotowanej marchewki"), entries.map { it.name })
    }

    private fun scope(text: String) {
        val row = DietaVoiceMatcher.parseSpeechResult(text).single()
        assertFalse(row.conflict.isNullOrBlank())
        assertNull(row.parsedGrams)
        assertTrue(IngredientDictation.parse(text, true).entries.isEmpty())
    }

    @Test fun trailingSweetenerVolume() = scope("herbata z cukrem dwie łyżeczki")
    @Test fun trailingAdditiveVolume() = scope("kasza z olejem 2 łyżki")
    @Test fun explicitExclusionIsNotAddition() {
        assertNull(DietaVoiceMatcher.parseSpeechResult("herbata bez cukru 200 ml").single().conflict)
    }
    @Test fun leadingMeasureHasScope() {
        assertNull(DietaVoiceMatcher.parseSpeechResult("2 łyżeczki masła z orzechów").single().conflict)
    }

    private fun fraction(text: String, value: String) {
        val product = Kit.product(777, "Kasza jaglana", n = Kit.rice, piece = 200.0)
        val row = DietaVoiceMatcher.parseSpeechResult(text).single()
        assertEquals("", DietaVoiceMatcher.resolveGramsText(row, product))
        val note = DictationReview.conversionNote(row.copy(product = product))
        assertTrue(note.orEmpty().contains(value))
    }
    @Test fun servingIsNotFat() = fraction("60% porcji kaszy jaglanej", "0,6")
    @Test fun otherPercentage() = fraction("25 procent porcji kaszy jaglanej", "0,25")
    @Test fun milkFatIsNotAServing() {
        val row = DietaVoiceMatcher.parseSpeechResult("mleko 2% 200 g").single()
        assertEquals(200.0, row.parsedGrams)
        assertNull(DictationReview.conversionNote(row))
    }

    @Test fun temperatureIsReadOnly() {
        val action = CookingVoiceCommands.parse("powtórz temperaturę piekarnika")
        assertNotNull(action)
        assertNotEquals(CookingVoiceAction.Next, action)
        assertNotEquals(CookingVoiceAction.Repeat, action)
    }
    @Test fun stopNarrationKeepsTimer() {
        val action = CookingVoiceCommands.parse("pauza, zatrzymaj odczyt")
        assertNotNull(action)
        assertNotEquals(CookingVoiceAction.CancelTimer, action)
        assertNotEquals(CookingVoiceAction.Close, action)
    }
    @Test fun negationDoesNotStopOrRepeat() {
        assertNull(CookingVoiceCommands.parse("nie zatrzymuj odczytu"))
        assertNull(CookingVoiceCommands.parse("nie powtarzaj temperatury"))
    }
}
