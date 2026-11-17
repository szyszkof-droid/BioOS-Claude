package com.bioos.data.products

import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Ekran Produkty: trafienia z polskiej bazy społeczności widoczne w wynikach wyszukiwania + „Dodaj do moich produktów”. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProductsViewModelCommunityTest {
    private class Store : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    @Before fun setUp() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private val real: List<CommunityProduct> by lazy {
        val out = mutableListOf<CommunityProduct>()
        checkNotNull(javaClass.getResourceAsStream("/offpl/real_pl.tsv")).bufferedReader().use { OffPlParser.parse(it.lineSequence(), { p -> out += p }) }
        out
    }
    private val comm = object : CommunityStore {
        override suspend fun count() = real.size
        override suspend fun importedAtMs(): Long? = null
        override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> =
            real.filter { p -> val t = p.indexTerms().split(' '); queryTerms.all { q -> t.any { it.startsWith(q) } } }.take(limit)
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
    }

    private fun vm(store: Store = Store()): Pair<ProductsViewModel, Store> {
        val svc = CommunityImportService(comm, CoroutineScope(Job() + Dispatchers.Unconfined), { null })
        return ProductsViewModel(ProductRepository(store, { Result.failure(IllegalStateException()) }), community = svc) to store
    }

    @Test fun `po imporcie wyszukiwanie pokazuje trafienia z bazy PL`() = runTest {
        val (v, _) = vm(); advanceUntilIdle()
        v.setQuery("serek wiejski piątnica"); advanceUntilIdle()
        val hits = v.state.value.communityHits
        assertTrue(hits.toString(), hits.isNotEmpty() && hits.all { it.brand.orEmpty().contains("Piątnica", true) })
        v.setQuery("deco moreno"); advanceUntilIdle()
        assertTrue(v.state.value.communityHits.any { (it.brand ?: "").replace(" ", "").contains("Deco", true) })
    }

    @Test fun `za krotkie zapytanie i brak trafien - pusta lista`() = runTest {
        val (v, _) = vm(); advanceUntilIdle()
        v.setQuery("a"); advanceUntilIdle(); assertTrue(v.state.value.communityHits.isEmpty())
        v.setQuery("qwertyuiop zxcv"); advanceUntilIdle(); assertTrue(v.state.value.communityHits.isEmpty())
    }

    @Test fun `Dodaj do moich produktow - zapis jako OFF do potwierdzenia, drugi raz ten sam kod nie dubluje`() = runTest {
        val (v, store) = vm(); advanceUntilIdle()
        v.setQuery("serek wiejski piątnica"); advanceUntilIdle()
        val p = v.state.value.communityHits.first()
        v.addCommunity(p); advanceUntilIdle()
        val saved = store.rows.values.single()
        assertEquals("OFF", saved.source); assertTrue(!saved.confirmed); assertEquals(p.barcode, saved.barcode)
        assertTrue(v.state.value.message!!.contains("DO POTWIERDZENIA"))
        v.addCommunity(p); advanceUntilIdle()
        assertEquals(1, store.rows.size); assertTrue(v.state.value.message!!.contains("Masz już"))
    }
}
