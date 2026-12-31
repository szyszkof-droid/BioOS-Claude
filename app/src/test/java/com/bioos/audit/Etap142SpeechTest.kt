package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.nutrition.*
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Etap142SpeechTest {
    private fun item(id: Long, name: String) = ProductData(
        id, name, null, null, emptyList(), Nutrients100(80.0, 3.0, 0.0, 17.0), ProductSource.OWN, true
    )
    private val rice = item(1L, "Ryż")
    private val yogurt = item(2L, "Jogurt")
    private val pear = item(3L, "Gruszka")
    private val catalog = object : ProductCatalog {
        override suspend fun all() = listOf(rice, yogurt, pear)
        override suspend fun setPieceWeight(id: Long, grams: Double) = error("Zapis miary podczas podglądu")
        override suspend fun adopt(product: ProductData) = error("Zapis produktu podczas podglądu")
    }

    private suspend fun uncertainTail(text: String) {
        val rows = DietaVoiceMatcher.matchSpeechResult(text, catalog)
        assertTrue("Pominięta druga część: $text", rows.size >= 2)
        assertEquals(yogurt, rows.first().product)
        assertTrue(rows.first().isDbMatched)
        assertFalse("Ryż zaakceptowany bez decyzji: $text", rows.any { it.product == rice && it.isDbMatched })
        assertTrue("Zgubiono potrzebę decyzji: $text", rows.drop(1).any {
            it.needsScopeConfirmation || it.conflict != null
        })
    }

    @Test fun brokenPrefixAfterFirstFood() = runBlocking {
        uncertainTail("100 g jogurtu i west 100 g ryżu")
    }
    @Test fun anotherPrefixAfterDifferentSeparator() = runBlocking {
        uncertainTail("120 g jogurtu oraz beks 80 g ryżu")
    }
    @Test fun unresolvedPrefixAfterComma() = runBlocking {
        uncertainTail("150 g jogurtu, zety 90 g ryżu")
    }
    @Test fun punctuationAlteringScopeMustNotBeSilentlyCollapsed() = runBlocking {
        val variants = listOf("zety, 80 g jogurtu", "zety 80 g jogurtu")
        for (pair in listOf(variants, variants.reversed())) {
            when (val input = DietSpeechResult.from(pair)) {
                is DietSpeechResult.Review -> assertEquals(variants.toSet(), input.alternatives.toSet())
                is DietSpeechResult.Single -> {
                    val rows = DietaVoiceMatcher.matchSpeechResult(input.text, catalog)
                    assertTrue(rows.isNotEmpty())
                    assertFalse(rows.any { it.product == yogurt && it.isDbMatched })
                    assertTrue(rows.any { it.needsScopeConfirmation || it.conflict != null })
                }
                DietSpeechResult.Empty -> fail("Zgubiono obie wersje")
            }
        }
    }
    @Test fun twoUnambiguousPortionsRemainReady() = runBlocking {
        val rows = DietaVoiceMatcher.matchSpeechResult("120 g jogurtu i 80 g ryżu", catalog)
        assertEquals(listOf(yogurt, rice), rows.map { it.product })
        assertEquals(listOf(120.0, 80.0), rows.map { it.parsedGrams })
        assertTrue(rows.all { it.isDbMatched && !it.needsScopeConfirmation })
    }
    @Test fun previousVariantsDoNotJumpToStepOne() {
        for (t in listOf("cofnij krok","poprzedni krok","krok wstecz","wróć o jeden krok")) {
            assertEquals(t, CookingVoiceAction.Previous, CookingVoiceCommands.parse(t))
        }
        assertEquals(CookingVoiceAction.GoToStep(1), CookingVoiceCommands.parse("krok 1"))
    }
    @Test fun damagedOrNegatedAudioCannotNavigate() {
        for (t in listOf("w niej krok","krok","nie cofaj kroku","nie przechodź dalej","")) {
            assertNull(t, CookingVoiceCommands.parse(t))
        }
    }
    @Test fun twoDistinctPortionsRequireAChoiceInEitherOrder() {
        val variants = listOf("15 g ryżu", "150 g ryżu")
        for (pair in listOf(variants, variants.reversed()))
            assertTrue(DietSpeechResult.from(pair) is DietSpeechResult.Review)
    }
}
