package com.bioos.audit

import com.bioos.domain.dishes.LocalRecipe
import org.junit.Assert.*
import org.junit.Test

class PastedRecipeBoundaryTest {
    private val list = "\nKrem:\n15 g miodu\nDekoracja:\n10 g orzechów\nWykonanie\nWymieszaj.\nUdekoruj."

    @Test fun flattenedParagraphBeforeHeading() {
        val source = "Opis. ".repeat(3800) + "Składniki:" + list
        val parsed = requireNotNull(LocalRecipe.parse(source))
        assertEquals(listOf("Krem", "Dekoracja"), parsed.ingredients.map { it.role })
        assertEquals("Udekoruj.", parsed.steps.last())
    }

    @Test fun questionBeforeHeading() {
        val parsed = requireNotNull(LocalRecipe.parse("Co przygotować? Lista składników:" + list))
        assertEquals(listOf("Wymieszaj.", "Udekoruj."), parsed.steps)
    }

    @Test fun mentionInsideSentenceDoesNotStartARecipe() {
        assertNull(LocalRecipe.parse("Wymieszaj składniki:" + list))
        assertNull(LocalRecipe.parse("Opis. Składniki mają znaczenie:" + list))
    }

    @Test fun standaloneHeadingStillWorks() {
        val parsed = requireNotNull(LocalRecipe.parse("Deser\nSkładniki:" + list))
        assertEquals("Deser", parsed.name)
        assertEquals(2, parsed.ingredients.size)
    }
}
