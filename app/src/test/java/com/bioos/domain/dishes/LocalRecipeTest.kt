package com.bioos.domain.dishes

import org.junit.Assert.*
import org.junit.Test
import com.bioos.data.dishes.*
import com.bioos.data.kitchen.KitchenLlm
import kotlinx.coroutines.runBlocking

class LocalRecipeTest {
    @Test fun separateSectionsAndSteps() {
        val raw = """
            Pierogi
            Składniki:
            Ciasto:
            Jajka 2 szt.
            Mąka pszenna - 1,5 szkl.
            Nadzienie
            130 g twarogu
            Sos:
            1/2 łyżeczki pieprzu
            Przygotowanie
            1. Zagnieć.
            2. Ulep i ugotuj.
            Przechowywanie:
            Zużyć do 2 dni.
        """.trimIndent()
        val p = checkNotNull(LocalRecipe.parse(raw))
        assertEquals("Pierogi", p.name)
        assertEquals(listOf("Ciasto", "Ciasto", "Nadzienie", "Sos"), p.ingredients.map { it.role })
        assertEquals(2.0, p.ingredients.first().pieces)
        assertEquals(1.5, p.ingredients[1].qty.houseCount)
        assertEquals(130.0, p.ingredients[2].grams)
        assertEquals(0.5, p.ingredients[3].qty.houseCount)
        assertEquals(listOf("Zagnieć.", "Ulep i ugotuj."), p.steps)
        assertEquals(raw, p.originalText)
    }

    @Test fun longIntroAndBaking() {
        val intro = "Wspomnienie rodzinne. ".repeat(1900)
        val p = checkNotNull(LocalRecipe.parse("Placek\n$intro\nLista składników\n100 g mąki\nPieczenie\nKrok 1: Piecz 25 minut w 180 °C.\nWartości odżywcze\n123 kcal"))
        assertEquals("Placek", p.name)
        assertEquals("Piecz 25 minut w 180 °C.", p.steps.single())
        assertEquals(100.0, p.ingredients.single().grams)
    }

    @Test fun keepUnmeasuredSpiceForReview() {
        val p = checkNotNull(LocalRecipe.parse("Zupa\nSkładniki\n- 1 kg ziemniaków\n- sól do smaku\nWykonanie\nZagotuj."))
        assertEquals(2, p.ingredients.size)
        assertNull(p.ingredients.last().grams)
    }

    @Test fun noProviderCallsEvenWhenConfigured() = runBlocking {
        var requests = 0
        val importer = RecipeImportService(KitchenLlm { _, _ ->
            requests++
            error("Unexpected model request")
        }, IngredientMatcher { MatchedLine(it.name, it.grams, null, LineStatus.UNKNOWN) })
        val result = importer.structureLocally("Kasza\nSkładniki\n120 g kaszy\nPrzygotowanie\nUgotuj.")
        assertTrue(result is RecipeImportResult.Draft)
        assertEquals(120.0, (result as RecipeImportResult.Draft).draft.lines.single().grams)
        assertTrue(importer.structureLocally("tylko tytuł") is RecipeImportResult.Failed)
        assertEquals(0, requests)
    }

    @Test fun unstructuredOrIncompleteTextIsNotImported() {
        assertNull(LocalRecipe.parse("Opowieść o daniu z 3 jajek"))
        assertNull(LocalRecipe.parse("Zupa\nSkładniki\n100 g marchwi"))
        assertNull(LocalRecipe.parse("Zupa\nSkładniki\n100 g marchwi\nPrzygotowanie\nPrzechowywanie\nW lodówce"))
    }
}
