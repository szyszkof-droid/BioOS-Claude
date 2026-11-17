package com.bioos.data.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductLookupSource
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.SourceOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Odtworzenie błędu z ekranu Produkty (szukane „pia”, „Wyszukiwanie w internecie jest wyłączone”, przycisk nic nie robi).
 * PRZYCZYNA: przycisk „Szukaj w internecie” pytał o zgodę tylko przy przełączniku NIEZDECYDOWANYM (null); przy jawnie WYŁĄCZONYM (false)
 * uruchamiał szukanie, które zwracało „wyłączone” i nic nie pokazywało. Teraz każdy stan inny niż „włączony” kończy się pytaniem o zgodę.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProductsViewModelOnlineTest {
    private class Store : ProductStore {
        private val flow = MutableStateFlow<List<ProductData>>(emptyList())
        override fun observeAll(): Flow<List<ProductData>> = flow
        override suspend fun byBarcode(code: String): ProductData? = null
        override suspend fun get(id: Long): ProductData? = null
        override suspend fun insert(product: ProductData, nowMs: Long) = 1L
        override suspend fun update(product: ProductData, nowMs: Long) {}
        override suspend fun delete(id: Long) {}
    }

    private class Src(var outcome: SourceOutcome) : ProductLookupSource {
        override val id = "t"; override val attribution = "Dane: test"
        val queries = mutableListOf<String>()
        override suspend fun search(query: String, limit: Int): SourceOutcome { queries += query; return outcome }
    }

    private val hit = ProductData(0, "Piątnica serek", "Piątnica", "5900512300108", emptyList(), Nutrients100(98.0, 11.0, 4.0, 3.5), ProductSource.OFF, false)

    @Before fun setUp() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun vm(prefs: MemoryOnlineSearchPrefs, src: Src) =
        ProductsViewModel(ProductRepository(Store(), { Result.failure(IllegalStateException()) }), ProductSearchService(listOf(src), prefs))

    @Test fun `przelacznik WYLACZONY - przycisk pyta o zgode, nic nie wysyla (blad z zrzutu ekranu)`() = runTest {
        val src = Src(SourceOutcome.Hits(listOf(hit)))
        val v = vm(MemoryOnlineSearchPrefs(false), src); advanceUntilIdle()
        v.setQuery("pia"); advanceUntilIdle()
        assertEquals(false, v.state.value.onlineEnabled)
        v.searchOnline(); advanceUntilIdle()
        assertTrue("etap: pytanie o zgodę", v.state.value.askOnline)
        assertTrue(src.queries.isEmpty()); assertNull(v.state.value.online)
    }

    @Test fun `przelacznik niezdecydowany - pytanie o zgode, po zgodzie Szukam i wyniki z atrybucja`() = runTest {
        val src = Src(SourceOutcome.Hits(listOf(hit)))
        val v = vm(MemoryOnlineSearchPrefs(null), src); advanceUntilIdle()
        v.setQuery("pia"); advanceUntilIdle()
        v.searchOnline(); advanceUntilIdle()
        assertTrue(v.state.value.askOnline)
        v.answerOnline(true)
        assertFalse(v.state.value.askOnline)
        advanceUntilIdle()
        val o = v.state.value.online as OnlineResult.Hits
        assertEquals(listOf("Piątnica serek"), o.products.map { it.name }); assertTrue(o.attribution.contains("Dane"))
        assertFalse(v.state.value.onlineBusy); assertEquals(listOf("pia"), src.queries)
    }

    @Test fun `odmowa zgody - nic nie wyszlo, kolejne stuniecie znow pyta`() = runTest {
        val src = Src(SourceOutcome.Hits(listOf(hit)))
        val v = vm(MemoryOnlineSearchPrefs(null), src); advanceUntilIdle()
        v.setQuery("pia"); v.searchOnline(); advanceUntilIdle()
        v.answerOnline(false); advanceUntilIdle()
        assertFalse(v.state.value.askOnline); assertNull(v.state.value.online); assertTrue(src.queries.isEmpty())
        v.searchOnline(); advanceUntilIdle()
        assertTrue(v.state.value.askOnline)
    }

    @Test fun `stan Szukam - przycisk zajety w trakcie, potem brak wynikow`() = runTest {
        val src = Src(SourceOutcome.Hits(emptyList()))
        val v = vm(MemoryOnlineSearchPrefs(true), src); advanceUntilIdle()
        v.setQuery("qwertyuiop"); advanceTimeBy(100)           // jeszcze przed 900 ms debounce
        assertTrue(src.queries.isEmpty())
        v.searchOnline()
        advanceUntilIdle()
        assertTrue(v.state.value.online is OnlineResult.NoHits)
        assertFalse(v.state.value.onlineBusy)
    }

    @Test fun `blad sieci i limit zapytan - opisowe komunikaty`() = runTest {
        val src = Src(SourceOutcome.Unavailable("Brak połączenia z Open Food Facts (timeout)."))
        val v = vm(MemoryOnlineSearchPrefs(true), src); advanceUntilIdle()
        v.setQuery("pia"); v.searchOnline(); advanceUntilIdle()
        assertEquals("Brak połączenia z Open Food Facts (timeout).", (v.state.value.online as OnlineResult.Failed).message)
        src.outcome = SourceOutcome.RateLimited(30)
        v.searchOnline(); advanceUntilIdle()
        assertEquals(30, (v.state.value.online as OnlineResult.RateLimited).retryAfterSec)
    }

    @Test fun `po wlaczeniu przelacznika szukanie rusza samo, gdy lokalnie nic nie pasuje`() = runTest {
        val src = Src(SourceOutcome.Hits(listOf(hit)))
        val v = vm(MemoryOnlineSearchPrefs(true), src); advanceUntilIdle()
        v.setQuery("pia"); advanceTimeBy(1_000); advanceUntilIdle()
        assertEquals(listOf("pia"), src.queries)
        assertTrue(v.state.value.online is OnlineResult.Hits)
    }

    @Test fun `wyscig - przelacznik wylaczony w trakcie szukania daje pytanie, a nie pustke`() = runTest {
        val prefs = MemoryOnlineSearchPrefs(true)
        val src = Src(SourceOutcome.Hits(listOf(hit)))
        val v = vm(prefs, src); advanceUntilIdle()
        v.setQuery("pia"); advanceUntilIdle()
        prefs.set(false); advanceUntilIdle()
        v.searchOnline(); advanceUntilIdle()
        assertTrue(v.state.value.askOnline)
    }
}
