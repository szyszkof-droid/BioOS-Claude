package com.bioos.data.dishes

import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SectionCompletenessTest {
    private val rows = listOf("100 g ryżu", "2 jajka", "20 g oliwy", "30 g sera")
    private val step = "Wymieszaj składniki."
    private val plain = listOf(null, null, null, null)

    private fun loadDraft(
        sections: List<String?>, lines: List<String> = rows, take: Int = lines.size,
        withLabels: Boolean = false, optional: Boolean = false,
        firstAttempt: JSONObject? = null
    ): Pair<Int, ParsedRecipe> = runBlocking {
        val source = buildList {
            add("Zapiekanka z warzywami")
            add("Składniki:")
            lines.forEachIndexed { i, line ->
                if (sections[i] != sections.getOrNull(i - 1)) sections[i]?.let { add("$it:") }
                add(line)
            }
            add("Przygotowanie:")
            add(step)
        }.joinToString("\n")
        val ingredients = JSONArray()
        lines.take(take).forEachIndexed { i, line ->
            val item = JSONObject().put("tekst", line)
                .put("nazwa", line.substringBefore(" +").substringAfterLast(" "))
                .put("opcjonalny", optional)
            if (withLabels) item.put("sekcja", sections[i])
            ingredients.put(item)
        }
        val payload = JSONObject().put("nazwa", "Zapiekanka z warzywami")
            .put("skladniki", ingredients).put("kroki", JSONArray().put(step)).toString()
        var calls = 0
        val llm = KitchenLlm { _, _ ->
            calls++
            Result.success(if (calls == 1 && firstAttempt != null) firstAttempt.toString() else payload)
        }
        val matcher = IngredientMatcher { p -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN) }
        val result = RecipeImportService(llm, matcher).structure(source) as RecipeImportResult.Draft
        calls to result.draft.recipe
    }

    private fun full(sections: List<String?>, withLabels: Boolean = false, optional: Boolean = false) {
        val (calls, recipe) = loadDraft(sections, withLabels = withLabels, optional = optional)
        assertEquals(sections, recipe.ingredients.map { it.role })
        assertEquals(rows, recipe.ingredients.map { it.text })
        assertFalse(recipe.warnings.toString(), recipe.warnings.any { it.contains("odpowiedź niepełna") })
        assertEquals(1, calls)
    }

    @Test fun headingsRecoveredWithoutModelLabels() = full(listOf(null, null, "Sos", "Sos"))

    @Test fun bothGroupsHaveNames() =
        full(listOf("Nadzienie", "Nadzienie", "Polewa", "Polewa"), withLabels = true)

    @Test fun optionalItemsAreStillSourceLines() =
        full(listOf("Farsz", "Farsz", "Sos", "Sos"), optional = true)

    @Test fun noSectionsStillOneRequest() = full(plain)

    @Test fun oneSplitLineDoesNotHideTwoMissingLines() {
        val input = listOf("200 g mąki + 20 g do podsypania") + rows.drop(1)
        val (calls, recipe) = loadDraft(listOf("Ciasto", "Ciasto", "Krem", "Krem"), input, take = 2)
        assertEquals(3, calls)
        assertEquals(3, recipe.ingredients.size)
        assertTrue(recipe.ingredients.any { it.role?.contains("do podsypania") == true })
        assertTrue(recipe.warnings.toString(), recipe.warnings.any { it.contains("2 z 4 pozycji") })
    }

    @Test fun actuallyIncompleteStillRetries() {
        val (calls, recipe) = loadDraft(plain, take = 2)
        assertEquals(3, calls)
        assertTrue(recipe.warnings.any { it.contains("2 z 4 pozycji") })
    }

    @Test fun completeRetryBeatsLongerButPartialAnswer() {
        val partial = JSONArray()
        rows.take(2).forEach {
            partial.put(JSONObject().put("tekst", it).put("nazwa", it.substringAfterLast(" ")))
        }
        val first = JSONObject().put("nazwa", "Zapiekanka z warzywami")
            .put("skladniki", partial)
            .put("kroki", JSONArray().put("Wymieszaj").put("składniki").put("dokładnie."))
        val (calls, recipe) = loadDraft(plain, firstAttempt = first)
        assertEquals(2, calls)
        assertEquals(rows, recipe.ingredients.map { it.text })
        assertEquals(listOf(step), recipe.steps)
        assertFalse(recipe.warnings.any { it.contains("odpowiedź niepełna") })
    }

    @Test fun translatedCompanionItemsKeepTheirSection() {
        val raw = JSONObject().put("nazwa", "Przyprawy")
            .put("skladniki", JSONArray().put(JSONObject()
                .put("nazwa", "sól i pieprz").put("tekst", "salt and pepper")))
            .put("kroki", JSONArray().put(step))
        val parsed = RecipeParser.parse(
            raw.toString(), foreign = true, source = "Sauce:\nsalt and pepper"
        ) as RecipeParse.Ok
        assertEquals(listOf("sól", "pieprz"), parsed.recipe.ingredients.map { it.name })
        assertEquals(listOf("Sauce", "Sauce"), parsed.recipe.ingredients.map { it.role })
    }
}
