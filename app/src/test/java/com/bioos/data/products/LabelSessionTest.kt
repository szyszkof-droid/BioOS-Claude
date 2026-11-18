package com.bioos.data.products

import com.bioos.domain.products.LabelBuild
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.LabelParse
import com.bioos.domain.products.LabelPhotoResult
import com.bioos.domain.products.OcrLine
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.ReadOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sesja zdjęć z atrapą OCR i modelu: scalanie, limit, AI tylko na polecenie i tylko dla niekompletnych zdjęć, brak zapisu bez potwierdzenia. */
class LabelSessionTest {
    private val front = "Kefir naturalny\nMlekovita\n500 ml"
    private val table = "Wartość odżywcza na 100 g\nEnergia 41 kcal\nBiałko 3,4 g\nTłuszcz 1,5 g"
    private val tableRest = "na 100 g\nWęglowodany 4,7 g\nBłonnik 0 g"
    private val unreadable = "x"

    private class Fakes(val texts: Map<Int, String>, val codes: Map<Int, String> = emptyMap(), val aiResult: LabelPhotoResult? = null) {
        val aiCalls = mutableListOf<Int>()
        val ocr = LabelOcr { id -> Result.success(OcrOutput(texts[id].orEmpty(), listOf(OcrLine(texts[id].orEmpty().lines().first(), 80f)))) }
        val barcode = LabelBarcodeReader { id -> codes[id] }
        val ai = LabelAiReader { id -> aiCalls += id; aiResult?.let { Result.success(it) } ?: Result.failure(IllegalStateException("atrapa AI: brak odpowiedzi")) }
        fun session(max: Int = 6) = LabelSession(ocr, barcode, ai, max)
    }

    @Test fun `trzy zdjecia scalone w jeden produkt, kod ze zdjecia, AI nie jest wolane`() = runBlocking {
        val f = Fakes(mapOf(1 to front, 2 to table, 3 to tableRest), codes = mapOf(3 to "4006381333931"))
        val s = f.session(); for (i in 1..3) assertTrue(s.add(i))
        val m = s.state.value.merged
        assertEquals(41.0, m.values[LabelField.KCAL]!!.value, 0.0); assertEquals(4.7, m.values[LabelField.CARBS]!!.value, 0.0)
        assertEquals("Kefir naturalny", m.name); assertEquals("4006381333931", m.barcode)
        assertTrue(s.state.value.missingRequired.isEmpty()); assertTrue(s.state.value.aiCandidates.isEmpty()); assertTrue(f.aiCalls.isEmpty())
        assertTrue(s.state.value.sentToAi.isEmpty())
    }

    @Test fun `limit zdjec i usuwanie`() = runBlocking {
        val f = Fakes((1..8).associateWith { front })
        val s = f.session(max = 6)
        for (i in 1..6) assertTrue(s.add(i))
        assertFalse(s.add(7)); assertEquals(6, s.state.value.photos.size); assertTrue(s.state.value.message!!.contains("Limit"))
        s.remove(2); assertEquals(5, s.state.value.photos.size); assertTrue(s.add(8))
    }

    @Test fun `AI tylko po poleceniu, tylko dla niekompletnych albo nieczytelnych, uzupelnia braki bez nadpisywania`() = runBlocking {
        val partial = "na 100 g\nEnergia 41 kcal\nBiałko 3,4 g"           // brak tłuszczu i węglowodanów
        val ai = LabelPhotoResult("Kefir", "Mlekovita", LabelParse(kcal = 99.0, proteinG = 99.0, fatG = 1.5, carbsG = 4.7, warnings = listOf("AI")))
        val f = Fakes(mapOf(1 to front, 2 to partial, 3 to unreadable), aiResult = ai)
        val s = f.session(); for (i in 1..3) s.add(i)
        // przed kliknięciem: nic nie poszło do AI; kandydaci = zdjęcie niekompletne (2) i nieczytelne (3), NIE przód opakowania (1)
        assertTrue(f.aiCalls.isEmpty()); assertEquals(listOf(2, 3), s.state.value.aiCandidates)
        assertEquals(2, s.runAi()); assertEquals(listOf(2, 3), f.aiCalls)
        val m = s.state.value.merged
        assertEquals(41.0, m.values[LabelField.KCAL]!!.value, 0.0)                     // lokalny odczyt zostaje
        assertEquals(3.4, m.values[LabelField.PROTEIN]!!.value, 0.0)
        assertEquals(1.5, m.values[LabelField.FAT]!!.value, 0.0); assertEquals(ReadOrigin.AI, m.values[LabelField.FAT]!!.origin)
        assertEquals(listOf(2, 3), s.state.value.sentToAi)
    }

    @Test fun `brak AI albo brak kandydatow to jawny komunikat, nic nie jest wysylane`() = runBlocking {
        val f = Fakes(mapOf(1 to front))
        val s = f.session(); s.add(1)
        assertEquals(0, s.runAi()); assertTrue(s.state.value.message!!.contains("Nie ma zdjęć")); assertTrue(f.aiCalls.isEmpty())
        val none = LabelSession(f.ocr, f.barcode, null); none.add(1); assertEquals(0, none.runAi()); assertTrue(none.state.value.message!!.contains("Brak skonfigurowanego AI"))
    }

    // ---------- zapis: nic bez potwierdzenia, nic trwałego ze zdjęć ----------
    private class Store : ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }
    private class NoOff : OffSource { override suspend fun fetch(barcode: String) = Result.failure<String>(IllegalStateException("offline")) }

    @Test fun `zapis dopiero po potwierdzeniu - sesja sama niczego nie zapisuje, zrodlo LABEL_PHOTO`() = runBlocking {
        val f = Fakes(mapOf(1 to front, 2 to table, 3 to tableRest), codes = mapOf(3 to "4006381333931"))
        val s = f.session(); for (i in 1..3) s.add(i)
        val store = Store(); val repo = ProductRepository(store, NoOff()) { 1L }
        assertTrue("sesja nie zapisuje", store.rows.isEmpty())
        val m = s.state.value.merged
        val edit = LabelEdit().sync(m)
        assertTrue(edit.build(m) is LabelBuild.Errors); assertTrue(store.rows.isEmpty())                       // bez „sprawdzone z opakowaniem”
        val built = edit.withChecked(true).build(m) as LabelBuild.Ok
        assertTrue(repo.save(built.product, userConfirmed = false) is SaveResult.Rejected); assertTrue(store.rows.isEmpty())
        assertTrue(repo.save(built.product, userConfirmed = true) is SaveResult.Saved)
        val saved = store.rows.values.single()
        assertEquals(ProductSource.LABEL_PHOTO, saved.source); assertEquals("4006381333931", saved.barcode); assertEquals("Kefir naturalny", saved.name)
    }
}
