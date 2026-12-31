package com.bioos.audit

import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.nutrition.*
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpeechScopeChainTest {
    private fun item(id: Long, name: String) = ProductData(
        id, name, null, null, emptyList(), Nutrients100(80.0, 3.0, 0.0, 17.0), ProductSource.OWN, true
    )
    private val milk = item(1, "Mleko")
    private val oats = item(2, "Płatki owsiane")
    private val pear = item(3, "Gruszka")
    private val cereal = item(4, "Płatki Vela").copy(brand = "Vela")
    private val catalog = object : ProductCatalog {
        override suspend fun all() = listOf(milk, oats, pear, cereal)
        override suspend fun setPieceWeight(id: Long, grams: Double) = error("no writes")
        override suspend fun adopt(product: ProductData) = error("no writes")
    }
    private suspend fun rows(text: String) = DietaVoiceMatcher.matchSpeechResult(text, catalog)

    @Test fun thirdClauseCannotBorrowConfirmationFromOtherClauses() = runBlocking {
        val actual = rows("100 g mleka i 50 g gruszki oraz wex 65 g płatków owsianych")
        assertEquals(listOf(milk, pear), actual.filter { it.isDbMatched }.map { it.product })
        assertEquals(65.0, actual.last().parsedGrams)
        assertTrue(actual.last().needsScopeConfirmation)
        assertEquals(listOf(oats), actual.last().localCandidates)
    }

    @Test fun deletionAndRematchInEitherOrderDoNotAuthoriseAnAmbiguousPortion() = runBlocking {
        for (sep in listOf(" i ", " oraz ", ", ", "\n")) {
            val actual = rows("50 g gruszki${sep}wela 100 ml mleka")
            val pending = actual.last()
            assertTrue(pending.needsScopeConfirmation)
            val resolved = rows("100 ml mleka").single()
            assertTrue(resolved.isDbMatched)
            val removeFirst = DictationReview.replaceIfCurrent(listOf(actual.first(), pending), pending, resolved)
            val replaceFirst = DictationReview.replaceIfCurrent(actual, pending, resolved).filter { it.id != actual[1].id }
            for (review in listOf(removeFirst, replaceFirst)) {
                assertEquals(pear, review.first().product)
                assertFalse(review.last().isDbMatched)
                assertEquals(listOf(1), DictationReview.problems(review))
            }
        }
    }

    @Test fun noInferredNegationAndNoScopeLeakThroughBrand() = runBlocking {
        val result = rows("100 g gruszki i Vela 50 g mleka")
        assertTrue(result.last().needsScopeConfirmation)
        assertNull(result.last().product)
        assertEquals(listOf(milk), result.last().localCandidates)
        assertTrue(rows("100 g gruszki i bez 50 g mleka").none { it.product == milk && it.isDbMatched })
    }

    @Test fun boundariesAndCompleteNamesStayUsable() = runBlocking {
        for (sep in listOf(", ", "\n", " oraz ")) {
            val result = rows("50 g gruszki i wex${sep}80 g mleka")
            assertEquals(milk, result.last().product)
            assertTrue(result.last().isDbMatched)
        }
        val ordinary = rows("50 g gruszki, 100 g płatków owsianych i 80 ml mleka")
        assertEquals(listOf(pear, oats, milk), ordinary.map { it.product })
        assertTrue(ordinary.all { it.isDbMatched && !it.needsScopeConfirmation })
    }

    @Test fun lineBreakThatChangesScopeIsNotLostInEitherOrder() {
        for (a in listOf("wela\n80 g mleka", "wela, 80 g mleka", "wela i 80 g mleka")) {
            val choices = listOf(a, "wela 80 g mleka")
            for (pair in listOf(choices, choices.reversed()))
                assertEquals(DietSpeechResult.Review(pair), DietSpeechResult.from(pair))
        }
    }

    @Test fun noSeparatorBetweenPortionsPreservesEvidenceOfAnUnknownWord() = runBlocking {
        val uncertain = rows("50 g gruszki wex 80 g mleka")
        assertTrue(uncertain.last().needsScopeConfirmation)
        assertFalse(uncertain.last().isDbMatched)
        val ordinary = rows("50 g gruszki 80 g mleka")
        assertEquals(listOf(pear, milk), ordinary.map { it.product })
        assertEquals(listOf(50.0, 80.0), ordinary.map { it.parsedGrams })
        assertTrue(ordinary.all { it.isDbMatched })
    }

    @Test fun completeMultiWordNameAndAbbreviatedQuantitiesArePreserved() = runBlocking {
        val result = rows("50 g płatków owsianych 80 ml mleka")
        assertEquals(listOf(oats, milk), result.map { it.product })
        assertTrue(result.all { it.isDbMatched })
        val unmeasured = rows("płatki owsiane 80 g mleka")
        assertTrue(unmeasured.last().isDbMatched)
    }

    @Test fun missingPrefixInAnEditedSnapshotCannotReassignScopeByPosition() = runBlocking {
        val phrase = "50 g gruszki i wela 100 g mleka oraz 40 g płatków owsianych"
        val draft = DietaVoiceMatcher.parseSpeechResult(phrase)
        assertEquals(4, draft.size)
        val edited = draft.filterIndexed { index, _ -> index != 1 }
        val checked = DietaVoiceMatcher.matchSpeechResult(phrase, catalog, items = edited)
        assertEquals(pear, checked.first().product)
        assertEquals(oats, checked.last().product)
        assertTrue(checked[1].needsScopeConfirmation)
        assertEquals(listOf(milk), checked[1].localCandidates)
        assertFalse(checked[1].isDbMatched)
    }
}
