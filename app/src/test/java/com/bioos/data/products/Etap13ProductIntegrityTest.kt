package com.bioos.data.products

import com.bioos.data.micro.*
import com.bioos.domain.micro.ProductsFile
import com.bioos.domain.products.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.*
import org.junit.Test

/**
 * SON-035, 036, 043. Dane syntetyczne. Używa rzeczywistych usług z pamięciowym magazynem.
 * Zestaw rozwija przypadki EditLoses, Reimport, RoundTrip i FillRace z materiałów Sonnet.
 */
class Etap13ProductIntegrityTest {
    private class Store : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        private var next = 1L
        override fun observeAll() = flowOf(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long {
            val id = next++
            rows[id] = product.copy(id = id)
            return id
        }
        override suspend fun update(product: ProductData, nowMs: Long) {
            check(product.id in rows)
            rows[product.id] = product
        }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val store = Store()
    private val repo = ProductRepository(store, OffSource { error("Sieć wyłączona") })
    private val flour = ProductData(name = "Mąka orkiszowa", nutrients = Nutrients100(340.0, 13.0, 2.5, 72.0),
        source = ProductSource.USDA, cupG = 121.5, tbspG = 7.6, tspG = 2.53, densityGPerMl = 0.514)
    private fun measures(p: ProductData) = listOf(p.cupG, p.tbspG, p.tspG, p.densityGPerMl)

    private suspend fun editAlias(product: ProductData): ProductData {
        val id = store.insert(product, 1)
        val form = ProductForm.from(store.rows.getValue(id)).copy(aliases = "kontrola QA")
        val edited = (form.build() as FormResult.Ok).product
        assertTrue(repo.save(edited, true) is SaveResult.Saved)
        return store.rows.getValue(id).also { assertTrue("kontrola QA" in it.aliases) }
    }

    @Test fun changingAliasPreservesMeasures() = runBlocking {
        assertEquals(measures(flour), measures(editAlias(flour)))
    }

    @Test fun manualAliasDoesNotMakeAnEstimateManual() = runBlocking {
        val snack = ProductData(name = "Bułka wieloziarnista", nutrients = Nutrients100(247.0, 8.0, 3.0, 47.0),
            source = ProductSource.OWN, pieceWeightG = 72.0, pieceWeightAi = true)
        val edited = editAlias(snack)
        assertEquals(72.0, checkNotNull(edited.pieceWeightG), 0.001)
        assertTrue(edited.pieceWeightAi)
    }

    @Test fun exportPreservesMeasuresAndMissingData() {
        val plain = flour.copy(name = "Druga mąka", cupG = null, tbspG = null, tspG = null, densityGPerMl = null)
        val data = ProductsFile.encode(listOf(plain, flour), 37, 115)
        val result = ProductsFile.decode(data) as ProductsFile.Decoded.Ok
        assertEquals(2, result.products.size)
        listOf(plain, flour).forEach { p ->
            assertEquals(measures(p), measures(result.products.single { it.name == p.name }))
        }
    }

    private fun milkSource() = FdcSource {
        val csv = object : FdcFiles {
            override fun foodLines() = sequenceOf("fdc_id,description",
                "1,\"Milk, reduced fat, fluid, 2% milkfat, with added vitamin A and vitamin D\"")
            override fun nutrientLines() = sequenceOf("fdc_id,nutrient_id,amount",
                "1,1008,50", "1,1003,3.3", "1,1004,2.0", "1,1005,4.8")
            override fun close() {}
        }
        Result.success(csv)
    }

    @Test fun secondUsdaImportKeepsUserChanges() = runBlocking {
        val importer = StarterImportService(store, milkSource())
        assertTrue(importer.import() is ImportResult.Done)
        val original = store.rows.values.single()
        val form = ProductForm.from(original).copy(kcal = "47", protein = "3,4",
            barcode = "5900512300344", aliases = "mleko testowe")
        assertTrue(repo.save((form.build() as FormResult.Ok).product, true) is SaveResult.Saved)
        val edited = store.rows.getValue(original.id)
        assertEquals(47.0, edited.nutrients.kcal, 0.001)
        assertTrue(importer.import() is ImportResult.Done)
        val after = store.rows.getValue(original.id)
        assertEquals(47.0, after.nutrients.kcal, 0.001)
        assertEquals(3.4, after.nutrients.proteinG, 0.001)
        assertEquals("5900512300344", after.barcode)
        assertTrue("mleko testowe" in after.aliases)
    }

    private class Log : MicroLogStore {
        private val rows = mutableMapOf<String, MicroFillLogEntry>()
        override suspend fun get(key: String) = rows[key]
        override suspend fun put(entry: MicroFillLogEntry) { rows[entry.key] = entry }
        override suspend fun aiQueriesSince(sinceMs: Long) = 0
    }

    // Zegar ogranicza czas zakleszczenia. Kolejność odpowiedzi ustalają dwie bariery, bez Thread.sleep.
    private fun delayedResponse(withEdit: Boolean) = runBlocking {
        withTimeout(10_000L) {
            val p = ProductData(name = "Kiełbasa domowa", barcode = "5900512300344",
                nutrients = Nutrients100(300.0, 16.0, 25.0, 1.0), source = ProductSource.OWN)
            val id = store.insert(p, 0L)
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val source = OffJsonSource { code ->
                assertEquals(p.barcode, code)
                started.complete(Unit)
                finish.await()
                Result.success("""{"product":{"nutriments":{"magnesium_100g":0.025}}}""")
            }
            val service = MicroFillService(store, Log(), off = source, onlineAllowed = { true })
            val task = async { service.fill(id) }
            started.await()
            if (withEdit) {
                repo.setPieceWeight(id, 90.0).getOrThrow()
                assertEquals(90.0, checkNotNull(store.rows.getValue(id).pieceWeightG), 0.0001)
            }
            finish.complete(Unit)
            assertTrue(task.await() is FillOutcome.Done)
            val result = store.rows.getValue(id)
            assertEquals(25.0, checkNotNull(result.nutrients.magnesiumMg), 0.0001)
            if (withEdit) assertEquals(90.0, checkNotNull(result.pieceWeightG), 0.0001)
            else assertNull(result.pieceWeightG)
        }
    }

    @Test fun normalResponseStillAppliesMicros() = delayedResponse(false)
    @Test fun delayedResponseCannotResetPieceWeight() = delayedResponse(true)
}
