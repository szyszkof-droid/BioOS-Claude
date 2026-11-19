package com.bioos.data.products

import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroSource
import com.bioos.domain.products.FormResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.PortionConversion
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductForm
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edycja i zapis produktu liczonego w porcjach (suplement „1 saszetka (8 tabletek)”): wartości NA PORCJĘ, bez wagi porcji i bez wymogu „na 100 g”; przeliczenie na 100 g tylko z wagą porcji. */
class PortionEditTest {
    private class Store(initial: List<ProductData> = emptyList()) : ProductStore {
        val rows = initial.associateBy { it.id }.toMutableMap()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = (rows.keys.maxOrNull() ?: 0L) + 1; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val supplement = ProductData(
        id = 1, name = "Animal Flex", nutrients = Nutrients100(9.0, 0.0, 1.0, 0.0, zincMg = 9.0, seleniumMcg = 70.0), source = ProductSource.LABEL_PHOTO, portionBased = true, portionLabel = "1 saszetka (8 tabletek)",
        micro = mapOf(Micro.VITAMIN_C to MicroEntry(100.0, MicroSource.LABEL_PHOTO, MicroConfidence.HIGH), Micro.VITAMIN_E to MicroEntry(45.0, MicroSource.LABEL_PHOTO, MicroConfidence.HIGH))
    )
    private fun repo(store: Store) = ProductRepository(store, object : OffSource { override suspend fun fetch(barcode: String) = Result.failure<String>(IllegalStateException("offline")) }) { 1L }
    private fun built(f: ProductForm) = (f.build() as FormResult.Ok).product

    @Test fun `edycja i zapis suplementu bez wagi porcji - wartosci na porcje zostaja, etykieta porcji zostaje`() = runBlocking {
        val store = Store(listOf(supplement))
        val form = ProductForm.from(supplement).copy(kcal = "10")                    // zmiana kalorii NA PORCJĘ; bez wagi porcji, bez „na 100 g”
        assertEquals("", form.portionWeight)
        val r = repo(store).save(built(form), userConfirmed = true)
        assertTrue(r.toString(), r is SaveResult.Saved)
        val saved = store.rows.getValue(1)
        assertTrue(saved.portionBased); assertEquals("1 saszetka (8 tabletek)", saved.portionLabel); assertEquals(10.0, saved.nutrients.kcal, 0.0); assertNull(saved.pieceWeightG)
        assertEquals("mikro z etykiety zostaja", 100.0, saved.micro.getValue(Micro.VITAMIN_C).value!!, 0.0)
    }

    @Test fun `puste bialko i weglowodany w produkcie porcjowym to zero, a w zwyklym produkcie sa wymagane`() {
        val portion = ProductForm.from(supplement).copy(protein = "", carbs = "")
        assertTrue(portion.build() is FormResult.Ok); assertEquals(0.0, built(portion).nutrients.proteinG, 0.0)
        val plain = ProductForm(name = "Ryż", kcal = "360", fat = "1")
        val errors = (plain.build() as FormResult.Errors).messages
        assertTrue(errors.toString(), errors.any { it.contains("białko na 100 g") } && errors.any { it.contains("węglowodany na 100 g") })
    }

    @Test fun `bez etykiety porcji produkt porcjowy nie powstaje`() {
        val e = ProductForm.from(supplement).copy(portionLabel = "").build() as FormResult.Errors
        assertTrue(e.messages.any { it.contains("etykietę porcji") })
    }

    @Test fun `duza porcja z wieloma gramami weglowodanow zapisuje sie na porcje, a jako produkt na 100 g bylaby odrzucona`() = runBlocking {
        val gainer = supplement.copy(id = 0, name = "Gainer", nutrients = Nutrients100(600.0, 30.0, 8.0, 120.0), portionLabel = "1 miarka (150 g)", micro = emptyMap())
        val store = Store()
        assertTrue(repo(store).save(gainer, true) is SaveResult.Saved)
        val per100 = repo(Store()).save(gainer.copy(portionBased = false, portionLabel = null), true)
        assertTrue(per100 is SaveResult.Rejected)                                        // 120 g węglowodanów na 100 g produktu to błąd
    }

    @Test fun `potwierdzenie brzmi na porcje, a bez niego zapis nie powstaje`() = runBlocking {
        val r = repo(Store(listOf(supplement))).save(supplement, userConfirmed = false) as SaveResult.Rejected
        assertTrue(r.messages.single(), r.messages.single().contains("wartości na porcję"))
        val plain = repo(Store()).save(supplement.copy(id = 0, portionBased = false, portionLabel = null), userConfirmed = false) as SaveResult.Rejected
        assertTrue(plain.messages.single().contains("liczby"))
    }

    @Test fun `przeliczenie na 100 g tylko z waga porcji - bez wagi odrzucone, z waga skaluje kolumny i mikro`() = runBlocking {
        val store = Store(listOf(supplement)); val repo = repo(store)
        assertTrue(repo.convertPortionTo100g(1, null) is SaveResult.Rejected); assertTrue(repo.convertPortionTo100g(1, 0.0) is SaveResult.Rejected)
        assertTrue("produkt bez zmian po odrzuceniu", store.rows.getValue(1).portionBased)
        val ok = repo.convertPortionTo100g(1, 20.0)
        assertTrue(ok.toString(), ok is SaveResult.Saved)
        val p = store.rows.getValue(1)
        assertFalse(p.portionBased); assertNull(p.portionLabel); assertEquals(20.0, p.pieceWeightG!!, 0.0)
        assertEquals(45.0, p.nutrients.kcal, 1e-9); assertEquals(5.0, p.nutrients.fatG, 1e-9); assertEquals(45.0, p.nutrients.zincMg!!, 1e-9); assertEquals(350.0, p.nutrients.seleniumMcg!!, 1e-9)
        assertEquals(500.0, p.micro.getValue(Micro.VITAMIN_C).value!!, 1e-9); assertEquals(225.0, p.micro.getValue(Micro.VITAMIN_E).value!!, 1e-9)
        assertTrue("zwykły produkt nie ma czego przeliczać", repo.convertPortionTo100g(1, 20.0) is SaveResult.Rejected)
    }

    @Test fun `przeliczenie - granice wagi porcji i produkt zwykly`() {
        assertNull(PortionConversion.toPer100(supplement, -5.0)); assertNull(PortionConversion.toPer100(supplement, Double.NaN)); assertNull(PortionConversion.toPer100(supplement, 5000.0))
        assertNull(PortionConversion.toPer100(supplement.copy(portionBased = false), 20.0))
        assertEquals(4.5, PortionConversion.toPer100(supplement, 200.0)!!.nutrients.kcal, 1e-9)
    }
}
