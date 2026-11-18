package com.bioos.data.micro

import com.bioos.data.products.ProductStore
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroAiParse
import com.bioos.domain.micro.MicroAiParser
import com.bioos.domain.micro.MicroAiValidator
import com.bioos.domain.micro.MicroCandidate
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroFillParams
import com.bioos.domain.micro.MicroMerge
import com.bioos.domain.micro.MicroProfile
import com.bioos.domain.micro.MicroSource
import com.bioos.domain.micro.OffMicros
import com.bioos.domain.micro.UsdaCategory
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MicroFillTest {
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

    private class Log : MicroLogStore {
        val rows = mutableMapOf<String, MicroFillLogEntry>()
        override suspend fun get(key: String) = rows[key]
        override suspend fun put(entry: MicroFillLogEntry) { rows[entry.key] = entry }
        override suspend fun aiQueriesSince(sinceMs: Long) = rows.values.count { it.aiAsked && it.attemptedAtMs >= sinceMs }
    }

    private fun milk(id: Long = 1, name: String = "Mleko 2%", brand: String? = "Łaciate", barcode: String? = null, kcal: Double = 50.0, source: String = ProductSource.OWN, micro: Map<Micro, MicroEntry> = emptyMap(), n: Nutrients100? = null) =
        ProductData(id = id, name = name, brand = brand, barcode = barcode, nutrients = n ?: Nutrients100(kcal, 3.4, 2.0, 4.8), source = source, micro = micro)

    private fun usdaMilk() = ProductData(
        id = 100, name = "Mleko 2% tłuszczu", nutrients = Nutrients100(50.0, 3.4, 2.0, 4.8, magnesiumMg = 11.0, potassiumMg = 150.0), source = ProductSource.USDA,
        micro = mapOf(
            Micro.CALCIUM to MicroEntry(120.0, MicroSource.USDA, MicroConfidence.HIGH), Micro.IRON to MicroEntry(0.03, MicroSource.USDA, MicroConfidence.HIGH),
            Micro.VITAMIN_B12 to MicroEntry(0.5, MicroSource.USDA, MicroConfidence.HIGH)
        )
    )

    private fun aiJson(conf: String = "srednia", reason: String = "typowe mleko", vararg kv: Pair<String, Double?>) =
        "{\"znany_profil\":true,\"pewnosc\":\"$conf\",\"uzasadnienie\":\"$reason\",\"wartosci\":{" + kv.joinToString(",") { "\"${it.first}\":${it.second ?: "null"}" } + "}}"

    private fun offJson(vararg kv: Pair<String, Double>) = "{\"status\":1,\"product\":{\"nutriments\":{" + kv.joinToString(",") { "\"${it.first}\":${it.second}" } + "}}}"

    // ---------- kolejność drabiny ----------

    @Test fun `drabina - OFF, potem USDA z kategorii, potem szacunek AI, a reszta zostaje NULL`() = runBlocking {
        val store = Store(listOf(usdaMilk(), milk(barcode = "5900512320014")))
        var asked: String? = null
        val svc = MicroFillService(
            store, Log(), off = OffJsonSource { Result.success(offJson("calcium_100g" to 0.115, "iron_100g" to 0.0005)) },
            llm = MicroLlm { _, p -> asked = p; Result.success(aiJson("srednia", "mleko", "wit_c" to 1.0, "foliany" to 5.0)) }, onlineAllowed = { true }
        )
        val r = svc.fill(1) as FillOutcome.Done
        val p = store.get(1)!!
        // wapń i żelazo z OFF (przeliczone g → mg), B12 i magnez/potas z kategorii USDA, wit. C i foliany z AI
        assertEquals(115.0, p.micro[Micro.CALCIUM]!!.value!!, 1e-6); assertEquals(MicroSource.OFF, p.micro[Micro.CALCIUM]!!.source)
        assertEquals(0.5, p.micro[Micro.VITAMIN_B12]!!.value!!, 1e-9); assertEquals(MicroSource.USDA_CATEGORY, p.micro[Micro.VITAMIN_B12]!!.source)
        assertEquals(11.0, p.nutrients.magnesiumMg!!, 1e-9); assertEquals(MicroSource.USDA_CATEGORY, MicroProfile.slot(p, Micro.MAGNESIUM).source)
        assertEquals(MicroSource.AI_ESTIMATE, p.micro[Micro.VITAMIN_C]!!.source); assertEquals(5.0, p.micro[Micro.FOLATE]!!.value!!, 1e-9)
        assertNull(p.micro[Micro.PHOSPHORUS]); assertNull(MicroProfile.slot(p, Micro.PHOSPHORUS).value) // nic nie znaleziono → NULL, nie 0
        assertTrue(r.byAi >= 2 && r.stillMissing > 0)
        // AI pytane tylko o to, czego nie dały OFF i USDA; w zapytaniu tylko nazwa i marka
        assertFalse(asked!!.contains(Micro.CALCIUM.key) || asked!!.contains(Micro.IRON.key) || asked!!.contains(Micro.VITAMIN_B12.key))
        assertTrue(asked!!.contains("Mleko 2%") && asked!!.contains("Łaciate"))
        assertFalse(asked!!.contains("5900512320014")); assertFalse(asked!!.contains("50"))
    }

    @Test fun `bez kodu kreskowego albo bez zgody na internet OFF jest pomijany`() = runBlocking {
        var offCalls = 0
        val off = OffJsonSource { offCalls++; Result.success(offJson("calcium_100g" to 0.1)) }
        MicroFillService(Store(listOf(milk())), Log(), off = off, onlineAllowed = { true }).fill(1)
        MicroFillService(Store(listOf(milk(barcode = "5900512320014"))), Log(), off = off, onlineAllowed = { false }).fill(1)
        assertEquals(0, offCalls)
    }

    @Test fun `produkt USDA nie szuka kategorii - jego dane sa juz USDA`() = runBlocking {
        val store = Store(listOf(usdaMilk(), usdaMilk().copy(id = 101, name = "Mleko 3,25% tłuszczu")))
        MicroFillService(store, Log()).fill(100)
        assertNull(store.get(100)!!.micro[Micro.VITAMIN_C])
    }

    // ---------- nie nadpisujemy lepszych źródeł ----------

    @Test fun `MANUAL jest lepsze niz OFF, OFF niz USDA, USDA niz kategoria, kategoria niz AI - nigdy w druga strone`() {
        fun prod(src: MicroSource) = milk(micro = mapOf(Micro.IRON to MicroEntry(1.0, src, MicroConfidence.HIGH)))
        fun tryWith(current: MicroSource, candidate: MicroSource): Double {
            val out = MicroMerge.apply(prod(current), mapOf(Micro.IRON to MicroCandidate(9.0, candidate, MicroConfidence.HIGH)), 5L)
            return out.micro[Micro.IRON]!!.value!!
        }
        assertEquals(1.0, tryWith(MicroSource.MANUAL, MicroSource.OFF), 0.0)
        assertEquals(1.0, tryWith(MicroSource.OFF, MicroSource.USDA), 0.0)
        assertEquals(1.0, tryWith(MicroSource.USDA, MicroSource.USDA_CATEGORY), 0.0)
        assertEquals(1.0, tryWith(MicroSource.USDA_CATEGORY, MicroSource.AI_ESTIMATE), 0.0)
        assertEquals(1.0, tryWith(MicroSource.OFF, MicroSource.OFF), 0.0)            // to samo źródło: bez przepisywania
        assertEquals(9.0, tryWith(MicroSource.AI_ESTIMATE, MicroSource.OFF), 0.0)    // lepsze zastępuje gorsze
        assertEquals(9.0, tryWith(MicroSource.USDA_CATEGORY, MicroSource.USDA), 0.0)
    }

    @Test fun `wartosc legacy wpisana przez uzytkownika nie jest nadpisana przez OFF ani AI, a ręczna zmiana daje MANUAL`() = runBlocking {
        val manual = milk(n = Nutrients100(50.0, 3.4, 2.0, 4.8, magnesiumMg = 12.0)) // brak zapisu pochodzenia → wnioskujemy MANUAL (produkt własny)
        assertEquals(MicroSource.MANUAL, MicroProfile.slot(manual, Micro.MAGNESIUM).source)
        val out = MicroMerge.apply(manual, mapOf(Micro.MAGNESIUM to MicroCandidate(99.0, MicroSource.OFF, MicroConfidence.HIGH)), 1L)
        assertEquals(12.0, out.nutrients.magnesiumMg!!, 0.0)
        val edited = MicroMerge.afterManualEdit(milk(source = ProductSource.OFF, n = Nutrients100(50.0, 3.4, 2.0, 4.8, magnesiumMg = 10.0)), milk(source = ProductSource.OFF, n = Nutrients100(50.0, 3.4, 2.0, 4.8, magnesiumMg = 14.0)), 7L)
        assertEquals(MicroSource.MANUAL, MicroProfile.slot(edited, Micro.MAGNESIUM).source)
    }

    // ---------- walidacja ----------

    @Test fun `walidacja AI - zakres, zero, niska pewnosc, brak uzasadnienia, sprzecznosc z kategoria USDA`() {
        fun parse(json: String) = MicroAiParser.parse(json, Micro.ALL) as MicroAiParse.Ok
        // poza zakresem na 100 g (żelazo max 100 mg) i zero → odrzucone; rozsądna wartość przechodzi
        val v = MicroAiValidator.validate(parse(aiJson("wysoka", "ok", "zelazo" to 5000.0, "wit_c" to 0.0, "wapn" to 120.0)), null)
        assertEquals(setOf(Micro.CALCIUM), v.keys)
        // niska pewność → nic się nie zapisuje
        assertTrue(MicroAiValidator.validate(parse(aiJson("niska", "ok", "wapn" to 120.0)), null).isEmpty())
        // brak uzasadnienia → nic
        assertTrue(MicroAiValidator.validate(parse(aiJson("wysoka", "", "wapn" to 120.0)), null).isEmpty())
        // spójność z kategorią: 10× więcej niż w kategorii (współczynnik 3) → odrzucone, 2× → przyjęte
        val cat = mapOf(Micro.CALCIUM to MicroCandidate(100.0, MicroSource.USDA_CATEGORY, MicroConfidence.MEDIUM))
        assertTrue(MicroAiValidator.validate(parse(aiJson("srednia", "ok", "wapn" to 1000.0)), cat).isEmpty())
        assertEquals(setOf(Micro.CALCIUM), MicroAiValidator.validate(parse(aiJson("srednia", "ok", "wapn" to 200.0)), cat).keys)
        // nieznany profil → brak wyniku; nie-JSON → Bad
        assertTrue(MicroAiParser.parse("{\"znany_profil\":false}", Micro.ALL) is MicroAiParse.UnknownProfile)
        assertTrue(MicroAiParser.parse("nie wiem", Micro.ALL) is MicroAiParse.Bad)
        // wartości dla kluczy, o które nie pytano, są ignorowane
        assertTrue(MicroAiParser.parse(aiJson("srednia", "ok", "wapn" to 1.0), listOf(Micro.IRON)).let { (it as MicroAiParse.Ok).values.isEmpty() })
    }

    @Test fun `NULL zamiast zera - AI zwraca same zera i nulle, produkt zostaje bez mikro`() = runBlocking {
        val store = Store(listOf(milk()))
        MicroFillService(store, Log(), llm = MicroLlm { _, _ -> Result.success(aiJson("wysoka", "ok", "wit_c" to 0.0, "zelazo" to null, "wapn" to 0.0)) }).fill(1)
        val p = store.get(1)!!
        assertTrue(p.micro.isEmpty()); assertEquals(Micro.ALL.size, MicroProfile.missing(p).size)
    }

    @Test fun `OFF - przeliczenie jednostek i odrzucenie wartosci spoza zakresu`() {
        val m = OffMicros.parse(offJson("sodium_100g" to 0.05, "vitamin-b12_100g" to 0.000002, "vitamin-d_100g" to 0.000005, "iron_100g" to 5.0, "vitamin-c_100g" to 0.01))
        assertEquals(50.0, m[Micro.SODIUM]!!.value, 1e-6); assertEquals(2.0, m[Micro.VITAMIN_B12]!!.value, 1e-9)
        assertEquals(200.0, m[Micro.VITAMIN_D]!!.value, 1e-6)          // 5 µg = 200 IU
        assertNull(m[Micro.IRON])                                       // 5 g żelaza na 100 g = niewiarygodne
        assertEquals(10.0, m[Micro.VITAMIN_C]!!.value, 1e-9)
        assertTrue(OffMicros.parse("nie json").isEmpty())
    }

    @Test fun `kategoria USDA - dopasowanie po nazwie z kontrola kcal, bez dopasowania gdy kcal sie rozjezdza`() {
        val target = milk(name = "Mleko 2% UHT")
        val m = UsdaCategory.nearest(target, listOf(usdaMilk()))!!
        assertEquals("Mleko 2% tłuszczu", m.usda.name); assertEquals(MicroSource.USDA_CATEGORY, m.values[Micro.CALCIUM]!!.source)
        assertEquals(MicroConfidence.MEDIUM, m.values[Micro.CALCIUM]!!.confidence)
        assertNull(UsdaCategory.nearest(milk(name = "Mleko 2% UHT", n = Nutrients100(400.0, 3.4, 2.0, 80.0)), listOf(usdaMilk())))
        assertNull(UsdaCategory.nearest(milk(name = "Cegła"), listOf(usdaMilk())))
    }

    // ---------- cache, limit dzienny ----------

    @Test fun `cache - ten sam produkt nie jest pytany drugi raz, nawet pod inna pozycja`() = runBlocking {
        val store = Store(listOf(milk(id = 1), milk(id = 2)))
        var calls = 0
        val svc = MicroFillService(store, Log(), llm = MicroLlm { _, _ -> calls++; Result.success(aiJson("srednia", "ok", "wapn" to 120.0)) })
        assertTrue(svc.fill(1) is FillOutcome.Done)
        assertTrue(svc.fill(1) is FillOutcome.Skipped)
        assertTrue(svc.fill(2) is FillOutcome.Skipped)      // ta sama nazwa i marka
        assertEquals(1, calls)
    }

    @Test fun `limit dzienny zapytan AI - po limicie bez zapytania i bez zapisu proby, nastepnego dnia dziala`() = runBlocking {
        val day = 86_400_000L
        var now = 10 * day + 1000
        val store = Store(listOf(milk(id = 1, name = "A"), milk(id = 2, name = "B")))
        var calls = 0
        val svc = MicroFillService(store, Log(), llm = MicroLlm { _, _ -> calls++; Result.success(aiJson("srednia", "ok", "wapn" to 120.0)) },
            params = MicroFillParams(dailyAiLimit = 1), clock = { now })
        assertTrue(svc.fill(1) is FillOutcome.Done)
        assertEquals(0, svc.remainingAiToday())
        assertEquals(FillOutcome.LimitReached, svc.fill(2)); assertEquals(1, calls)
        now += day
        assertEquals(1, svc.remainingAiToday())
        assertTrue(svc.fill(2) is FillOutcome.Done); assertEquals(2, calls)
    }

    @Test fun `fillAll - szacunek kosztu, zatrzymanie po limicie i anulowanie`() = runBlocking {
        val store = Store((1L..4L).map { milk(id = it, name = "Produkt $it") })
        val svc = MicroFillService(store, Log(), llm = MicroLlm { _, _ -> Result.success(aiJson("srednia", "ok", "wapn" to 120.0)) }, params = MicroFillParams(dailyAiLimit = 2))
        val est = svc.estimateBatch()
        assertEquals(4, est.products); assertEquals(2, est.aiQueries); assertEquals(2 * MicroFillParams().approxTokensPerQuery, est.approxTokens); assertEquals(2, est.remainingToday)
        val r = svc.fillAll()
        assertTrue(r.limitReached); assertEquals(2, store.items.value.count { it.micro[Micro.CALCIUM] != null })
        // anulowanie: nic nie zostaje przetworzone, gdy od razu przerwano
        val svc2 = MicroFillService(Store((1L..3L).map { milk(id = it, name = "P$it") }), Log(), llm = MicroLlm { _, _ -> Result.success(aiJson("srednia", "ok", "wapn" to 120.0)) })
        val c = svc2.fillAll(shouldContinue = { false })
        assertEquals(0, c.processed); assertTrue(c.cancelled)
    }

    @Test fun `blad polaczenia z AI nie zamyka produktu na stale`() = runBlocking {
        val store = Store(listOf(milk()))
        var ok = false
        val svc = MicroFillService(store, Log(), llm = MicroLlm { _, _ -> if (ok) Result.success(aiJson("srednia", "ok", "wapn" to 120.0)) else Result.failure(RuntimeException("sieć")) })
        assertTrue(svc.fill(1) is FillOutcome.Failed)
        ok = true
        assertTrue(svc.fill(1) is FillOutcome.Done)
    }

    // ---------- adnotacja w UI ----------

    @Test fun `adnotacja mikro X z 15 i liczba szacunkow AI`() {
        val p = milk(micro = mapOf(Micro.IRON to MicroEntry(1.0, MicroSource.AI_ESTIMATE, MicroConfidence.MEDIUM), Micro.CALCIUM to MicroEntry(100.0, MicroSource.OFF, MicroConfidence.HIGH)),
            n = Nutrients100(50.0, 3.4, 2.0, 4.8, fiberG = 0.0))
        assertEquals("mikro: 3/15 (1 szacunek AI !)", MicroProfile.summary(p))
        assertEquals("mikro: 0/15", MicroProfile.summary(milk()))
        assertEquals(15, Micro.ALL.size)
    }
}
