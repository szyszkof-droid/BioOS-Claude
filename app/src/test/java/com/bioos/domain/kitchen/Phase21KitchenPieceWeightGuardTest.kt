package com.bioos.domain.kitchen

import com.bioos.data.products.AdoptResult
import com.bioos.data.products.OffSource
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.data.products.SaveResult
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase21KitchenPieceWeightGuardTest {

    private val bananaNutrients = Nutrients100(89.0, 1.09, 0.33, 22.84, fiberG = 2.6)

    private fun banana(
        id: Long = 50L,
        name: String = "Banan, surowy",
        pieceWeightG: Double? = null,
        pieceWeightDefault: Boolean = false,
        source: String = ProductSource.USDA
    ) = ProductData(
        id = id,
        name = name,
        brand = null,
        barcode = null,
        aliases = listOf("banan", "banany", "Bananas, raw"),
        nutrients = bananaNutrients,
        source = source,
        confirmed = true,
        pieceWeightG = pieceWeightG,
        pieceWeightDefault = pieceWeightDefault
    )

    private class MemoryStore(initial: List<ProductData> = emptyList()) : ProductStore {
        val rows = LinkedHashMap<Long, ProductData>().apply { initial.forEach { put(it.id, it) } }
        private val flow = MutableStateFlow(rows.values.toList())
        private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L

        override fun observeAll(): Flow<List<ProductData>> = flow
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            val id = nextId++
            rows[id] = product.copy(id = id)
            flow.value = rows.values.toList()
            return id
        }

        override suspend fun update(product: ProductData, nowMs: Long) {
            rows[product.id] = product
            flow.value = rows.values.toList()
        }

        override suspend fun delete(id: Long) {
            rows.remove(id)
            flow.value = rows.values.toList()
        }
    }

    @Test
    fun `dyktowanie 2 banany z uszkodzona waga 2 g nie daje 4 g tylko przyjmuje 240 g`() = runBlocking {
        val parsed = IngredientDictation.parse("2 banany", allowBareNames = true)
        assertEquals(1, parsed.ingredients.size)
        assertEquals(2.0, parsed.ingredients.single().quantity.pieces!!, 0.0)

        val corrupted = banana(id = 50L, pieceWeightG = 2.0, pieceWeightDefault = false, source = ProductSource.OWN)
        val env = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf(corrupted)))
        val call = parsed.ingredients.single().copy(localOnly = true)
        val res = env.executor.execute(call) as ToolResult.Ok

        assertEquals(240.0, env.drafts.draft.ingredients.single().grams, 0.01)
        assertTrue(res.message, res.message.contains("pomyłkę"))
    }

    @Test
    fun `dyktowanie 2 banany bez zapisanej wagi sztuki w trybie lokalnym uzywa zalozenia 120 g zamiast pytac`() = runBlocking {
        val noWeight = banana(id = 51L, pieceWeightG = null, source = ProductSource.USDA)
        val env = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf(noWeight)))
        val res = env.executor.execute(ToolCall.AddIngredient("banany", Quantity(pieces = 2.0), localOnly = true)) as ToolResult.Ok

        assertEquals(240.0, env.drafts.draft.ingredients.single().grams, 0.01)
        assertTrue(res.message, res.message.contains("120 g/szt."))
    }

    @Test
    fun `dyktowanie 2 banany zachowuje poprawna wlasna wage sztuki uzytkownika`() = runBlocking {
        val custom = banana(id = 52L, pieceWeightG = 135.0, pieceWeightDefault = false, source = ProductSource.USDA)
        val env = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf(custom)))
        val res = env.executor.execute(ToolCall.AddIngredient("banany", Quantity(pieces = 2.0), localOnly = true)) as ToolResult.Ok

        assertEquals(270.0, env.drafts.draft.ingredients.single().grams, 0.01)
        assertFalse(res.message, res.message.contains("pomyłkę"))
    }

    @Test
    fun `setPieceWeight odrzuca nierealistyczna wage 2 g dla banana i akceptuje 118 g`() = runBlocking {
        val b = banana(id = 53L, pieceWeightG = null, source = ProductSource.OWN)
        val env = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf(b)))

        val rejected = env.executor.execute(ToolCall.SetPieceWeight("banan", 2.0, productId = 53L))
        assertTrue(rejected is ToolResult.Rejected)
        assertNull(env.catalog.products.first { it.id == 53L }.pieceWeightG)

        val ok = env.executor.execute(ToolCall.SetPieceWeight("banan", 118.0, productId = 53L))
        assertTrue(ok is ToolResult.Ok)
        assertEquals(118.0, env.catalog.products.first { it.id == 53L }.pieceWeightG!!, 0.0)
    }

    @Test
    fun `adoptCatalog uzupelnia brakujaca i naprawia uszkodzona wage 2 g dla istniejacego banana USDA`() = runBlocking {
        val store = MemoryStore(
            listOf(
                banana(id = 10L, name = "Banan, surowy", pieceWeightG = 2.0, pieceWeightDefault = false, source = ProductSource.USDA)
            )
        )
        val repo = ProductRepository(store, OffSource { Result.failure(Exception("offline")) }) { 2000L }
        val catalogBanana = banana(
            id = 0L,
            name = "Bananas, raw",
            pieceWeightG = 118.0,
            pieceWeightDefault = true,
            source = ProductSource.USDA
        ).copy(polishLabel = "Banan, surowy")

        val res = repo.adoptCatalog(catalogBanana) as AdoptResult.Existing
        assertEquals(118.0, res.product.pieceWeightG!!, 0.0)
        assertTrue(res.product.pieceWeightDefault)
        assertEquals(118.0, store.get(10L)!!.pieceWeightG!!, 0.0)
    }

    @Test
    fun `adoptCatalog uzupelnia null pieceWeightG ale zachowuje poprawna wage wlasna`() = runBlocking {
        val staleNull = banana(id = 11L, name = "Banan, surowy", pieceWeightG = null, source = ProductSource.USDA)
        val store1 = MemoryStore(listOf(staleNull))
        val repo1 = ProductRepository(store1, OffSource { Result.failure(Exception("offline")) }) { 2000L }
        val incoming = banana(id = 0L, name = "Bananas, raw", pieceWeightG = 118.0, pieceWeightDefault = true).copy(polishLabel = "Banan, surowy")
        val fixed = repo1.adoptCatalog(incoming) as AdoptResult.Existing
        assertEquals(118.0, fixed.product.pieceWeightG!!, 0.0)

        val validCustom = banana(id = 12L, name = "Banan, surowy", pieceWeightG = 140.0, pieceWeightDefault = false, source = ProductSource.USDA)
        val store2 = MemoryStore(listOf(validCustom))
        val repo2 = ProductRepository(store2, OffSource { Result.failure(Exception("offline")) }) { 2000L }
        val kept = repo2.adoptCatalog(incoming) as AdoptResult.Existing
        assertEquals(140.0, kept.product.pieceWeightG!!, 0.0)
        assertFalse(kept.product.pieceWeightDefault)
    }

    @Test
    fun `ProductRepository setPieceWeight i save odrzucaja 2 g dla banana ale pozwalaja na male produkty jak czosnek lub jajko przepiorkowe`() = runBlocking {
        val store = MemoryStore()
        val repo = ProductRepository(store, OffSource { Result.failure(Exception("offline")) }) { 3000L }

        val badSave = repo.save(banana(id = 0L, name = "Banan", pieceWeightG = 2.0, source = ProductSource.OWN), true)
        assertTrue(badSave is SaveResult.Rejected)

        val savedId = (repo.save(banana(id = 0L, name = "Banan", pieceWeightG = null, source = ProductSource.OWN), true) as SaveResult.Saved).id
        assertTrue(repo.setPieceWeight(savedId, 2.0).isFailure)
        assertTrue(repo.setPieceWeight(savedId, 118.0).isSuccess)

        val garlic = ProductData(0L, "Czosnek", null, null, emptyList(), Nutrients100(149.0, 6.4, 0.5, 33.0), ProductSource.OWN, true, pieceWeightG = 3.0)
        assertTrue(repo.save(garlic, true) is SaveResult.Saved)

        val quailEgg = ProductData(0L, "Jajko przepiórcze", null, null, emptyList(), Nutrients100(158.0, 13.0, 11.0, 0.4), ProductSource.OWN, true, pieceWeightG = 10.0)
        assertTrue(repo.save(quailEgg, true) is SaveResult.Saved)
    }

    @Test
    fun `AmountInput i DietaVoiceMatcher ignoruja uszkodzona wage 2 g na bananie i licza 240 g`() {
        val brokenBanana = banana(id = 60L, pieceWeightG = 2.0, source = ProductSource.OWN)
        assertNotNull(AssumedCulinaryMeasures.implausiblePieceWeightError(brokenBanana, 2.0))

        val amt = AmountInput.parse("2 szt.", brokenBanana) as AmountResult.Ok
        assertEquals(240.0, amt.grams, 0.01)

        val dietaGrams = DietaVoiceMatcher.resolveGramsText("2 banany", "100", brokenBanana, "banan")
        assertEquals("240", dietaGrams)
    }
}
