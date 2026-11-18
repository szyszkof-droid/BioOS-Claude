package com.bioos.data.micro

import com.bioos.data.products.ProductStore
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroProfile
import com.bioos.domain.micro.MicroSource
import com.bioos.domain.micro.ProductsCrypto
import com.bioos.domain.micro.ProductsFile
import com.bioos.domain.products.FdcImporter
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductsBackupTest {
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

    private val egg = ProductData(
        id = 1, name = "Jajko kurze", brand = null, barcode = null, aliases = listOf("jajko", "jaja"),
        nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7, fiberG = 0.0, magnesiumMg = 12.0, vitaminDIu = 82.0), source = ProductSource.USDA, pieceWeightG = 50.0, pieceWeightDefault = true,
        micro = mapOf(Micro.IRON to MicroEntry(1.75, MicroSource.USDA, MicroConfidence.HIGH), Micro.VITAMIN_B12 to MicroEntry(0.89, MicroSource.AI_ESTIMATE, MicroConfidence.MEDIUM))
    )
    private val yogurt = ProductData(
        id = 2, name = "Jogurt naturalny", brand = "Bakoma", barcode = "5900820000000", nutrients = Nutrients100(60.0, 4.0, 3.0, 5.0, potassiumMg = 160.0),
        source = ProductSource.OFF, confirmed = false, micro = mapOf(Micro.CALCIUM to MicroEntry(120.0, MicroSource.OFF, MicroConfidence.HIGH))
    )

    private fun slotsOf(p: ProductData) = MicroProfile.slots(p)

    @Test fun `eksport i import w obie strony - zwykly plik, te same dane, zrodlo i pewnosc kazdego pola`() = runBlocking {
        val src = Store(listOf(egg, yogurt))
        val bytes = ProductsBackupService(src, 25, { 123L }).export()
        val dst = Store()
        val r = ProductsBackupService(dst, 25).import(bytes) as ImportReport.Done
        assertEquals(2, r.added); assertEquals(0, r.merged)
        val byName = dst.items.value.associateBy { it.name }
        for (orig in listOf(egg, yogurt)) {
            val got = byName.getValue(orig.name)
            assertEquals(orig.nutrients, got.nutrients)
            assertEquals(orig.brand, got.brand); assertEquals(orig.barcode, got.barcode); assertEquals(orig.confirmed, got.confirmed); assertEquals(orig.source, got.source)
            assertEquals(orig.pieceWeightG, got.pieceWeightG); assertEquals(orig.aliases, got.aliases)
            assertEquals(slotsOf(orig), slotsOf(got))      // wartość + źródło + pewność każdego mikro
        }
        assertEquals(MicroSource.AI_ESTIMATE, MicroProfile.slot(byName.getValue("Jajko kurze"), Micro.VITAMIN_B12).source)
    }

    @Test fun `plik ma numer wersji schematu, licencje OFF i USDA i pochodzenie pol`() = runBlocking {
        val json = JSONObject(String(ProductsBackupService(Store(listOf(egg)), 25, { 5L }).export(), Charsets.UTF_8))
        assertEquals("BioOS-products", json.getString("format")); assertEquals(ProductsFile.SCHEMA_VERSION, json.getInt("schemaVersion")); assertEquals(25, json.getInt("dbVersion"))
        val lic = json.getJSONArray("licenses").toString()
        assertTrue(lic.contains("ODbL") && lic.contains("Open Food Facts") && lic.contains("USDA"))
        val iron = json.getJSONArray("products").getJSONObject(0).getJSONObject("micro").getJSONObject("zelazo")
        assertEquals("USDA", iron.getString("source")); assertEquals("HIGH", iron.getString("confidence")); assertEquals(1.75, iron.getDouble("value"), 0.0)
    }

    @Test fun `szyfrowanie - round trip z haslem, zle haslo i brak hasla`() = runBlocking {
        val src = Store(listOf(egg, yogurt))
        val enc = ProductsBackupService(src, 25).export("tajne123".toCharArray())
        assertTrue(ProductsCrypto.isEncrypted(enc))
        assertFalse(String(enc, Charsets.ISO_8859_1).contains("Jajko"))                 // treść nie jest czytelna
        val dst = Store(); val svc = ProductsBackupService(dst, 25)
        assertEquals(ImportReport.NeedsPassword, svc.import(enc, null))
        val bad = svc.import(enc, "zle".toCharArray()); assertTrue(bad is ImportReport.Failed && bad.message.startsWith("Błędne hasło"))
        assertTrue(dst.items.value.isEmpty())
        val ok = svc.import(enc, "tajne123".toCharArray()) as ImportReport.Done
        assertEquals(2, ok.added); assertEquals(2, dst.items.value.size)
        // uszkodzony plik: GCM wykrywa zmianę
        val tampered = enc.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 0x55).toByte() }
        assertTrue(svc.import(tampered, "tajne123".toCharArray()) is ImportReport.Failed)
        assertArrayEquals(byteArrayOf(1, 2, 3), ProductsCrypto.decrypt(ProductsCrypto.encrypt(byteArrayOf(1, 2, 3), "x".toCharArray()), "x".toCharArray()))
    }

    @Test fun `import jest addytywny - nie nadpisuje lepszych danych, uzupelnia braki i nie dubluje produktow`() = runBlocking {
        // telefon docelowy: ten sam jogurt z RĘCZNIE wpisanym wapniem (wyższa jakość) i bez potasu; jajko bez żelaza
        val manualYogurt = yogurt.copy(id = 7, source = ProductSource.OWN, confirmed = true, nutrients = yogurt.nutrients.copy(potassiumMg = null),
            micro = mapOf(Micro.CALCIUM to MicroEntry(999.0, MicroSource.MANUAL, MicroConfidence.HIGH)))
        val plainEgg = egg.copy(id = 8, micro = emptyMap(), nutrients = egg.nutrients.copy(kcal = 150.0))
        val dst = Store(listOf(manualYogurt, plainEgg))
        val bytes = ProductsBackupService(Store(listOf(egg, yogurt)), 25).export()
        val r = ProductsBackupService(dst, 25).import(bytes) as ImportReport.Done
        assertEquals(0, r.added); assertEquals(2, dst.items.value.size)
        val y = dst.items.value.first { it.id == 7L }
        assertEquals(999.0, y.micro[Micro.CALCIUM]!!.value!!, 0.0); assertEquals(MicroSource.MANUAL, y.micro[Micro.CALCIUM]!!.source) // MANUAL nie nadpisane przez OFF
        assertEquals(160.0, y.nutrients.potassiumMg!!, 0.0)                                                                         // brak uzupełniony
        val e = dst.items.value.first { it.id == 8L }
        assertEquals(150.0, e.nutrients.kcal, 0.0)                                                                                  // liczby istniejącego produktu bez zmian
        assertEquals(1.75, e.micro[Micro.IRON]!!.value!!, 0.0)
        // drugi import tego samego pliku niczego nie zmienia
        val again = ProductsBackupService(dst, 25).import(bytes) as ImportReport.Done
        assertEquals(0, again.added); assertEquals(0, again.merged); assertEquals(2, again.unchanged)
    }

    @Test fun `bledne i nowsze pliki daja komunikat, a niepoprawne produkty sa odrzucane`() = runBlocking {
        val svc = ProductsBackupService(Store(), 25)
        assertTrue(svc.import("to nie json".toByteArray()) is ImportReport.Failed)
        assertTrue(svc.import("{\"format\":\"inne\"}".toByteArray()) is ImportReport.Failed)
        val newer = svc.import("{\"format\":\"BioOS-products\",\"schemaVersion\":99,\"products\":[]}".toByteArray()) as ImportReport.Failed
        assertTrue(newer.message, newer.message.contains("nowszej"))
        val mixed = "{\"format\":\"BioOS-products\",\"schemaVersion\":1,\"products\":[" +
            "{\"name\":\"Dobry\",\"source\":\"OWN\",\"nutrients\":{\"kcal\":100,\"proteinG\":5,\"fatG\":2,\"carbsG\":15}}," +
            "{\"name\":\"Zły\",\"source\":\"OWN\",\"nutrients\":{\"kcal\":5000,\"proteinG\":5,\"fatG\":2,\"carbsG\":15}}," +
            "{\"source\":\"OWN\"}]}"
        val r = svc.import(mixed.toByteArray()) as ImportReport.Done
        assertEquals(1, r.added); assertEquals(2, r.skipped)
    }

    @Test fun `import odrzuca mikro spoza zakresu i nieznane zrodla, zachowuje reszte produktu`() = runBlocking {
        val json = "{\"format\":\"BioOS-products\",\"schemaVersion\":1,\"products\":[{\"name\":\"Produkt X\",\"source\":\"OWN\",\"nutrients\":{\"kcal\":100,\"proteinG\":5,\"fatG\":2,\"carbsG\":15}," +
            "\"micro\":{\"zelazo\":{\"value\":5000,\"source\":\"OFF\",\"confidence\":\"HIGH\"},\"wapn\":{\"value\":50,\"source\":\"NIEZNANE\",\"confidence\":\"HIGH\"},\"b12\":{\"value\":2,\"source\":\"OFF\",\"confidence\":\"HIGH\"}}}]}"
        val dst = Store(); ProductsBackupService(dst, 25).import(json.toByteArray())
        val p = dst.items.value.single()
        assertNull(p.micro[Micro.IRON]); assertNull(p.micro[Micro.CALCIUM]); assertEquals(2.0, p.micro[Micro.VITAMIN_B12]!!.value!!, 0.0)
    }

    // ---------- import USDA: dodatkowe mikro z pliku ----------

    @Test fun `import USDA - zelazo wapn B12 i inne trafiaja do mikro ze zrodlem USDA, brak w pliku to NULL`() {
        val food = sequenceOf("fdc_id,data_type,description", "1,sr_legacy_food,\"Egg, whole, raw, fresh\"")
        val nut = sequenceOf(
            "id,fdc_id,nutrient_id,amount",
            "1,1,1008,143", "2,1,1003,12.6", "3,1,1004,9.5", "4,1,1005,0.7", "5,1,1089,1.75", "6,1,1087,56", "7,1,1178,0.89", "8,1,1162,0"
        )
        val rule = UsdaRule("Egg, whole, raw, fresh", "Jajko kurze, całe, surowe", listOf("jajko"))
        val p = FdcImporter.build(food, nut, rules = listOf(rule)).products.single()
        assertEquals(1.75, p.micro[Micro.IRON]!!.value!!, 0.0); assertEquals(MicroSource.USDA, p.micro[Micro.IRON]!!.source)
        assertEquals(56.0, p.micro[Micro.CALCIUM]!!.value!!, 0.0); assertEquals(0.89, p.micro[Micro.VITAMIN_B12]!!.value!!, 0.0)
        assertEquals(0.0, p.micro[Micro.VITAMIN_C]!!.value!!, 0.0)   // zero Z DANYCH USDA jest prawdziwą wartością
        assertNull(p.micro[Micro.PHOSPHORUS]); assertNull(p.micro[Micro.FOLATE])   // brak w pliku → NULL
    }
}
