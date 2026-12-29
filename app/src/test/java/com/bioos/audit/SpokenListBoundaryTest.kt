package com.bioos.audit

import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.ingredients.QuantityGrammar
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.LocalKitchenRequest
import com.bioos.domain.kitchen.MeasureOutcome
import com.bioos.domain.kitchen.MeasureResolver
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.*
import org.junit.Test

class SpokenListBoundaryTest {
    private fun kitchen(text: String) =
        IngredientDictation.parse(LocalKitchenRequest.parse(text).ingredients, allowBareNames = true)

    @Test fun truncatedListDoesNotMoveTheLastWeightToFruit() {
        val raw = "dodaj owsiankę 60 g płatków górskich miarka białka way gold standard czekoladowego garść borówek i 10 g"
        val parsed = kitchen(raw)
        assertTrue(parsed.toString(), "10 g" in parsed.unrecognized)
        assertEquals(listOf(60.0), parsed.entries.mapNotNull { it.amount.quantity.grams })
        assertEquals(60.0, parsed.entries.single { it.name == "płatków górskich" }.amount.quantity.grams)
        assertEquals("1 garść", parsed.entries.single { it.name == "borówek" }.amount.quantity.measure)
        assertEquals("1 miarka", parsed.entries.single { it.name.startsWith("białka way gold") }.amount.quantity.measure)
        assertTrue(parsed.entries.none { it.name.endsWith(" i") })
    }

    @Test fun completeListAfterHeading() {
        val raw = "Dodaj koktajl: 180 ml kefiru, miarka odżywki waniliowej, garść malin i 12 g wiórków"
        val parsed = kitchen(raw)
        assertEquals(listOf("kefiru", "odżywki waniliowej", "malin", "wiórków"), parsed.entries.map { it.name })
        assertEquals(listOf("180 ml", "1 miarka", "1 garść", null), parsed.entries.map { it.amount.quantity.measure })
        assertEquals(12.0, parsed.entries.last().amount.quantity.grams)
        assertTrue(parsed.unrecognized.isEmpty())
        val diet = DietaVoiceMatcher.parseSpeechResult(raw)
        assertEquals(4, diet.size)
        assertEquals("1 miarka odżywki waniliowej", diet[1].rawText)
        assertEquals(12.0, diet.last().parsedGrams)
    }

    @Test fun differentProductsAndTwoMeasuresWithoutPunctuation() {
        val raw = "dodaj deser 25 g migdałów dwie miarki kakao łyżka miodu oraz 32 g"
        val parsed = kitchen(raw)
        assertTrue(parsed.toString(), "32 g" in parsed.unrecognized)
        assertEquals(25.0, parsed.entries.single { it.name == "migdałów" }.amount.quantity.grams)
        assertEquals("2 miarki", parsed.entries.single { it.name == "kakao" }.amount.quantity.measure)
        assertEquals("1 łyżka", parsed.entries.single { it.name == "miodu" }.amount.quantity.measure)
        assertEquals(listOf(25.0), parsed.entries.mapNotNull { it.amount.quantity.grams })
    }

    @Test fun aScoopIsNotAnItem() {
        val row = kitchen("dwie miarki proszku").entries.single()
        assertEquals("proszku", row.name)
        assertNull(row.amount.quantity.pieces)
        assertEquals("2 miarki", row.amount.quantity.measure)
        val unit = QuantityGrammar.parse("2 miarki").pieceUnit
        assertNotNull(unit)
        assertNotEquals(PieceUnit.PIECE, unit)
        assertNotEquals(PieceUnit.HANDFUL, unit)
    }

    @Test fun singularScoopIsRetained() {
        val row = kitchen("miarkę białka w proszku").entries.single()
        assertEquals("białka w proszku", row.name)
        assertEquals("1 miarkę", row.amount.quantity.measure)
        assertNull(row.amount.quantity.grams)
        assertNull(row.amount.quantity.pieces)
    }

    @Test fun scoopDoesNotBorrowWeightOfWholeContainer() {
        val product = ProductData(
            7, "Kakao", null, null, emptyList(), Nutrients100(338.0, 20.0, 12.0, 35.0),
            ProductSource.OWN, true, pieceWeightG = 500.0
        )
        val input = "dwie miarki kakao"
        val measure = checkNotNull(kitchen(input).entries.single().amount.quantity.measure)
        assertTrue(MeasureResolver.resolve(measure, product, product.name) is MeasureOutcome.Unresolved)
        val row = DietaVoiceMatcher.parseSpeechResult(input).single()
        assertTrue(row.gramsText.isBlank())
        assertTrue(DietaVoiceMatcher.resolveGramsText(row, product).isBlank())
        assertEquals("35", DietaVoiceMatcher.resolveGramsText(row.editGrams("35"), product))
    }

    @Test fun explicitAmountAfterColonWithExclusionIsNotATitle() {
        val raw = "bez: 90 g ryżu i 20 g cukru"
        assertTrue(kitchen(raw).entries.isEmpty())
        assertTrue(DietaVoiceMatcher.parseSpeechResult(raw).none { it.parsedGrams != null })
    }

    @Test fun wholeListIsUnderTheNegativeHeading() {
        for (raw in listOf(
            "nie dodawaj: 70 g malin, 60 g truskawek",
            "pomiń: 120 ml jogurtu oraz 2 jabłka",
            "bez: 3 jajka, 80 g cebuli i 20 g kiełków"
        )) {
            assertTrue(raw, kitchen(raw).entries.isEmpty())
            assertTrue(raw, DietaVoiceMatcher.parseSpeechResult(raw).all { it.conflict != null })
        }
    }

    @Test fun ordinaryQualifierIsNotANegativeHeading() {
        val raw = "200 g jogurtu bez laktozy i 15 g migdałów"
        assertEquals(listOf(200.0, 15.0), kitchen(raw).entries.map { it.amount.quantity.grams })
        assertEquals(listOf(200.0, 15.0), DietaVoiceMatcher.parseSpeechResult(raw).map { it.parsedGrams })
    }

    @Test fun unlabelledTailIsNotAReplacement() {
        val row = kitchen("szklanka soku i 40 ml")
        assertEquals(listOf("40 ml"), row.unrecognized)
        assertEquals("1 szklanka", row.entries.single().amount.quantity.measure)
    }

    @Test fun suffixMassListIsUnchanged() {
        val result = kitchen("jabłko 150 g jogurt 80 g miód 12 g")
        assertEquals(listOf("jabłko", "jogurt", "miód"), result.entries.map { it.name })
        assertEquals(listOf(150.0, 80.0, 12.0), result.entries.map { it.amount.quantity.grams })
    }

    @Test fun prefixMassListIsUnchanged() {
        val result = kitchen("200 g kaszy łyżeczka oleju i trzy gruszki")
        assertEquals(listOf("kaszy", "oleju", "gruszki"), result.entries.map { it.name })
        assertEquals(200.0, result.entries.first().amount.quantity.grams)
        assertEquals(3.0, result.entries.last().amount.quantity.pieces)
    }

    @Test fun legitimateTrailingMassAndCorrection() {
        val entry = kitchen("jogurt 125 g jednak 160").entries.single()
        assertEquals("jogurt", entry.name)
        assertEquals(160.0, entry.amount.quantity.grams)
    }

    @Test fun singleProductWithoutTitle() {
        assertEquals("twarożek", kitchen("dodaj twarożek 90 g").entries.single().name)
        assertEquals(90.0, kitchen("dodaj twarożek 90 g").entries.single().amount.quantity.grams)
    }
}
