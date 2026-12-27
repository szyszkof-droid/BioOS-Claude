package com.bioos.data.kitchen

import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpokenClausesTest {
    private fun keep(text: String, grams: Double) = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(
            Kit.product(40, "Masło", n = Kit.butter),
            Kit.product(41, "Kurczak", n = Kit.rice),
            Kit.product(42, "Ryż", n = Kit.rice)
        ))
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), catalog)
        val matched = rows.filter { it.isDbMatched }
        assertEquals(text, 1, matched.size)
        assertEquals("Ryż", matched.single().product?.name)
        assertEquals(grams, matched.single().gramsText.toDouble(), 0.001)
        val parsed = IngredientDictation.parse(text, allowBareNames = true)
        assertEquals(text, 1, parsed.ingredients.size)
        assertEquals(grams, parsed.ingredients.single().quantity.grams!!, 0.001)
        assertTrue(parsed.entries.single().name.startsWith("ryż", ignoreCase = true))
    }

    @Test fun omittedCommaBeforeMeasuredExclusion() = keep("125 g ryżu bez 20 g masła", 125.0)
    @Test fun spokenParentAndExcludedProduct() = keep("sto gramów ryżu bez 40 gramów kurczaka", 100.0)
    @Test fun separatedByConjunctionAndExclusion() = keep("dodaj 65 g ryżu ale bez 110 g kurczaka", 65.0)
    @Test fun amountAtEndBeforeExclusion() = keep("ryż 35 g bez 10 g masła", 35.0)
    @Test fun measuredExclusionBeforeNewCommand() = keep("bez 10 g masła dodaj 175 g ryżu", 175.0)
    @Test fun measuredExclusionWithPunctuation() = keep("90 g ryżu, bez 15 g masła", 90.0)

    @Test fun countedItemDoesNotAcquireExcludedButter() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(
            Kit.product(40, "Masło", n = Kit.butter), Kit.product(41, "Banan", n = Kit.rice, piece = 118.0)
        ))
        val text = "dwa banany bez 20 g masła"
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), catalog)
        assertEquals(listOf("Banan"), rows.filter { it.isDbMatched }.map { it.product?.name })
        assertEquals(236.0, rows.single { it.isDbMatched }.gramsText.toDouble(), 0.001)
        assertEquals(1, IngredientDictation.parse(text, allowBareNames = true).ingredients.size)
    }

    @Test fun unmeasuredExclusionStaysWithTheFood() {
        val text = "150 g jogurtu bez cukru i bez laktozy"
        val row = DietaVoiceMatcher.parseSpeechResult(text).single()
        assertTrue(row.rawText.endsWith("bez cukru i bez laktozy"))
        assertTrue(IngredientDictation.parse(text, allowBareNames = true).entries.single().name.endsWith("bez cukru i bez laktozy"))
    }

    @Test fun affirmativeThenVeto() = keep("125 g ryżu nie dodawaj 18 g masła", 125.0)
    @Test fun positiveThenVetoWithConjunction() = keep("dodaj 65 g ryżu ale nie dorzucaj 100 g kurczaka", 65.0)
    @Test fun vetoThenPositive() = keep("nie dorzucaj kurczaka dodaj 75 g ryżu", 75.0)
    @Test fun rejectFirstAmountOnly() = keep("nie chcę dodawać 20 g masła dorzuć 125 g ryżu", 125.0)
    @Test fun keepPunctuationSupport() = keep("nie dodawaj masła, dodaj 175 g ryżu", 175.0)
    @Test fun trailingVetoStillAppliesToTheFirstAmount() = runBlocking {
        val text = "110 g ryżu nie dodawaj"
        assertTrue(IngredientDictation.parse(text, allowBareNames = true).ingredients.isEmpty())
        assertFalse(DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), Kit.FakeCatalog()).any { it.isDbMatched })
    }

    @Test fun neitherIsRequested() = runBlocking {
        val text = "nie dodawaj 35 g masła nie dodawaj 110 g ryżu"
        assertTrue(IngredientDictation.parse(text, allowBareNames = true).ingredients.isEmpty())
        assertFalse(DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), Kit.FakeCatalog()).any { it.isDbMatched })
    }

    private fun rescue(query: String, competing: String, label: String, allow: Boolean) = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf())
        val plain = Kit.product(50, "Chleb", n = Kit.rice)
        val other = Kit.product(51, label, n = Kit.butter)
        catalog.sharedFn = { name ->
            when (name) {
                "chleb" -> SharedResolution.Sure(plain)
                competing -> SharedResolution.Sure(other)
                else -> SharedResolution.Unknown
            }
        }
        val drafts = Kit.FakeDrafts()
        val tool = DefaultKitchenToolExecutor(catalog, drafts, Kit.FakeWriter(), Kit.FakeDiary()) { emptyList() }
        val r = tool.execute(ToolCall.AddIngredient(query, Quantity(grams = 110.0), localOnly = true))
        assertTrue(r.toString(), r is ToolResult.Ambiguous)
        val offered = (r as ToolResult.Ambiguous).candidates
        assertTrue(plain in offered)
        assertEquals(allow, other in offered)
        assertNull(drafts.draft.ingredients.single().productId)
    }

    @Test fun noisySearchSkipsExcludedDairy() = rescue("chleb bez mleka i soi", "mleka", "Mleko", false)
    @Test fun noisySearchSkipsSecondExclusion() = rescue("chleb bez jajek i masła", "masła", "Masło", false)
    @Test fun positiveNoiseStillOffersChoices() = rescue("chleb chyba masło", "masło", "Masło", true)
}
