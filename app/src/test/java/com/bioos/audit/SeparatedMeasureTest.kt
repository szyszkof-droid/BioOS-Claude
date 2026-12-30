package com.bioos.audit

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SeparatedMeasureTest {
    private fun single(text: String, name: String, quantity: Quantity) {
        for (bare in listOf(false, true)) {
            val parsed = IngredientDictation.parse(text, allowBareNames = bare)
            assertEquals(text, emptyList<String>(), parsed.unrecognized)
            assertEquals(text, 1, parsed.entries.size)
            val item = parsed.entries.single()
            assertEquals(text, name, item.name.replace(" ", "").replace(',', '.'))
            assertEquals(text, quantity, item.amount.quantity)
        }
    }

    @Test fun milkWithDecimalPercent() = single("mleko 3,2%, 250 ml", "mleko3.2%", Quantity(measure = "250 ml"))
    @Test fun recognizerSpacing() = single("mleko 3, 2%, 250 ml", "mleko3.2%", Quantity(measure = "250 ml"))
    @Test fun differentProduct() = single("kefir 1,8%, 250 ml", "kefir1.8%", Quantity(measure = "250 ml"))
    @Test fun noSpaceAfterComma() = single("śmietana 18%,25 g", "śmietana18%", Quantity(grams = 25.0))
    @Test fun plainFood() = single("twaróg półtłusty, 125 g", "twarógpółtłusty", Quantity(grams = 125.0))
    @Test fun fractionalMass() = single("czekolada 85%, 12,5 g", "czekolada85%", Quantity(grams = 12.5))
    @Test fun directSuffix() = single("kefir 1,8% 250 ml", "kefir1.8%", Quantity(measure = "250 ml"))

    @Test fun twoIndependentSuffixes() {
        val parsed = IngredientDictation.parse("mleko 3,2%, 120 ml, skyr 0%, 90 g")
        assertTrue(parsed.unrecognized.toString(), parsed.unrecognized.isEmpty())
        assertEquals(listOf(Quantity(measure = "120 ml"), Quantity(grams = 90.0)), parsed.entries.map { it.amount.quantity })
    }

    @Test fun quantityBelongsToFollowingProduct() {
        val parsed = IngredientDictation.parse("kefir 1,8%, 100 g ryżu", allowBareNames = true)
        assertEquals(listOf(Quantity(), Quantity(grams = 100.0)), parsed.entries.map { it.amount.quantity })
        assertEquals("ryżu", parsed.entries.last().name)
    }

    @Test fun secondQuantityNotAnImplicitCorrection() {
        val parsed = IngredientDictation.parse("100 g sera, 125 g", allowBareNames = true)
        assertEquals(100.0, parsed.entries.single().amount.quantity.grams!!, 0.0001)
        assertTrue(parsed.unrecognized.contains("125 g"))
    }

    @Test fun noImplicitUnitOrJoiningAcrossBoundaries() {
        for (tail in listOf(", 125", "; 125 g", ". 125 g", "\n125 g", ", 125 minut")) {
            val raw = "kefir 1,8%$tail"
            val first = IngredientDictation.parse(raw, allowBareNames = true).entries.first()
            assertEquals(raw, Quantity(), first.amount.quantity)
        }
    }

    @Test fun noSharingANumberAcrossAlternativeProducts() {
        val parsed = IngredientDictation.parse("mleko 2% lub 3,2%, 100 ml", allowBareNames = true)
        assertTrue(parsed.entries.isEmpty())
        assertTrue(parsed.unrecognized.isNotEmpty())
    }

    private fun verifyDiet(spoken: String, name: String, expected: Double) = runBlocking {
        val product = ProductData(77, name, nutrients = Nutrients100(60.0, 3.0, 3.0, 5.0),
            source = ProductSource.OWN, densityGPerMl = 1.03)
        val catalog = object : ProductCatalog {
            override suspend fun all() = listOf(product)
            override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> = error("Zapis w podglądzie")
        }
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(spoken), catalog)
        assertEquals(spoken, 1, rows.size)
        val row = rows.single()
        assertTrue(spoken, row.isDbMatched)
        assertEquals(expected, checkNotNull(row.parsedGrams), 0.001)
    }

    @Test fun milkDensityInDiet() = verifyDiet("mleko 3, 2%, 250 ml", "Mleko 3,2%", 257.5)
    @Test fun kefirDensityInDiet() = verifyDiet("kefir 1,8%, 100 ml", "Kefir 1,8%", 103.0)
    @Test fun gramsInDietDoNotUseDensity() = verifyDiet("śmietana 18%, 25 g", "Śmietana 18%", 25.0)
}
