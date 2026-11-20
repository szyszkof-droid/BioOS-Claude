package com.bioos.data.products

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** „Przelicz na 100 g” w edytorze produktu w porcjach: tylko PODGLĄD pól formularza; zapis dopiero po „Zapisz” (z potwierdzeniem), „Cofnij podgląd” przywraca wartości na porcję. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConversionPreviewTest {
    private class Store : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L; var writes = 0
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { writes++; val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { writes++; rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    @Before fun setUp() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun fixture(): Triple<ProductsViewModel, Store, Long> {
        val store = Store()
        val id = 1L
        store.rows[id] = ProductData(id, "suple", "Animal flex", null, emptyList(), Nutrients100(9.0, 0.0, 1.0, 0.0), ProductSource.LABEL, confirmed = true, portionBased = true, portionLabel = "1 packet")
        store.next = 2L
        val vm = ProductsViewModel(ProductRepository(store, { Result.failure(IllegalStateException()) }))
        return Triple(vm, store, id)
    }

    @Test fun `przeliczenie pokazuje podglad w polach i niczego nie zapisuje`() = runTest {
        val (vm, store, id) = fixture(); advanceUntilIdle()
        vm.editById(id); advanceUntilIdle()
        vm.updateForm(vm.state.value.editor!!.form.copy(portionWeight = "20"))
        vm.convertToPer100(); advanceUntilIdle()
        val ed = vm.state.value.editor!!
        assertNotNull(ed.preview)
        assertEquals("45", ed.form.kcal)                // 9 kcal / 20 g × 100 g
        assertFalse("po podglądzie pola są na 100 g", ed.form.portionBased)
        assertEquals("nic nie zapisano", 0, store.writes)
        assertTrue("produkt w bazie nadal liczony w porcjach", store.rows[id]!!.portionBased)
    }

    @Test fun `zapis przeliczenia wymaga potwierdzenia i dopiero wtedy zmienia baze`() = runTest {
        val (vm, store, id) = fixture(); advanceUntilIdle()
        vm.editById(id); advanceUntilIdle()
        vm.updateForm(vm.state.value.editor!!.form.copy(portionWeight = "20"))
        vm.convertToPer100(); advanceUntilIdle()
        vm.save(); advanceUntilIdle()
        assertTrue("bez potwierdzenia błąd", vm.state.value.editor!!.errors.isNotEmpty()); assertEquals(0, store.writes)
        vm.setConfirmed(true); vm.save(); advanceUntilIdle()
        assertNull(vm.state.value.editor)
        assertFalse(store.rows[id]!!.portionBased); assertEquals(45.0, store.rows[id]!!.nutrients.kcal, 1e-6)
    }

    @Test fun `cofniecie podgladu przywraca wartosci na porcje, brak wagi to blad`() = runTest {
        val (vm, store, id) = fixture(); advanceUntilIdle()
        vm.editById(id); advanceUntilIdle()
        vm.convertToPer100(); advanceUntilIdle()                                   // bez wagi porcji
        assertTrue(vm.state.value.editor!!.errors.isNotEmpty()); assertNull(vm.state.value.editor!!.preview)
        vm.updateForm(vm.state.value.editor!!.form.copy(portionWeight = "20"))
        vm.convertToPer100(); advanceUntilIdle()
        vm.cancelConversionPreview()
        val ed = vm.state.value.editor!!
        assertNull(ed.preview); assertTrue(ed.form.portionBased); assertEquals("9", ed.form.kcal); assertEquals(0, store.writes)
    }
}
