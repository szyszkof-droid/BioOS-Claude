package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ocena importu (tools/recipe-eval): metryki liczone w kodzie na znanym wyniku modelu. */
class RecipeEvalTest {
    private fun recipe(vararg lines: Pair<String, String>, steps: Int = 3): ParsedRecipe {
        val arr = lines.joinToString(",") { (n, t) -> """{"nazwa":"$n","tekst":"$t"}""" }
        val json = """{"nazwa":"Test","skladniki":[$arr],"kroki":[${(1..steps).joinToString(",") { "\"krok $it\"" }}]}"""
        return (RecipeParser.parse(json) as RecipeParse.Ok).recipe
    }

    private val expected = RecipeEval.parseExpected(
        """{"min_steps":3,"ingredients":[{"match":"twar","grams":250},{"match":"jajk","pieces":2},{"match":"mleka","ml":250},{"match":"posypka","optional":true}],
            "forbidden":["ciecier"],"alternatives":[["płatki owsiane","kasza gryczana"]]}"""
    )

    @Test fun `trafnosc, ilosci, zakazane i spoza tekstu`() {
        val r = recipe("twaróg" to "250 g twarogu", "jajka" to "2 jajka", "mleko" to "250 ml mleka", "ciecierzyca" to "200 g ciecierzycy",
            "płatki owsiane lub kasza gryczana" to "3 łyżki płatków owsianych lub kaszy gryczanej")
        val s = RecipeEval.score(expected, r, rejected = listOf("kurkuma"), charsIn = 4000, charsOut = 800)
        assertEquals(3, s.found); assertEquals(4, s.expectedCount)
        assertEquals(3, s.qtyChecked); assertEquals(3, s.qtyOk)
        assertEquals(listOf("ciecierzyca"), s.forbiddenHits)
        assertEquals(1, s.altChecked); assertEquals(1, s.altOk)
        assertTrue(s.outsideText.contains("kurkuma"))                      // odrzucone przez kontrolę pokrycia
        assertTrue(s.outsideText.any { it.contains("bez fragmentu źródłowego") })
        assertEquals(1000, s.tokensIn); assertEquals(200, s.tokensOut)
        assertTrue(s.stepsOk)
    }

    @Test fun `zla ilosc jest zgloszona z oczekiwana i odczytana wartoscia`() {
        val r = recipe("twaróg" to "300 g twarogu")
        val s = RecipeEval.score(expected, r, emptyList(), 0, 0)
        assertEquals(1, s.qtyChecked); assertEquals(0, s.qtyOk)
        assertTrue(s.qtyWrong.single().contains("250"))
    }

    @Test fun `format i podsumowanie nie padaja na pustych danych`() {
        assertEquals("brak wyników", RecipeEval.summary(emptyList()))
        val s = RecipeEval.score(expected, recipe("twaróg" to "250 g twarogu"), emptyList(), 100, 40)
        assertTrue(RecipeEval.format("x", s).contains("składniki 1/4"))
        assertTrue(RecipeEval.summary(listOf(s)).contains("25%"))
    }
}
