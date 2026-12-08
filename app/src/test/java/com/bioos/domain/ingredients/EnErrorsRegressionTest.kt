package com.bioos.domain.ingredients

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regresja dwóch prawdziwych błędów z pomiaru EN przez tłumaczenie AI (2026-11-25): ocet jabłkowy → ocet destylowany oraz płatki czerwonej papryki → papryka słodka surowa. */
class EnErrorsRegressionTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val idx by lazy { val dict = UsdaTestData.dict; IngredientRecognizer(morph).index(UsdaTestData.catalog(), IngredientDict.chooseGroups(dict), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), UsdaTestData.typical) }
    private fun sureId(p: String): Long? = (idx.decide(p) as? Decision.Sure)?.product?.id

    @Test fun `ocet jablkowy to ocet jablkowy a nie destylowany`() {
        for (p in listOf("ocet jabłkowy", "apple cider vinegar", "cider vinegar")) assertEquals("'$p'", 173469L, sureId(p))
    }

    @Test fun `ocet z czerwonego wina to ocet z czerwonego wina`() { assertEquals(172240L, sureId("red wine vinegar")) }

    @Test fun `zwykly ocet nadal destylowany`() { assertEquals(172237L, sureId("ocet")) }

    // UWAGA: samo „crushed red pepper” (EN, bez polskiej nazwy) nadal trafia w paprykę słodką — „crushed” jest przymiotnikiem przygotowania (klasa reguł) i znika; w imporcie nazwę PL daje tłumaczenie.
    @Test fun `platki czerwonej papryki to ostra papryka mielona nie swieza slodka`() {
        for (p in listOf("płatki czerwonej papryki", "red pepper flakes")) {
            val d = idx.decide(p)
            assertTrue("'$p' → $d", d is Decision.Sure && d.product.id == 170932L)
        }
    }
}
