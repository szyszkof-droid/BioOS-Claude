package com.bioos.data.kitchen

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Stage10LanguageTest {
    private fun rows(text: String) = DietaVoiceMatcher.parseVoiceItems(text)

    @Test fun pluralGenitivesStayInsideBothParsersInEitherOrder() {
        for (pair in listOf("ryb i nasion", "nasion oraz ryb", "jaj oraz pestek", "pestek i jaj",
            "laktozy i przypraw", "aromatów i barwników", "gruszek oraz malin", "orzechów i truskawek")) {
            val text = "130 g pasty bez $pair"
            assertEquals(text, 1, rows(text).size)
            assertEquals(text, 1, IngredientDictation.parse(text, allowBareNames = true).entries.size)
        }
    }

    @Test fun distinctNominativesOrExplicitMeasurementsEndTheScope() {
        for (end in listOf("truskawka", "śliwka", "cytryna", "jabłko", "1 kiwi", "2 łyżki nasion", "ryba 80 g")) {
            val text = "150 g jogurtu bez cukru oraz $end"
            assertEquals(text, 2, rows(text).size)
        }
    }

    @Test fun unknownAndUndeclinableDoNotAddAnotherServing() {
        for (end in listOf("kiwi", "quarr", "jajka")) {
            assertEquals(end, 1, rows("130 g pasty bez mleka i $end").size)
        }
    }

    @Test fun contraryDescriptionCannotBeOfferedEvenWhenIndexed() = runBlocking {
        for ((query, name) in listOf("makaronu bez glutenu i jaj" to "Makaron jajeczny",
            "pasty bez jaj i ryb" to "Pasta rybna", "pasty bez soli i cukru" to "Pasta z cukrem")) {
            val bad = Kit.product(11, name, n = Kit.rice)
            val catalog = Kit.FakeCatalog(mutableListOf(bad)).apply {
                sharedFn = { com.bioos.domain.kitchen.SharedResolution.Sure(bad, verifiedByIndex = true) }
            }
            val row = DietaVoiceMatcher.matchAll(rows("130 g $query"), catalog).single()
            assertFalse(name, row.isDbMatched)
            assertTrue(name, row.localCandidates.isEmpty())
            assertNotNull(name, row.conflict)
        }
    }

    @Test fun unverifiedIsDistinctFromContradictedAndNeedsReview() = runBlocking {
        val unknown = Kit.product(11, "Jogurt bez laktozy", n = Kit.rice)
        val catalog = Kit.FakeCatalog(mutableListOf(unknown)).apply {
            sharedFn = { com.bioos.domain.kitchen.SharedResolution.Sure(unknown) }
        }
        val row = DietaVoiceMatcher.matchAll(rows("130 g jogurtu bez laktozy i cukru"), catalog).single()
        assertTrue(unknown in row.localCandidates)
        assertFalse(row.isDbMatched)
        assertNotNull(row.conflict)
    }

    @Test fun fullyDeclaredExclusionsAreEligible() = runBlocking {
        val ok = Kit.product(15, "Jogurt bez cukru i laktozy", n = Kit.rice)
        val row = DietaVoiceMatcher.matchAll(rows("130 g jogurtu bez laktozy i cukru"), Kit.FakeCatalog(mutableListOf(ok))).single()
        assertEquals(ok, row.product)
        assertTrue(row.isDbMatched)
    }

    @Test fun multiplyBeforeConvertingAndSplitting() {
        for ((expr, grams) in listOf("4 razy po 35 g" to 140.0, "4 X 1/4 kg" to 1000.0, "3×½ kg" to 1500.0,
            "2 razy 0,25 kg" to 500.0, "3 razy po 1/3 kg" to 1000.0)) {
            val item = rows("$expr masła").single()
            assertEquals(expr, grams, checkNotNull(item.parsedGrams), 0.001)
        }
        assertEquals(2, rows("120 g masła i 3 razy po 20 g ryżu").size)
    }

    @Test fun differentSpokenDecimalAndPercentForms() {
        for (form in listOf("1.5 proc.", "1,5 procenta", "1 przecinek 5%", "1,5 %", "jeden przecinek pięć procent")) {
            val text = rows("200 g kefiru $form").single().rawText
            assertTrue(text, text.replace('.', ',').contains("1,5%"))
        }
    }

    @Test fun ambiguousPercentagesDoNotBecomeAnotherProductOrAnInventedDecimal() = runBlocking {
        for (text in listOf("200 ml mleka 3 i 2 procent", "150 g jogurtu jeden oraz pięć proc.",
            "100 g kefiru 1% i 2%", "50 g sera 12 i 18 procent")) {
            val parsed = rows(text)
            assertEquals(text, 1, parsed.size)
            assertNotNull(text, parsed.single().conflict)
            val row = DietaVoiceMatcher.matchAll(parsed, Kit.FakeCatalog()).single()
            assertFalse(text, row.isDbMatched)
            assertNotNull(text, row.conflict)
            val kitchen = IngredientDictation.parse(text, allowBareNames = true)
            assertTrue(text, kitchen.entries.isEmpty())
            assertEquals(text, 1, kitchen.unrecognized.size)
        }
    }

    @Test fun preserveOtherIngredientsAndUnambiguousPercentages() {
        val mixed = rows("200 g kefiru 2 i 3 procent i 50 g ryżu")
        assertEquals(2, mixed.size)
        assertNotNull(mixed.first().conflict)
        assertTrue(mixed.last().rawText.contains("ryż"))
        val two = rows("100 g sera 12% i 200 g kefiru 2%")
        assertEquals(2, two.size)
        assertTrue(two.none { it.conflict != null })
    }
}
