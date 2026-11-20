package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Test

/** Nazwa składnika z ustrukturyzowanych źródeł (JSON-LD): bez ilości i jednostek, z zachowaniem słów będących częścią nazwy. */
class IngredientLineNameTest {
    @Test fun `jednostki polskie sa wycinane z nazwy`() {
        assertEquals("Mięso Mielone", IngredientLine.nameOf("800 Gramy Mięso Mielone"))
        assertEquals("Marchewka", IngredientLine.nameOf("1 Sztuka Marchewka"))
        assertEquals("Seler naciowy (opcjonalnie)".substringBefore(" ("), IngredientLine.nameOf("2 Łodygi Seler naciowy (opcjonalnie)"))
        assertEquals("Ziele angielskie", IngredientLine.nameOf("3 Ziarenka Ziele angielskie"))
        assertEquals("Olej", IngredientLine.nameOf("1 Trochę Olej"))
        assertEquals("Pomidory świeże lub z puszki", IngredientLine.nameOf("1 Kubek Pomidory świeże lub z puszki"))
        assertEquals("Masło", IngredientLine.nameOf("50 Gramy Masło"))
    }

    @Test fun `slowa bedace czescia nazwy zostaja`() {
        assertEquals("Liść laurowy", IngredientLine.nameOf("1 Sztuka Liść laurowy"))
        assertEquals("mąki pszennej", IngredientLine.nameOf("250 g mąki pszennej"))
    }
}
