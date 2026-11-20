package com.bioos.domain.products

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jakość danych bazy PL: spójność kcal z makro (4B+4W+9T) przy imporcie, adnotacja „wartość odbiega od typowej” i sortowanie oznaczonych na koniec (przykłady z telefonu: Mleko Lidl 298 kcal, Mlekovita 126 kcal). */
class DataQualityTest {
    private fun milk(brand: String, kcal: Double, p: Double = 3.2, f: Double = 3.0, c: Double = 4.8) =
        CommunityProduct("5900000000000", "Mleko", brand, kcal, p, f, c, null, null, null, null)

    @Test fun `spojnosc energii z makroskladnikami`() {
        assertTrue(DataQuality.atwaterConsistent(Nutrients100(143.0, 12.6, 9.5, 0.7)))                 // jajko surowe
        assertTrue(DataQuality.atwaterConsistent(Nutrients100(884.0, 0.0, 100.0, 0.0)))                // olej
        assertFalse(DataQuality.atwaterConsistent(Nutrients100(298.0, 3.2, 3.5, 4.7)))                 // „mleko” 298 kcal przy makro na ok. 63
        // granica: odchylenie dokładnie równe tolerancji jest jeszcze spójne
        val p = QualityParams(atwaterTolerancePct = 0.0, atwaterToleranceKcal = 40.0)
        assertTrue(DataQuality.atwaterConsistent(Nutrients100(100.0, 15.0, 0.0, 0.0), p))             // calc 60, różnica 40
        assertFalse(DataQuality.atwaterConsistent(Nutrients100(100.1, 15.0, 0.0, 0.0), p))
    }

    @Test fun `wartosc odbiegajaca od mediany nazwy jest oznaczona i idzie na koniec`() {
        val normal = listOf("Łaciate" to 60.0, "Łowicz" to 44.0, "Mleczna Dolina" to 60.0, "A2" to 67.0).map { milk(it.first, it.second, f = (it.second - 28.0) / 9 + 0.0).toProductData() }
        val lidl = milk("Lidl", 298.0).toProductData()                                                 // niespójne z makro
        val mlekovita = milk("mlekovita", 126.0, p = 3.0, f = 8.0, c = 4.8).toProductData()          // spójne z makro, ale 2× typowa
        val out = DataQuality.annotate(listOf(lidl, mlekovita) + normal)
        assertEquals(listOf("Lidl", "mlekovita"), out.takeLast(2).map { it.brand })
        assertEquals(DataQuality.NOTE_ATWATER, out.first { it.brand == "Lidl" }.qualityNote)
        assertEquals(DataQuality.NOTE_ATYPICAL, out.first { it.brand == "mlekovita" }.qualityNote)
        assertTrue(out.take(4).all { it.qualityNote == null })
        assertTrue(DataQuality.suffix(out.last()).contains("⚠"))
    }

    @Test fun `granica odchylenia od mediany i za malo produktow o tej nazwie`() {
        val base = listOf(60.0, 60.0, 60.0, 90.0).map { milk("x", it, f = (it - 28.0) / 9).toProductData() }
        val onLimit = DataQuality.annotate(base)                                                        // 90 vs mediana 60 = dokładnie +50% → jeszcze typowe
        assertTrue(onLimit.all { it.qualityNote == null })
        val over = DataQuality.annotate(listOf(60.0, 60.0, 60.0, 91.0).map { milk("x", it, f = (it - 28.0) / 9).toProductData() })
        assertEquals(1, over.count { it.qualityNote == DataQuality.NOTE_ATYPICAL })
        // dwa produkty o tej nazwie: mediana nic nie znaczy
        assertTrue(DataQuality.annotate(listOf(milk("a", 60.0, f = 3.5).toProductData(), milk("b", 120.0, p = 3.0, f = 8.0).toProductData())).all { it.qualityNote == null })
    }

    @Test fun `import odrzuca wpisy z niespojna energia`() {
        val header = listOf("code", "product_name", "brands", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g").joinToString("\t")
        fun row(code: String, name: String, kcal: String, p: String, f: String, c: String) = listOf(code, name, "Marka", "en:poland", kcal, p, f, c).joinToString("\t")
        val kept = ArrayList<CommunityProduct>()
        val stats = OffPlParser.parse(sequenceOf(header, row("4006381333931", "Mleko dobre", "62", "3.2", "3.5", "4.7"), row("5901234123457", "Mleko dziwne", "298", "3.2", "3.5", "4.7")), { kept += it })
        assertEquals(listOf("Mleko dobre"), kept.map { it.name })
        assertEquals(1, stats.skippedInconsistent); assertEquals(0, stats.skippedIncomplete)
    }

    @Test fun `wyszukiwanie w bazie PL oznacza nietypowe wpisy i daje je na koniec mimo limitu`() = runBlocking {
        val all = (listOf(60.0, 61.0, 59.0, 62.0, 60.0, 63.0, 58.0).mapIndexed { i, k -> milk("Marka$i", k, f = (k - 28.0) / 9) } + milk("Lidl", 298.0)).mapIndexed { i, p -> p.copy(code = "59000000000%02d".format(i)) }
        val store = object : CommunityStore {
            override suspend fun count() = all.size
            override suspend fun importedAtMs(): Long? = null
            override suspend fun candidates(queryTerms: List<String>, limit: Int) = all
            override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
        }
        val res = CommunitySearch.search(store, "mleko", limit = 8)
        assertEquals(8, res.size)
        assertEquals("Lidl", res.last().brand)
        assertEquals(DataQuality.NOTE_ATWATER, res.last().qualityNote)
        assertNull(res.first().qualityNote)
    }
}
