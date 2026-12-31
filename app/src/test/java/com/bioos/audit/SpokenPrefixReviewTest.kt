package com.bioos.audit

import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.DietSpeechResult
import com.bioos.domain.nutrition.DictationReview
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpokenPrefixReviewTest {
    private fun item(id: Long, name: String) = ProductData(
        id, name, null, null, emptyList(), Nutrients100(80.0, 3.0, 0.0, 17.0), ProductSource.OWN, true
    )
    private val rice = item(1, "Ryż")
    private val yogurt = item(2, "Jogurt")
    private val pear = item(3, "Gruszka")
    private val catalog = object : ProductCatalog {
        override suspend fun all() = listOf(rice, yogurt, pear)
        override suspend fun setPieceWeight(id: Long, grams: Double) = error("Zapis miary podczas podglądu")
        override suspend fun adopt(product: ProductData) = error("Zapis produktu podczas podglądu")
    }

    private fun matched(text: String) = runBlocking {
        ProductPickerController(catalog, this).matchDictatedProducts(text).matched
    }

    @Test fun keepCardAndGramsForManualSelection() = runBlocking {
        val rows = DietaVoiceMatcher.matchSpeechResult("beks 80 g ryżu", catalog)
        assertEquals(2, rows.size)
        val pending = rows.last()
        assertFalse(pending.isDbMatched)
        assertNull(pending.product)
        assertNotNull(pending.conflict)
        assertEquals(80.0, pending.parsedGrams)
        assertEquals(listOf(rice), pending.localCandidates)
    }

    @Test fun explicitNewLineSeparatesProducts() {
        assertEquals(listOf(rice), matched("beks\n80 g ryżu"))
    }

    @Test fun brokenFirstWordFromSpeech() {
        assertTrue(matched("west 100 g ryżu").isEmpty())
    }

    @Test fun otherUnresolvedWordBeforeMass() {
        assertTrue(matched("zety 80 g jogurtu").isEmpty())
    }

    @Test fun unknownVolumeScope() {
        assertTrue(matched("beks 120 ml jogurtu").isEmpty())
    }

    @Test fun explicitExclusionStaysExcluded() {
        assertTrue(matched("bez 100 g ryżu").isEmpty())
    }

    @Test fun previouslyIdentifiedProduct() {
        assertEquals(listOf(pear, rice), matched("gruszka 100 g ryżu"))
    }

    @Test fun separateUtteranceSegments() {
        assertEquals(listOf(yogurt), matched("zety, 80 g jogurtu"))
        assertEquals(listOf(yogurt), matched("zety i 80 g jogurtu"))
    }

    @Test fun explicitPositive() {
        assertEquals(listOf(rice), matched("dodaj 100 g ryżu"))
        assertEquals(listOf(yogurt), matched("80 g jogurtu"))
    }

    @Test fun automaticRematchDoesNotConfirmAnAmbiguousPrefix() = runBlocking {
        val rows = DietaVoiceMatcher.matchSpeechResult("wex 90 g ryżu", catalog)
        val pending = rows.last()
        assertFalse(pending.isDbMatched)
        val parsed = DietaVoiceMatcher.parseVoiceItems(pending.rawText).single()
        val rematched = DietaVoiceMatcher.matchAll(listOf(parsed), catalog).single()
        assertTrue(rematched.isDbMatched)
        val onlyRice = DictationReview.replaceIfCurrent(
            listOf(pending), pending, rematched).single()
        assertFalse(onlyRice.isDbMatched)
        assertNotNull(onlyRice.conflict)
        assertEquals(listOf(rice), onlyRice.localCandidates)
    }

    @Test fun brandOnlyBeforeQuantityDoesNotConfirmScope() = runBlocking {
        val cereal = item(4, "Płatki Nova").copy(brand = "Nova")
        val local = object : ProductCatalog by catalog {
            override suspend fun all() = listOf(cereal, rice)
        }
        val rows = DietaVoiceMatcher.matchSpeechResult("Nova 125 g ryżu", local)
        assertEquals(2, rows.size)
        assertFalse(rows.last().isDbMatched)
        assertNotNull(rows.last().conflict)
    }

    @Test fun changingTextAndRunningMatcherTwiceStillNeedsAnExplicitChoice() = runBlocking {
        val original = DietaVoiceMatcher.matchSpeechResult("ble 100 g jogurtu", catalog).last()
        val modified = original.editDescription("170 g jogurtu")
        val row = DietaVoiceMatcher.matchAll(listOf(modified), catalog).single()
        assertTrue(row.needsScopeConfirmation)
        assertFalse(row.isDbMatched)
        assertEquals(170.0, row.parsedGrams)
        assertEquals(listOf(yogurt), row.localCandidates)
        assertEquals(listOf(0), DictationReview.problems(listOf(row)))
    }

    @Test fun disagreementDoesNotDependOnRank() {
        for ((one, two) in listOf(
            "120 g ryżu" to "bez 120 g ryżu", "2 jabłka" to "3 jabłka",
            "50 g mąki" to "500 g mąki", "masło" to "masło orzechowe",
            "200 ml mleka bez laktozy" to "200 ml mleka z laktozą"
        )) {
            for (inputs in listOf(listOf(one, two), listOf(two, one), listOf(one, one, two))) {
                assertEquals(DietSpeechResult.Review(inputs.distinct()), DietSpeechResult.from(inputs))
            }
        }
    }

    @Test fun emptyLeadingHypothesisCannotBeReplacedAutomatically() {
        assertEquals(DietSpeechResult.Empty, DietSpeechResult.from(listOf("", " ")))
        assertEquals(DietSpeechResult.Review(listOf("2 gruszki")), DietSpeechResult.from(listOf("", "2 gruszki")))
    }

    @Test fun sameAmountInWordsDoesNotNeedExtraTap() {
        val first = "100 g ryżu"
        assertEquals(DietSpeechResult.Single(first), DietSpeechResult.from(listOf(first)))
        assertEquals(DietSpeechResult.Single(first), DietSpeechResult.from(listOf(first, "sto gramów ryżu")))
    }

    @Test fun brandWithNameAndExplicitPortionRemainsSelectable() = runBlocking {
        val cereal = item(4, "Płatki Nova").copy(brand = "Nova")
        val local = object : ProductCatalog by catalog {
            override suspend fun all() = listOf(cereal, rice)
        }
        val rows = DietaVoiceMatcher.matchSpeechResult("40 g płatków Nova i 90 g ryżu", local)
        assertEquals(2, rows.size)
        assertEquals(cereal, rows.first().product)
        assertEquals(rice, rows.last().product)
        assertTrue(rows.all { it.isDbMatched && !it.needsScopeConfirmation })
    }

    private fun scopedCatalog(lead: ProductData) = object : ProductCatalog by catalog {
        override suspend fun all() = listOf(lead, rice)
    }

    @Test fun fragmentOfReferenceNameCannotSilentlyAuthorizeNextIngredient() = runBlocking {
        val cereal = item(11, "Cereals ready-to-eat, MOM'S BEST, Sweetened WHEAT-FULS")
            .copy(source = ProductSource.USDA)
        val rows = DietaVoiceMatcher.matchSpeechResult("best 100 g ryżu", scopedCatalog(cereal))
        assertEquals(2, rows.size)
        assertTrue(rows.last().needsScopeConfirmation)
        assertFalse(rows.last().isDbMatched)
        assertEquals(listOf(rice), rows.last().localCandidates)
        assertEquals(listOf(0), DictationReview.problems(rows.drop(1)))
    }

    @Test fun descriptorOnUnbrandedCardIsNotAnIndependentIngredient() = runBlocking {
        val rows = DietaVoiceMatcher.matchSpeechResult(
            "nova 80 g ryżu", scopedCatalog(item(12, "Płatki Nova"))
        )
        assertEquals(2, rows.size)
        assertTrue(rows.last().needsScopeConfirmation)
        assertFalse(rows.last().isDbMatched)
    }

    @Test fun completeProductNameStillIntroducesAnIndependentIngredient() = runBlocking {
        val rows = DietaVoiceMatcher.matchSpeechResult(
            "gruszka 100 g ryżu", scopedCatalog(pear.copy(brand = "Sad"))
        )
        assertEquals(2, rows.size)
        assertTrue(rows.last().isDbMatched)
        assertFalse(rows.last().needsScopeConfirmation)
    }
}
