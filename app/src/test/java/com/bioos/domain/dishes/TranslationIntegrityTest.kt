package com.bioos.domain.dishes

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TranslationIntegrityTest {
    private fun checkStep(id: String, original: String, translation: String, warn: Boolean) {
        val raw = JSONObject()
            .put("nazwa", "Próba")
            .put("skladniki", JSONArray().put(JSONObject().put("nazwa", "ryż").put("tekst", "100 g ryżu")))
            .put("kroki_oryg", JSONArray().put(original))
            .put("kroki", JSONArray().put(translation))
        val recipe = (RecipeParser.parse(raw.toString(), foreign = true) as RecipeParse.Ok).recipe
        val issues = TranslationGuard.check(listOf(original), listOf(translation))
        println("$id $original -> $translation $issues")
        assertEquals(issues, recipe.warnings)
        assertEquals("$id $original -> $translation $issues", warn, issues.isNotEmpty())
    }

    @Test fun ovenAndHyphenatedDiameter() = checkStep("T01",
        "Preheat the oven to 350°F. Choose a 9-inch pan.",
        "Rozgrzej piekarnik do 180°C. Wybierz formę 23 cm.", warn = false)

    @Test fun meatsWithConvertedWeights() = checkStep("T02",
        "Place 12 oz chicken and 1 lb beef in the pan.",
        "Umieść 340 g kurczaka i 454 g wołowiny w formie.", warn = false)

    @Test fun liquidVolumes() = checkStep("T03",
        "Add 1.5 cups milk and 2 tbsp olive oil.",
        "Dodaj 355 ml mleka i 30 ml oliwy.", warn = false)

    @Test fun timeIsPreserved() = checkStep("T04",
        "Bake for 35 minutes.",
        "Piecz 35 minut.", warn = false)

    @Test fun changedTime() = checkStep("T05",
        "Bake for 35 minutes.",
        "Piecz 36 minut.", warn = true)

    @Test fun wrongPounds() = checkStep("T06",
        "Place 12 oz chicken and 1 lb beef in the pan.",
        "Umieść 340 g kurczaka i 544 g wołowiny w formie.", warn = true)

    @Test fun missingWeight() = checkStep("T07",
        "Place 12 oz chicken and 1 lb beef in the pan.",
        "Umieść 340 g kurczaka w formie.", warn = true)

    @Test fun swappedMeatWeights() = checkStep("T08",
        "Place 12 oz chicken and 1 lb beef in the pan.",
        "Umieść 454 g kurczaka i 340 g wołowiny w formie.", warn = true)

    @Test fun differentIngredient() = checkStep("T09",
        "Add 1.5 cups milk and 2 tbsp olive oil.",
        "Dodaj 355 ml mleka i 30 ml wody.", warn = true)

    @Test fun tenfoldAmount() = checkStep("T10",
        "Add 1.5 cups milk and 2 tbsp olive oil.",
        "Dodaj 355 ml mleka i 300 ml oliwy.", warn = true)

    @Test fun diameterWithSpace() = checkStep("T11",
        "Choose a 9 inch pan.",
        "Wybierz formę 23 cm.", warn = false)

    @Test fun diameterWithHyphen() = checkStep("T12",
        "Choose a 9-inch pan.",
        "Wybierz formę 23 cm.", warn = false)

    @Test fun ovenTemperature() = checkStep("T13",
        "Preheat the oven to 350°F.",
        "Rozgrzej piekarnik do 180°C.", warn = false)

    @Test fun builtInConversion() = checkStep("T14",
        "Choose a 9-inch pan.",
        StepUnits.convert("Choose a 9-inch pan."), warn = false)

    @Test fun largerTin() = checkStep("diameter", "Use a 12-inch tin.", "Użyj formy 30 cm.", false)
    @Test fun shortSide() = checkStep("side", "Cut 4-inch strips.", "Pokrój na paski 10 cm.", false)
    @Test fun wrongSide() = checkStep("wrong", "Cut 4-inch strips.", "Pokrój na paski 19 cm.", true)
    @Test fun reorderedPair() = checkStep("order", "Mix 100 g beef and 250 g chicken.",
        "Wymieszaj 250 g kurczaka i 100 g wołowiny.", false)
    @Test fun changedPair() = checkStep("swap", "Mix 100 g beef and 250 g chicken.",
        "Wymieszaj 100 g kurczaka i 250 g wołowiny.", true)
    @Test fun substitutedLiquid() = checkStep("liquid", "Stir in 200 ml milk.", "Dodaj 200 ml wody.", true)
}
