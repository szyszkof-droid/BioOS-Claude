package com.bioos.domain.micro

import com.bioos.data.products.ImportResult
import com.bioos.data.products.FdcFiles
import com.bioos.data.products.FdcSource
import com.bioos.data.products.ProductStore
import com.bioos.data.products.RefreshFlag
import com.bioos.data.products.RefreshResult
import com.bioos.data.products.StarterImportService
import com.bioos.data.products.StarterRefresh
import com.bioos.domain.nutrition.MicroNorm
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.nutrition.NormKind
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.profile.Sex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishNormsTest {
    private val t = PolishNorms.TABLE

    // ---------- odczyt norm (wartości przepisane z docs/normy-zywienia.pdf) ----------

    @Test fun `normy ze zrodla - przykladowe wartosci dla mezczyzny 31 do 50 lat`() {
        fun n(m: Micro) = t.normFor(m, Sex.MALE, 40)
        assertEquals(25.0, n(Micro.FIBER)!!, 0.0); assertEquals(1500.0, n(Micro.SODIUM)!!, 0.0); assertEquals(3500.0, n(Micro.POTASSIUM)!!, 0.0)
        assertEquals(420.0, n(Micro.MAGNESIUM)!!, 0.0); assertEquals(11.0, n(Micro.ZINC)!!, 0.0); assertEquals(55.0, n(Micro.SELENIUM)!!, 0.0)
        assertEquals(600.0, n(Micro.VITAMIN_D)!!, 0.0)                 // 15 µg · 40 IU/µg
        assertEquals(10.0, n(Micro.IRON)!!, 0.0); assertEquals(1000.0, n(Micro.CALCIUM)!!, 0.0); assertEquals(700.0, n(Micro.PHOSPHORUS)!!, 0.0)
        assertEquals(2.4, n(Micro.VITAMIN_B12)!!, 0.0); assertEquals(90.0, n(Micro.VITAMIN_C)!!, 0.0); assertEquals(10.0, n(Micro.VITAMIN_E)!!, 0.0)
        assertEquals(400.0, n(Micro.FOLATE)!!, 0.0)
    }

    @Test fun `normy zalezne od plci i wieku - zelazo kobiet spada po 50 r z, wapn rosnie po 65, blonnik po 65`() {
        assertEquals(18.0, t.normFor(Micro.IRON, Sex.FEMALE, 30)!!, 0.0); assertEquals(10.0, t.normFor(Micro.IRON, Sex.FEMALE, 51)!!, 0.0)
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.MALE, 30)!!, 0.0)
        assertEquals(1000.0, t.normFor(Micro.CALCIUM, Sex.MALE, 65)!!, 0.0); assertEquals(1200.0, t.normFor(Micro.CALCIUM, Sex.MALE, 66)!!, 0.0)
        assertEquals(1200.0, t.normFor(Micro.CALCIUM, Sex.FEMALE, 51)!!, 0.0)
        assertEquals(310.0, t.normFor(Micro.MAGNESIUM, Sex.FEMALE, 25)!!, 0.0); assertEquals(400.0, t.normFor(Micro.MAGNESIUM, Sex.MALE, 25)!!, 0.0)
        assertEquals(25.0, t.normFor(Micro.FIBER, Sex.MALE, 65)!!, 0.0); assertEquals(20.0, t.normFor(Micro.FIBER, Sex.MALE, 66)!!, 0.0)
        assertEquals(20.0, t.normFor(Micro.FIBER, Sex.MALE, 90)!!, 0.0)
        assertEquals(75.0, t.normFor(Micro.VITAMIN_C, Sex.FEMALE, 30)!!, 0.0); assertEquals(8.0, t.normFor(Micro.VITAMIN_E, Sex.FEMALE, 30)!!, 0.0)
    }

    @Test fun `granice wieku - ponizej 19 lat i omega-3 nie maja normy, a nie zgadniete wartosci`() {
        assertNull(t.normFor(Micro.IRON, Sex.MALE, 18)); assertNotNull(t.normFor(Micro.IRON, Sex.MALE, 19))
        assertNull(t.normFor(Micro.OMEGA3, Sex.MALE, 30))                       // źródło nie ma normy na sumę omega-3 w mg
        assertNull(t.percent(Micro.OMEGA3, 500.0, Sex.MALE, 30))
    }

    @Test fun `kazdy skladnik poza omega-3 ma norme dla obu plci we wszystkich 5 przedzialach dorosłych`() {
        for (m in Micro.ALL.filter { it != Micro.OMEGA3 }) for (sex in listOf(Sex.MALE, Sex.FEMALE)) for (age in listOf(19, 30, 31, 50, 51, 65, 66, 75, 76, 99)) {
            assertNotNull("$m $sex $age", t.entryFor(m, sex, age))
        }
        // źródło i tabela przy każdej normie
        assertTrue(t.norms.all { it.ref.startsWith("Tabela ") && it.ref.contains("s. ") })
        assertTrue(t.source.contains("Jarosz") && t.source.contains("2020") && t.source.contains("NIZP-PZH"))
        assertEquals(NormKind.AI, t.entryFor(Micro.POTASSIUM, Sex.MALE, 30)!!.kind); assertEquals(NormKind.RDA, t.entryFor(Micro.IRON, Sex.MALE, 30)!!.kind)
    }

    // ---------- „nie podaję” ----------

    @Test fun `nie podaje - nizsza z norm dla obu plci, a gdy sa rowne ta sama`() {
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.UNDISCLOSED, 30)!!, 0.0)    // M 10, K 18
        assertEquals(310.0, t.normFor(Micro.MAGNESIUM, null, 30)!!, 0.0)         // brak wyboru = jak „nie podaję”
        assertEquals(1500.0, t.normFor(Micro.SODIUM, Sex.UNDISCLOSED, 30)!!, 0.0)
        assertNotNull(t.sexNote(Sex.UNDISCLOSED)); assertNotNull(t.sexNote(null)); assertNull(t.sexNote(Sex.MALE))
        assertTrue(t.sexNote(null)!!.contains("NIŻSZĄ"))
        // mechanizm na tabeli testowej
        val small = MicroNormTable("test", listOf(MicroNorm(Micro.IRON, Sex.MALE, 19, 50, 10.0), MicroNorm(Micro.IRON, Sex.FEMALE, 19, 50, 20.0)))
        assertEquals(10.0, small.normFor(Micro.IRON, Sex.UNDISCLOSED, 30)!!, 0.0)
    }

    // ---------- % normy z brakami ----------

    private fun logged(extra: Map<Micro, Double> = emptyMap(), missing: Set<Micro> = emptySet(), ai: Set<Micro> = emptySet(), mg: Double = 0.0) =
        LoggedMicros(mapOf(Micro.MAGNESIUM to mg), extra, missing, ai, false, "DATABASE")

    @Test fun `procent normy - z adnotacja niekompletne i AI, a bez wpisow brak procentu`() {
        val rows = MicroReport.today(
            listOf(logged(extra = mapOf(Micro.IRON to 5.0), missing = setOf(Micro.CALCIUM), ai = setOf(Micro.IRON), mg = 200.0)),
            t, Sex.MALE, 30
        ).associateBy { it.micro }
        assertEquals(50.0, rows.getValue(Micro.IRON).percent!!, 1e-9); assertTrue(rows.getValue(Micro.IRON).ai); assertFalse(rows.getValue(Micro.IRON).incomplete)
        assertEquals(50.0, rows.getValue(Micro.MAGNESIUM).percent!!, 1e-9)
        assertTrue(rows.getValue(Micro.CALCIUM).incomplete); assertEquals(0.0, rows.getValue(Micro.CALCIUM).percent!!, 0.0)  // dolna granica 0% z adnotacją „niekompletne”
        assertNull(rows.getValue(Micro.OMEGA3).percent); assertNull(rows.getValue(Micro.OMEGA3).norm)
        assertTrue(MicroReport.today(emptyList(), t, Sex.MALE, 30).all { it.percent == null })                                // brak wpisów ≠ 0%
    }

    // ---------- flaga „nisko od 3 dni” ----------

    private fun day(mg: Double, missing: Set<Micro> = emptySet(), ai: Set<Micro> = emptySet()) = listOf(logged(mg = mg, missing = missing, ai = ai))

    @Test fun `nisko od 3 dni - kazdy z 3 dni ponizej progu 70 procent, srednia w fladze`() {
        val low = MicroReport.lowFlags(listOf(day(200.0), day(250.0), day(150.0)), t, Sex.MALE, 30)   // Mg norma 400: 50%, 62,5%, 37,5%
        val f = low.getValue(Micro.MAGNESIUM)
        assertEquals(3, f.days); assertEquals((50.0 + 62.5 + 37.5) / 3, f.averagePercent, 1e-9); assertFalse(f.uncertain); assertFalse(f.ai)
    }

    @Test fun `granica progu - dokladnie 70 procent w jednym dniu to brak flagi, a 69,9 flaga`() {
        assertFalse(MicroReport.lowFlags(listOf(day(280.0), day(100.0), day(100.0)), t, Sex.MALE, 30).containsKey(Micro.MAGNESIUM))   // 280/400 = 70% → nie poniżej
        assertTrue(MicroReport.lowFlags(listOf(day(279.0), day(100.0), day(100.0)), t, Sex.MALE, 30).containsKey(Micro.MAGNESIUM))
    }

    @Test fun `jeden dobry dzien przerywa serie, brak wpisow z ktoregos dnia to brak flagi`() {
        assertFalse(MicroReport.lowFlags(listOf(day(100.0), day(500.0), day(100.0)), t, Sex.MALE, 30).containsKey(Micro.MAGNESIUM))
        assertTrue(MicroReport.lowFlags(listOf(day(100.0), emptyList(), day(100.0)), t, Sex.MALE, 30).isEmpty())   // nieznane ≠ niskie
        assertTrue(MicroReport.lowFlags(listOf(day(100.0), day(100.0)), t, Sex.MALE, 30).isEmpty())                // za mało dni
    }

    @Test fun `flaga niskiego spozycia - niekompletne i AI jako adnotacje, skladnik bez normy nigdy nie jest flagowany`() {
        val flags = MicroReport.lowFlags(listOf(day(100.0, missing = setOf(Micro.MAGNESIUM)), day(100.0, ai = setOf(Micro.MAGNESIUM)), day(100.0)), t, Sex.MALE, 30)
        val f = flags.getValue(Micro.MAGNESIUM)
        assertTrue(f.uncertain); assertTrue(f.ai)
        assertFalse(flags.containsKey(Micro.OMEGA3))
        // nie podaję → niższa norma (310 zamiast 400): 300/310 = 96% → bez flagi, a przy normie męskiej 400 byłaby 75% (też bez); 200 → 64% flaga
        assertTrue(MicroReport.lowFlags(listOf(day(200.0), day(200.0), day(200.0)), t, Sex.UNDISCLOSED, 30).containsKey(Micro.MAGNESIUM))
        assertFalse(MicroReport.lowFlags(listOf(day(230.0), day(230.0), day(230.0)), t, Sex.UNDISCLOSED, 30).containsKey(Micro.MAGNESIUM))   // 230/310 = 74% niższej normy → brak flagi (przy normie męskiej 400 byłoby 57%)
    }

    // ---------- odświeżenie bazy startowej USDA ----------

    private class Store(initial: List<ProductData> = emptyList()) : ProductStore {
        val items = MutableStateFlow(initial)
        private var next = (initial.maxOfOrNull { it.id } ?: 0L) + 1
        override fun observeAll(): Flow<List<ProductData>> = items
        override suspend fun byBarcode(code: String) = items.value.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = items.value.firstOrNull { it.id == id }
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; items.value = items.value + product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { items.value = items.value.map { if (it.id == product.id) product else it } }
        override suspend fun delete(id: Long) { items.value = items.value.filter { it.id != id } }
    }

    private class Flag : RefreshFlag {
        val done = mutableSetOf<Int>()
        override fun done(version: Int) = version in done
        override fun markDone(version: Int) { done += version }
    }

    private class Files(val fail: Boolean) : FdcSource {
        var opens = 0
        override suspend fun open(): Result<FdcFiles> {
            opens++
            if (fail) return Result.failure(RuntimeException("brak sieci"))
            return Result.success(object : FdcFiles {
                override fun foodLines() = sequenceOf("fdc_id,data_type,description", "1,sr_legacy_food,\"Egg, whole, raw, fresh\"")
                override fun nutrientLines() = sequenceOf("id,fdc_id,nutrient_id,amount", "1,1,1008,143", "2,1,1003,12.6", "3,1,1004,9.5", "4,1,1005,0.7", "5,1,1089,1.75")
                override fun close() {}
            })
        }
    }

    private val oldUsdaEgg = ProductData(id = 1, name = "Jajko kurze, całe, surowe", nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7), source = ProductSource.USDA)

    @Test fun `odswiezenie bazy USDA - bez wczesniejszego importu nic nie robi i nie pobiera`() = runBlocking {
        val files = Files(false); val flag = Flag()
        val r = StarterRefresh(Store(), StarterImportService(Store(), files), flag).refreshIfNeeded()
        assertEquals(RefreshResult.NotNeeded, r); assertEquals(0, files.opens); assertTrue(flag.done(StarterRefresh.CURRENT))
    }

    @Test fun `odswiezenie bazy USDA - po imporcie uzupelnia nowe mikro, bez dublowania, raz`() = runBlocking {
        val store = Store(listOf(oldUsdaEgg, oldUsdaEgg.copy(id = 2, name = "Własny", source = ProductSource.OWN)))
        val files = Files(false); val flag = Flag()
        val refresh = StarterRefresh(store, StarterImportService(store, files), flag)
        val r = refresh.refreshIfNeeded() as RefreshResult.Refreshed
        assertEquals(1, r.updated); assertEquals(0, r.added); assertEquals(2, store.items.value.size)       // bez dublowania
        assertEquals(1.75, store.get(1)!!.micro[Micro.IRON]!!.value!!, 1e-9)
        assertEquals(ProductSource.OWN, store.get(2)!!.source)                                              // produkt własny nietknięty
        assertEquals(RefreshResult.NotNeeded, refresh.refreshIfNeeded()); assertEquals(1, files.opens)      // idempotentnie: drugi start bez pobierania
    }

    @Test fun `odswiezenie bazy USDA - brak sieci nie ustawia znacznika, ponowienie przy nastepnym starcie`() = runBlocking {
        val store = Store(listOf(oldUsdaEgg)); val flag = Flag()
        val failing = StarterRefresh(store, StarterImportService(store, Files(true)), flag).refreshIfNeeded()
        assertTrue(failing is RefreshResult.Failed); assertFalse(flag.done(StarterRefresh.CURRENT))
        assertTrue(StarterRefresh(store, StarterImportService(store, Files(false)), flag).refreshIfNeeded() is RefreshResult.Refreshed)
        assertTrue(flag.done(StarterRefresh.CURRENT))
        assertTrue(ImportResult.Failed("x") is ImportResult)
    }
}
