package com.bioos.audit

import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.nutrition.DietaVoiceMatcher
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
}
