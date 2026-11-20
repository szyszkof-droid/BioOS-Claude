package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ilość musi mieć pokrycie w tekście linii: liczby od modelu bez odpowiednika w linii są ignorowane (brak liczby = „brak ilości”, nigdy domyślne 1). */
class QuantityCoverageTest {
    private fun parse(vararg ing: String): List<ParsedIngredient> {
        val json = """{"nazwa":"Test","skladniki":[${ing.joinToString(",")}],"kroki":["Wymieszaj."]}"""
        return (RecipeParser.parse(json) as RecipeParse.Ok).recipe.ingredients
    }

    private fun ing(name: String, text: String, g: String = "null", p: String = "null") = """{"nazwa":"$name","tekst":"$text","gramy":$g,"sztuki":$p}"""

    @Test fun `sztuki 1 od modelu przy linii bez liczby sa ignorowane`() {
        val r = parse(ing("awokado", "avocado, (cut into cubes)", p = "1"), ing("pico de gallo", "pico de gallo", p = "1"), ing("posypka", "posypka czekoladowa", g = "1"), ing("trufle", "trufle (gotowe lub domowe)", p = "1"))
        for (i in r) { assertNull(i.name, i.pieces); assertNull(i.name, i.grams) }
    }

    @Test fun `liczba od modelu zgodna z liczba w linii zostaje`() {
        val r = parse(ing("jajka", "2 całe jajka", p = "2"), ing("białko", "6 Białko", p = "6"), ing("trufle", "trufle", p = "1"))
        assertEquals(2.0, r[0].pieces!!, 0.0); assertEquals(6.0, r[1].pieces!!, 0.0); assertNull(r[2].pieces)
    }

    @Test fun `model z wymyslona liczba przy innej liczbie w linii - liczba z linii wygrywa`() {
        val r = parse(ing("twaróg", "250 g twarogu", g = "999"))
        assertEquals(250.0, r[0].grams!!, 0.0)
        assertTrue(r[0].qty.numbers.contains(250.0))
    }
}
