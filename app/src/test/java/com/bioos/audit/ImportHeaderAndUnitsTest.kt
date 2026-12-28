package com.bioos.audit

import com.bioos.domain.dishes.*
import org.junit.Assert.*
import org.junit.Test

class ImportHeaderAndUnitsTest {
    @Test fun headingInIntroductionCannotCloseIngredientSection() {
        val text = "Kluski\nGotowanie\nKilka uwag\nSkładniki:\n80 g mąki\nPrzygotowanie\nZagnieć.\nUgotuj.\nWskazówki\nPodawaj gorące."
        val draft = requireNotNull(LocalRecipe.parse(text))
        assertEquals(listOf("Zagnieć.", "Ugotuj."), draft.steps)
        assertEquals("Kluski", draft.name)
    }

    @Test fun contentsAndLongPrefaceKeepSectionsAndLastStep() {
        val preface = "Masa\nSkładniki\nPieczenie\n" + "Opis. ".repeat(4400)
        val text = preface + "\nSkładniki:\nKrem:\n15 g miodu\nDekoracja:\n10 g orzechów\nWykonanie\nWymieszaj.\nUdekoruj."
        val draft = requireNotNull(LocalRecipe.parse(text))
        assertEquals(listOf("Krem", "Dekoracja"), draft.ingredients.map { it.role })
        assertEquals("Udekoruj.", draft.steps.last())
    }

    @Test fun noMethodAfterIngredientsMeansNoReadyRecipe() {
        assertNull(LocalRecipe.parse("Pieczenie\nSkładniki\n100 g sera\nNotatka"))
    }

    @Test fun inchSeparatorCannotChangeMeasureOrMaskMissingUnit() {
        for (sep in listOf("-", "‑", "‐", "–", "—")) {
            val value = "Use an 8${sep}inch dish."
            assertTrue(value, TranslationGuard.check(listOf(value), listOf("Użyj formy 20 cm.")).isEmpty())
            assertTrue(value, StepUnits.convert(value).contains("cm"))
            assertTrue(value, TranslationGuard.check(listOf(value), listOf("Użyj formy 8.")).isNotEmpty())
        }
    }
}
