package com.bioos.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class FoodTermsTest {
    @Test fun `dzieli po przecinku srednik i nowej linii`() =
        assertEquals(listOf("jajka", "orzechy", "ryby"), FoodTerms.parse("Jajka, orzechy; ryby"))

    @Test fun `usuwa puste i duplikaty ignorujac wielkosc liter i spacje`() =
        assertEquals(listOf("mleko", "seler"), FoodTerms.parse("  Mleko ,, MLEKO,\n seler  ,"))

    @Test fun `normalizuje polskie znaki wielkimi literami`() =
        assertEquals("żurek", FoodTerms.normalize("  ŻUREK "))

    @Test fun `pusty tekst daje pusta liste`() = assertEquals(emptyList<String>(), FoodTerms.parse("  , ;\n"))

    @Test fun `format i parse sa odwracalne`() {
        val terms = listOf("jajka", "orzechy")
        assertEquals(terms, FoodTerms.parse(FoodTerms.format(terms)))
    }
}
