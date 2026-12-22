package com.bioos.data.kitchen

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.ingredients.ChoiceMemory
import com.bioos.domain.ingredients.ChoiceStore
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.ProductRefs
import com.bioos.domain.ingredients.RememberedChoice
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DietVoicePreviewTest {
    companion object {
        private val recognizer by lazy {
            val morph = File("src/main/assets/lexicon_pl.tsv").inputStream().use { lexicon ->
                File("src/main/assets/words_pl.txt").inputStream().use { PolishMorphology.fromStreams(lexicon, it) }
            }
            IngredientRecognizer(morph)
        }
        private val index by lazy { UsdaTestData.index(recognizer) }
    }

    private class Store : ProductStore, ChoiceStore {
        val rows = linkedMapOf<Long, ProductData>()
        val choices = linkedMapOf<String, RememberedChoice>()
        var writes = 0
        override fun observeAll() = flowOf(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            writes++
            val id = rows.size + 1L
            rows[id] = product.copy(id = id)
            return id
        }
        override suspend fun update(product: ProductData, nowMs: Long) { writes++; rows[product.id] = product }
        override suspend fun delete(id: Long) { writes++; rows.remove(id) }
        override fun all() = choices.values.toList()
        override fun put(choice: RememberedChoice) { writes++; choices[choice.phraseKey] = choice }
        override fun remove(phraseKey: String) { writes++; choices.remove(phraseKey) }
        override fun clear() { writes++; choices.clear() }
    }

    private class Fixture {
        val store = Store()
        val memory = ChoiceMemory(store) { recognizer.phraseKey(it) }
        private val repository = ProductRepository(store, { error("network") }) { 1L }
        private val writer = RoomProductCatalog(store, repository)
        val matcher = StrictIngredientMatcher({ index }, memory, { writer.adopt(it) },
            { src, name -> store.findByNameSource(name, src) }, { emptyList() })
        val catalog = RoomProductCatalog(store, repository, shared = matcher, usage = { emptyMap() })
        suspend fun preview(text: String) = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), catalog).single()
    }

    @Test fun noWritesAndNoDependenceOnEarlierPreviews() = runBlocking {
        val baseline = Fixture().preview("250 g kurczaka")
        assertTrue(baseline.toString(), baseline.localCandidates.isNotEmpty())
        for (history in listOf(listOf("2 jajka"), listOf("banan"), listOf("banan", "2 jajka"),
            listOf("2 jajka", "banan", "2 jajka"), listOf("szklanka mleka 2%", "2 jajka"))) {
            val f = Fixture()
            history.forEach { f.preview(it) }
            val after = f.preview("250 g kurczaka")
            assertEquals(history.toString(), baseline, after)
            assertEquals(history.toString(), 0, f.store.writes)
            assertTrue(f.store.rows.isEmpty())
        }
    }

    @Test fun specificMilkDoesNotChangeGenericMilk() = runBlocking {
        val f = Fixture()
        val before = f.preview("szklanka mleka")
        assertNull(before.product)
        assertEquals(3, before.localCandidates.size)
        f.preview("200 ml mleka 2%")
        assertEquals(before, f.preview("szklanka mleka"))
        assertEquals(0, f.store.writes)
    }

    @Test fun cachedVariantsDoNotReplaceAnExplicitMilkPreference() = runBlocking {
        val variants = Fixture().preview("szklanka mleka").localCandidates
        val light = variants.single { "1,5%" in it.name }
        val medium = variants.single { "2%" in it.name && "3,2%" !in it.name }
        for (cached in listOf(emptyList(), listOf(medium), variants)) {
            val f = Fixture()
            cached.forEachIndexed { i, p -> f.store.rows[i + 1L] = p.copy(id = i + 1L) }
            val snapshot = f.store.rows.toMap()
            val plain = f.preview("szklanka mleka")
            assertNull(plain.product)
            assertEquals(variants, plain.localCandidates)
            assertEquals(0, f.store.writes)

            assertTrue(f.memory.remember("mleko", ProductRefs.of(light), light.name, explicit = true))
            val preferences = f.store.all()
            f.store.writes = 0
            assertEquals(light, f.preview("szklanka mleka").product)
            val specific = f.preview("200 ml mleka 3,2%")
            val best = specific.product ?: specific.localCandidates.first()
            assertTrue(best.name, "3,2%" in best.name)
            assertEquals(0, f.store.writes)
            assertEquals(snapshot, f.store.rows)
            assertEquals(preferences, f.store.all())
        }
    }

    @Test fun rememberedChoiceIsReadOnlyAndTemporaryIdIsNotARoomId() = runBlocking {
        val f = Fixture()
        val banana = (index.decide("banan") as com.bioos.domain.ingredients.Decision.Sure).product
        f.memory.remember("banan", ProductRefs.of(banana), banana.name, explicit = true)
        val choices = f.store.all()
        f.store.writes = 0
        val row = f.preview("banan")
        assertEquals(0, f.store.writes)
        assertEquals(0L, row.product?.id)
        assertEquals(choices, f.store.all())
    }

    @Test fun previewDoesNotRefreshExistingReferenceRow() = runBlocking {
        val f = Fixture()
        val egg = (index.decide("jajka") as com.bioos.domain.ingredients.Decision.Sure).product
        val stored = egg.copy(id = 1L, pieceWeightG = null, aliases = emptyList(), polishLabel = null)
        f.store.rows[1L] = stored
        f.preview("2 jajka")
        assertEquals(0, f.store.writes)
        assertEquals(stored, f.store.rows[1L])
    }

    @Test fun explicitAdoptionPersistsOnceAndKitchenStillResolvesToSavedProduct() = runBlocking {
        val f = Fixture()
        val row = f.preview("2 jajka")
        assertEquals(0L, row.product?.id)
        assertEquals(0, f.store.writes)
        val persisted = checkNotNull(f.catalog.adopt(row.product!!))
        assertTrue(persisted.id > 0L)
        val kitchen = f.catalog.resolveShared("jajka") as SharedResolution.Sure
        assertEquals(persisted.id, kitchen.product.id)
        assertEquals(1, f.store.rows.size)
    }
}
