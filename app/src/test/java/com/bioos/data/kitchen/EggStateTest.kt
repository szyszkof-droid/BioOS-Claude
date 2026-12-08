package com.bioos.data.kitchen

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.products.CookState
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.Qualifiers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Błąd z testu na telefonie (przypadek 32): „2 jajka na twardo” dało SUROWE jajko. Stan z frazy jest twardym warunkiem: fraza ze stanem przetworzonym
 * nigdy nie daje produktu surowego/bez stanu jako „pewnego” (wynik: produkt z pasującym stanem, „do wyboru” albo „nieznane”). Zestaw stanów/form dla jajek PL i EN.
 */
class EggStateTest {
    private val morph by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val index by lazy { UsdaTestData.index(IngredientRecognizer(morph)) }
    private val matcher by lazy { StrictIngredientMatcher(index = { index }, memory = null, adopt = { it.copy(id = 99) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() }) }
    private fun res(p: String) = runBlocking { matcher.resolve(p) }

    private val cookedPhrases = listOf(
        "jajka na twardo", "jajko na twardo", "jajka na miękko", "jajko w koszulce", "jajka sadzone", "jajecznica", "jajka usmażone", "jajka smażone", "jajka ugotowane",
        "jajka gotowane", "jajka pieczone", "jajko smażone", "hard boiled eggs", "soft boiled egg", "poached eggs", "fried eggs", "scrambled eggs", "boiled eggs", "baked eggs", "omlet"
    )

    @Test fun `fraza ze stanem przetworzonym nigdy nie daje surowego jajka jako pewnego`() {
        for (p in cookedPhrases) {
            val r = res(p)
            if (r is SharedResolution.Sure) {
                val st = Qualifiers.stateOf(r.product)
                val cookedByName = Regex("(?i)poached|soft-boiled|boiled|scrambled|omelet|fried").containsMatchIn(r.product.name)   // stopnie ugotowania spoza CookState (w koszulce, na miękko)
                assertFalse("«$p» → pewne SUROWE/bez stanu: ${r.product.name}", !cookedByName && (st == null || st == CookState.RAW))
            }
            if (r is SharedResolution.Choose) assertTrue("«$p» → wybór bez żadnego produktu o stanie", r.options.isNotEmpty())
        }
    }

    @Test fun `pieczone jajko - stan pieczony nie daje surowego jajka jako pewnego (czat, import, mowa korzystaja z tego samego rozstrzygacza)`() {
        for (p in listOf("pieczone jajko", "jajko pieczone", "jajka pieczone", "pieczone jajka", "baked egg")) {
            val r = res(p)
            if (r is SharedResolution.Sure) {
                val st = Qualifiers.stateOf(r.product)
                assertTrue("«$p» → pewne bez stanu pieczonego: ${r.product.name}", st == CookState.BAKED || r.product.name.contains("baked", true))
            }
        }
        // fraza z ilością: nazwa po wycięciu ilości zachowuje stan
        for (p in listOf("2 jajka pieczone", "1 pieczone jajko")) assertTrue(p, com.bioos.domain.kitchen.ProductPhrase.split(p).name.contains("piecz", true))
    }

    @Test fun `na twardo, na miekko, w koszulce - konkretne gotowane jajko`() {
        assertTrue((res("jajka na twardo") as SharedResolution.Sure).product.name.contains("hard-boiled", true))
        assertTrue((res("jajko na twardo") as SharedResolution.Sure).product.name.contains("hard-boiled", true))
        assertTrue((res("jajka na miękko") as SharedResolution.Sure).product.name.contains("soft-boiled", true))
        assertTrue((res("jajko w koszulce") as SharedResolution.Sure).product.name.contains("poached", true))
        assertTrue((res("poached eggs") as SharedResolution.Sure).product.name.contains("poached", true))
        assertTrue((res("hard boiled eggs") as SharedResolution.Sure).product.name.contains("hard-boiled", true))
        assertTrue((res("jajka ugotowane") as SharedResolution.Sure).product.name.contains("hard-boiled", true))
    }

    @Test fun `bez stanu i jawnie surowe - surowe jajko`() {
        for (p in listOf("jajka", "jajka surowe", "jajko surowe")) assertTrue("«$p»", (res(p) as SharedResolution.Sure).product.name.contains("raw", true))
    }

    @Test fun `smazone i jajecznica - wybor wariantow z odpowiednim stanem`() {
        for (p in listOf("jajka sadzone", "jajecznica", "jajko smażone")) {
            val r = res(p)
            assertTrue("«$p» → $r", r is SharedResolution.Choose && r.options.any { Qualifiers.stateOf(it).let { s -> s == CookState.FRIED || it.name.contains("scrambled", true) } })
        }
    }

    @Test fun `rozpoznawanie stanu z polskimi znakami - ogonki`() {
        assertEquals(CookState.HARD_BOILED, Qualifiers.stateIn("jajka na twardo"))
        assertEquals(CookState.FRIED, Qualifiers.stateIn("usmażone")); assertEquals(CookState.COOKED, Qualifiers.stateIn("ugotowane")); assertEquals(CookState.COOKED, Qualifiers.stateIn("gotowane"))
        assertEquals(CookState.BAKED, Qualifiers.stateIn("pieczone")); assertEquals(CookState.RAW, Qualifiers.stateIn("surowe")); assertEquals(CookState.FRIED, Qualifiers.stateIn("jajko sadzone"))
    }
}
