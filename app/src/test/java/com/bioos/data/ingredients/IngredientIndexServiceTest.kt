package com.bioos.data.ingredients

import com.bioos.domain.ingredients.IngredientDict
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Cache indeksu rozpoznawania: trafienie daje te same decyzje co pełne budowanie; zmiana wersji i uszkodzenie pliku = bezpieczna przebudowa. */
class IngredientIndexServiceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val products: List<ProductData> by lazy { UsdaTestData.catalog().take(1500) }
    private val groups: Map<String, List<Long>> by lazy { UsdaTestData.chooseGroups() }
    private val phrases = listOf("mąki pszennej", "masła", "ząbki czosnku", "jajko", "budyń", "kurczak", "eggs", "olive oil", "cebula", "pomidory z puszki", "średnie jajko")

    private fun service(file: File, version: String) = IngredientIndexService(file, { version }, { morph }, { IndexInputs(products, groups) })

    @Test fun `pierwsze budowanie zapisuje cache, drugie go uzywa i daje te same decyzje`() = runBlocking {
        val f = File(tmp.root, "cache.tsv")
        val s1 = service(f, "v1"); val st1 = s1.ensureBuilt()
        assertFalse(st1.fromCache); assertTrue(f.exists() && f.length() > 0)
        val s2 = service(f, "v1"); val st2 = s2.ensureBuilt()
        assertTrue("drugi start z cache", st2.fromCache)
        val full = IngredientRecognizer(morph).index(products, groups); val cached = s2.await()
        for (p in phrases) assertEquals("fraza '$p'", describe(full.decide(p)), describe(cached.decide(p)))
    }

    @Test fun `zmiana wersji unieważnia cache`() = runBlocking {
        val f = File(tmp.root, "cache.tsv")
        service(f, "v1").ensureBuilt()
        assertFalse(service(f, "v2").ensureBuilt().fromCache)
        assertTrue(service(f, "v2").ensureBuilt().fromCache)
    }

    @Test fun `uszkodzony cache jest ignorowany i naprawiany`() = runBlocking {
        val f = File(tmp.root, "cache.tsv")
        service(f, "v1").ensureBuilt()
        f.writeText("V\tv1\nzepsute bez tabulatorow\n")
        assertFalse(service(f, "v1").ensureBuilt().fromCache)
        assertTrue(service(f, "v1").ensureBuilt().fromCache)
    }

    @Test fun `stan przechodzi przez budowanie do gotowosci`() = runBlocking {
        val s = service(File(tmp.root, "c.tsv"), "v1")
        assertEquals(IndexState.Idle, s.state.value)
        s.ensureBuilt(); assertEquals(IndexState.Ready, s.state.value)
    }

    private fun describe(d: com.bioos.domain.ingredients.Decision) = when (d) {
        is com.bioos.domain.ingredients.Decision.Sure -> "S:" + d.product.name
        is com.bioos.domain.ingredients.Decision.Choose -> "C:" + d.options.joinToString { it.name }
        com.bioos.domain.ingredients.Decision.Unknown -> "U"
    }
}
