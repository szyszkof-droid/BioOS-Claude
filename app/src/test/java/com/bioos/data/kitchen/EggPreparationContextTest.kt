package com.bioos.data.kitchen

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.ingredients.Decision
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.SharedResolution
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EggPreparationContextTest {
    private companion object {
        val index by lazy {
            val assets = File("src/main/assets")
            val morph = assets.resolve("lexicon_pl.tsv").inputStream().use { lexicon ->
                assets.resolve("words_pl.txt").inputStream().use { words ->
                    PolishMorphology.fromStreams(lexicon, words)
                }
            }
            UsdaTestData.index(IngredientRecognizer(morph))
        }
    }

    private val matcher = StrictIngredientMatcher(
        index = { index }, memory = null, adopt = { it.copy(id = 99) },
        savedLookup = { _, _ -> null }, exclusions = { emptyList() }
    )

    private fun preserve(vararg phrases: String) {
        for (phrase in phrases) assertEquals(phrase, phrase, IngredientRecognizer.Doneness.rewrite(phrase))
    }

    @Test fun brokenSeparatorCannotTransferThePreviousQuantityToAnEgg() {
        val phrase = "awokado iii jajka na miękko"
        assertFalse(phrase, index.decide(phrase) is Decision.Sure)
    }

    @Test fun sharedResolutionAlsoKeepsIncompletePhrasesUnresolved() = runBlocking {
        for (p in listOf("awokado iii jajka na miękko", "chleb oraz jajko na twardo", "jajko w koszulce z łososiem")) {
            assertFalse(p, matcher.resolve(p) is SharedResolution.Sure)
        }
    }

    @Test fun preparationCannotEraseOtherIngredients() {
        preserve("szparagi z jajkiem w koszulce", "jajka na miękko z tuńczykiem", "surowe jabłko z jajkiem")
    }

    @Test fun negationBrandAndSpeciesSurvive() {
        preserve("bez jajek na twardo", "jajka Farmix na miękko", "surowe jajka przepiórcze")
    }

    @Test fun neitherAnEggDishNorAnEggPartIsAWholeEgg() {
        preserve("jajecznica na miękko", "białko jajka na twardo", "żółtko surowego jajka")
    }

    @Test fun conflictingPreparationOrTwoItemsCannotCollapseToOne() {
        preserve("jajko na twardo lub na miękko", "jajko surowe i jajko w koszulce", "surowe jajka na twardo")
    }

    @Test fun ordinaryFormsStillGetTheirSpecificPreparation() {
        for ((phrase, key) in listOf(
            "jajek na miekko" to "soft boiled egg", "JAJKO NA TWARDO" to "hard boiled egg",
            "ugotowane jajka kurze na twardo" to "hard boiled egg", "jajku w koszulce" to "poached egg",
            "surowe jaja" to "jajka", "2 jajka na miękko" to "soft boiled egg"
        )) assertEquals(phrase, key, IngredientRecognizer.Doneness.rewrite(phrase))
    }

    @Test fun singleEggReachesTheCookedCatalogEntry() = runBlocking {
        val choice = matcher.resolve("jajka na miękko")
        assertTrue(choice is SharedResolution.Sure && choice.product.name.contains("soft-boiled", true))
    }
}
