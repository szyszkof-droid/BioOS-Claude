package com.bioos.data.kitchen

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import org.junit.Assert.*
import org.junit.Test

/** Dieta. Masa po wyborze produktu, z kontrolą ręcznej zmiany i nazwą surowego wejścia. */
class FractionsEtap9Test {
    private val rice = Kit.catalogProducts().single { it.name == "Ryż" }

    private fun verify(phrase: String, grams: Double, manual: String? = null) {
        val rows = DietaVoiceMatcher.parseVoiceItems(phrase)
        assertEquals("Oczekiwano jednego składnika dla $phrase", 1, rows.size)
        val parsed = rows.single()
        val row = if (manual != null) parsed.editGrams(manual) else parsed
        val resolved = DietaVoiceMatcher.resolveGramsText(row, rice)
        val actual = resolved.replace(',', '.').toDoubleOrNull()
        val info = "$phrase → ${row.rawText} · podpowiedź ${row.gramsText} · po wyborze $resolved"
        assertNotNull(info, actual)
        assertEquals(info, grams, checkNotNull(actual), 0.001)
    }

    @Test fun controlMixedFractionOfFlour() = verify("2 1/4 kg mąki", 2250.0)
    @Test fun controlThreePacks() = verify("3 × 125 g sera", 375.0)
    @Test fun controlManualPackWeight() = verify("4 x 50 g masła", 90.0, "90")
    @Test fun controlSmallMixedQuantity() = verify("1 1/2 g soli", 1.5)

    @Test fun halfWithSpace() = verify("1 1/2 kg ryżu", 1500.0)
    @Test fun quarterWithSpace() = verify("1 1/4 kg ryżu", 1250.0)
    @Test fun threeQuartersWithSpace() = verify("1 3/4 kg ryżu", 1750.0)
    @Test fun twoAndAHalfWithSpace() = verify("2 1/2 kg ryżu", 2500.0)
    @Test fun manualEntryWins() = verify("1 3/4 kg ryżu", 80.0, "80")
    @Test fun unicodeHalf() = verify("1½ kg ryżu", 1500.0)
    @Test fun decimalComma() = verify("1,5 kg ryżu", 1500.0)
    @Test fun withConjunction() = verify("1 i 1/2 kg ryżu", 1500.0)
    @Test fun simpleFraction() = verify("3/4 kg ryżu", 750.0)
    @Test fun repeatedPacks() {
        val rows = DietaVoiceMatcher.parseVoiceItems("2 x 100 g ryżu")
        val grams = rows.map { row ->
            assertTrue("Osierocony fragment ${row.rawText}", row.rawText.contains("ryż", ignoreCase = true))
            DietaVoiceMatcher.resolveGramsText(row, rice).replace(',', '.').toDouble()
        }
        assertTrue("Masy opakowań $grams", grams == listOf(200.0) || grams == listOf(100.0, 100.0))
    }
}
