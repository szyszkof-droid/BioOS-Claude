package com.bioos.audit

import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.TranslationGuard
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.profile.validProfile
import org.junit.Assert.*
import org.junit.Test

class ImportAndTargetRegressionTest {
    private fun warnings(source: String, adapted: String) = TranslationGuard.check(listOf(source), listOf(adapted))
    private fun changed(source: String, adapted: String) = assertTrue(source, warnings(source, adapted).isNotEmpty())
    private fun same(source: String, adapted: String) = assertEquals(source, emptyList<String>(), warnings(source, adapted))

    @Test fun smallLiquidChange() = changed("Stir in 120 ml water.", "Wymieszaj ze 125 ml wody.")
    @Test fun lostTemperatureUnit() = changed("Heat to 110°C.", "Nagrzej do 110.")
    @Test fun lostLiquidUnit() = changed("Stir in 135 ml stock.", "Dodaj 135 bulionu.")
    @Test fun noSilentDriftInLowWeight() = changed("Season with 2 g pepper.", "Dopraw 3 g pieprzu.")
    @Test fun temperatureShift() = changed("Bake at 185°C.", "Piecz w 182°C.")
    @Test fun lostMeasureSecondOccurrence() = changed("Add 15 g sugar and 15 g salt.", "Dodaj 15 g cukru i 15 soli.")
    @Test fun omitWholeStep() = assertTrue(TranslationGuard.check(listOf("Preheat.", "Mix."), listOf("Zmieszaj.")).isNotEmpty())
    @Test fun alternateWritingOfSameAmount() = same("Add 13.5 g yeast.", "Dodaj 13,5 g drożdży.")
    @Test fun properStepNumbers() = same("Step 3: stir in 25 g butter.", "Krok 3: dodaj 25 g masła.")
    @Test fun celsiusAndTime() = same("Bake for 35 min at 175°C.", "Piecz w 175°C przez 35 min.")
    @Test fun correctWeightConversion() = same("Fold in 1 lb of flour.", "Dodaj 454 g mąki.")
    @Test fun wrongMetricConversion() = changed("Fold in 1 lb of flour.", "Dodaj 120 g mąki.")
    @Test fun equivalentTemperature() = same("Preheat to 350°F.", "Rozgrzej do 175°C.")
    @Test fun sameUnitSourceCrossCheck() =
        assertTrue(TranslationGuard.checkAgainstSource(listOf("Dodaj 9 g soli."), "Add 8 g salt.").isNotEmpty())
    @Test fun sourceCannotValidateOmittedMassUnit() =
        assertTrue(TranslationGuard.checkAgainstSource(listOf("Dodaj 83 migdałów."), "Add 83 g almonds.").isNotEmpty())

    private fun parts(first: String, second: String) =
        (RecipeParser.parse("""{"nazwa":"Bułeczki","skladniki":[{"nazwa":"masło","tekst":"15 g masła"$first},{"nazwa":"masło","tekst":"5 g masła"$second}],"kroki":["Uformuj."]}""") as RecipeParse.Ok)
            .recipe.ingredients.map { it.role to it.grams }
    @Test fun optionalSections() =
        assertEquals(listOf(null to 15.0, "Nadzienie" to 5.0), parts("", ""","sekcja":"Nadzienie""""))
    @Test fun emptyRolesAreUnknown() =
        assertEquals(listOf(null to 15.0, null to 5.0), parts(""","sekcja":"   """", ""","sekcja":null"""))
    @Test fun sameFoodInTwoParts() =
        assertEquals(listOf("Masa" to 15.0, "Polewa" to 5.0), parts(""","sekcja":"Masa"""", ""","sekcja":"Polewa""""))

    private val p = validProfile()
    @Test fun largePositiveWithWalking() =
        assertEquals(DailyTargets.CEILING_KCAL, DailyTargets.targetKcal(p, 13000, Int.MAX_VALUE - 250))
    @Test fun positiveOneBelowMax() =
        assertEquals(DailyTargets.CEILING_KCAL, DailyTargets.targetKcal(p, 120, Int.MAX_VALUE - 1))
    @Test fun minAdjustmentKeepsFloor() =
        assertEquals(DailyTargets.floorKcal(p), DailyTargets.targetKcal(p, 8200, Int.MIN_VALUE))
    @Test fun ordinaryAdjustment() =
        assertEquals(DailyTargets.targetKcal(p, 3000, 0) + 35, DailyTargets.targetKcal(p, 3000, 35))
}
