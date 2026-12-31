package com.bioos.data.kitchen

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Testy różnych transkrypcji tej samej wypowiedzi. Dane wejściowe są syntetyczne. */
class SpeechTextEtap9Test {
    private fun milk(text: String) = runBlocking {
        val catalog = Kit.FakeCatalog()
        val inputs = DietaVoiceMatcher.parseVoiceItems(text)
        val rows = DietaVoiceMatcher.matchAll(inputs, catalog)
        assertEquals("Procent nie jest osobnym składnikiem. ${rows.map { it.rawText }}", 1, rows.size)
        val row = rows.single()
        val choices = listOfNotNull(row.product) + row.localCandidates
        assertEquals("Dopasowanie lub propozycja ma zachować zawartość tłuszczu. $text",
            setOf("Mleko 3,2%"), choices.map { it.name }.toSet())
    }

    @Test fun controlSpokenDecimalPercent() = milk("szklanka mleka trzy przecinek 2 procent")
    @Test fun controlExclusionsThenFruit() {
        val rows = DietaVoiceMatcher.parseVoiceItems("chleb bez glutenu i soli i pomidor")
        assertEquals(2, rows.size)
        assertTrue(rows.first().rawText.endsWith("i soli"))
        assertEquals("pomidor", rows.last().rawText)
    }

    @Test fun digitFat() = milk("200 ml mleka 3,2%")
    @Test fun partiallySpokenFat() = milk("200 ml mleka 3 przecinek 2 procent")
    @Test fun fullySpokenFat() = milk("dwieście mililitrów mleka trzy przecinek dwa procent")

    private fun twoFoods(text: String) {
        val rows = DietaVoiceMatcher.parseVoiceItems(text).map { it.rawText.lowercase() }
        assertEquals("Dwa produkty w wypowiedzi $text → $rows", 2, rows.size)
        assertTrue(rows[0].contains("jogurt") && rows[0].contains("bez laktozy"))
        assertTrue(rows[1].contains("banan"))
    }

    @Test fun bananaWithoutCount() = twoFoods("100 g jogurtu bez laktozy i banan")
    @Test fun bananaWithCount() = twoFoods("100 g jogurtu bez laktozy i jeden banan")
    @Test fun twoExclusionsRemainTogether() {
        val rows = DietaVoiceMatcher.parseVoiceItems("100 g jogurtu bez laktozy i cukru").map { it.rawText.lowercase() }
        assertEquals(1, rows.size)
        assertTrue(rows.single().contains("bez laktozy i cukru"))
    }
}
