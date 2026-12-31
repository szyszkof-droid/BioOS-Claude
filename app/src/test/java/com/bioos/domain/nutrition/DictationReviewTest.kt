package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.Kit
import org.junit.Assert.*
import org.junit.Test

class DictationReviewTest {
    private val row = EditableMenuIngredient(8, "owoc", "123", Kit.product(4, "Mango", n = Kit.rice))

    @Test fun halfWithSoundAlikePrefix() {
        val hint = checkNotNull(DictationReview.propose("pułmango i 2 jajka"))
        assertEquals("pół mango i 2 jajka", hint.text)
        assertTrue(DictationReview.supports(hint, listOf(row)))
    }
    @Test fun gluedFraction() {
        assertEquals("pół jabłka", DictationReview.propose("półjabłka")?.text)
    }
    @Test fun conjunctionRequiresSecondAmount() {
        assertEquals("jedno mango i dwa jajka", DictationReview.propose("jedno mangoi dwa jajka")?.text)
        assertEquals("jabłko i 20 g ryżu", DictationReview.propose("jabłkoi 20 g ryżu")?.text)
        assertNull(DictationReview.propose("mangoi 20 g"))
    }
    @Test fun similarNameDoesNotAuthorizeSplit() {
        val hint = checkNotNull(DictationReview.propose("pułmanga"))
        assertFalse(DictationReview.supports(hint, listOf(row)))
        assertFalse(DictationReview.supports(hint, emptyList()))
    }
    @Test fun doNotRewriteBrandsOrQualifiers() {
        for (text in listOf("Pirulo Banani 50 g", "Banan marki Mini", "półmleka 2%", "pułmango i ryż bez soli",
            "mangoi dwa jajka nie dodawaj sera", "mangoi 100 g mleka 2 procent")) {
            assertNull(text, DictationReview.propose(text))
        }
    }
    @Test fun countsBothMissingAndInvalid() {
        val items = listOf(row, row.editGrams(""), row.copy(product = null), row.copy(conflict = "zmiana"), row)
        assertEquals(listOf(1, 2, 3), DictationReview.problems(items))
    }
    @Test fun replacementUsesIdentityAndDoesNotResurrectDeletedIngredient() {
        val next = row.copy(id = 1, rawText = "poprawione")
        val edited = row.copy(rawText = "moja zmiana")
        assertEquals(listOf(edited), DictationReview.replaceIfCurrent(listOf(edited), row, next))
        assertTrue(DictationReview.replaceIfCurrent(emptyList(), row, next).isEmpty())
        assertEquals(next.copy(id = row.id), DictationReview.replaceIfCurrent(listOf(row), row, next).single())
    }
}
