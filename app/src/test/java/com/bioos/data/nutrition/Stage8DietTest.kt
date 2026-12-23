package com.bioos.data.nutrition

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Stage8DietTest {
    @Test fun pastedDecimalSeparators() {
        val rows = AiMenuIngredients.splitIngredients("1,25 kg ziemniaków, 4.5 g kakao; 2,5 g soli")
        assertEquals(listOf(1250.0, 4.5, 2.5), rows.map { it.parsedGrams })
    }

    @Test fun pastedMixedFraction() {
        val rows = AiMenuIngredients.splitIngredients("1 ¼ kg batatów\n1½ g pieprzu")
        assertEquals(listOf(1250.0, 1.5), rows.map { it.parsedGrams })
    }

    @Test fun manualMassSurvivesNewProduct() {
        val row = DietaVoiceMatcher.parseVoiceItems("200 g jogurtu").single().copy(gramsText = "80")
        assertEquals("80", DietaVoiceMatcher.resolveGramsText(row, Kit.product(60, "Jogurt", n = Kit.cottage)))
    }

    @Test fun explicitEditOverridesDensityAndAllowsClearing() {
        val product = Kit.product(60, "Jogurt", n = Kit.cottage).copy(densityGPerMl = 1.15)
        val row = DietaVoiceMatcher.parseVoiceItems("200 ml jogurtu").single()
        assertEquals("70,5", DietaVoiceMatcher.resolveGramsText(row.editGrams("70,5"), product))
        assertEquals("", DietaVoiceMatcher.resolveGramsText(row.editGrams(""), product))
        assertEquals("200", DietaVoiceMatcher.resolveGramsText(row.editGrams("200"), product))
    }

    private fun choose(phrase: String, expected: String, rival: String) = runBlocking {
        val good = Kit.product(71, expected, n = Kit.cottage).copy(source = ProductSource.OFF)
        val bad = good.copy(id = 72, name = rival, source = ProductSource.OWN)
        for (pair in listOf(listOf(bad, good), listOf(good, bad))) {
            val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(phrase), Kit.FakeCatalog(pair.toMutableList()))
            val item = rows.single()
            assertTrue("$phrase -> $item", item.product == good || (item.product == null && good in item.localCandidates))
        }
    }

    @Test fun sideDish() = choose("120 g ziemniaków", "Ziemniaki", "Kotlet i ziemniaki")
    @Test fun extraPreposition() = choose("40 g makaronu", "Makaron", "Pierś z indyka z makaronem")
    @Test fun mainDish() = choose("100 g indyka", "Indyk", "Indyk z warzywami")
    @Test fun excludeAddedSalt() = choose("75 g masła z solą", "Masło z solą", "Masło bez dodatku soli")
    @Test fun negativeInsideParentheses() = choose("75 g chleba (bez glutenu)", "Chleb bez glutenu", "Chleb z glutenem")
    @Test fun twoExclusions() = choose("100 g chleba bez glutenu i soli", "Chleb bez glutenu i soli", "Chleb bez glutenu z solą")
    @Test fun positiveAmountBeginsNewRow() {
        val rows = DietaVoiceMatcher.parseVoiceItems("80 g chleba bez glutenu i 15 g masła")
        assertEquals(listOf(80.0, 15.0), rows.map { it.parsedGrams })
    }
}
