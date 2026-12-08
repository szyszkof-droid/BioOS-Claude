package com.bioos.domain.products

import com.bioos.data.products.LabelBarcodeReader
import com.bioos.data.products.LabelOcr
import com.bioos.data.products.LabelSession
import com.bioos.data.products.LabelTileOcr
import com.bioos.data.products.OcrOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drugie przejście OCR po kafelkach 2×: plan kafelków, deduplikacja zakładek, porównanie (tylko podpowiedź przy zgubionym przecinku) i wpięcie w sesję. */
class TileOcrTest {
    private fun line(text: String, l: Float, t: Float, r: Float = l + 400f, b: Float = t + 30f) = PosLine(text, l, t, r, b)

    @Test fun `plan - mala tabela to jeden kafelek wokol linii z cyframi z marginesem, bez cyfr nic`() {
        val boxes = listOf(line("Wartość odżywcza", 100f, 100f), line("Tłuszcz 76,3 g", 100f, 200f), line("Białko 1,5 g", 100f, 300f))
        val p = TileOcr.plan(boxes, 3000, 4000)
        assertEquals(1, p.size)
        val t = p.single(); assertTrue(t.left <= 100 && t.top <= 200 && t.left + t.width >= 500 && t.top + t.height >= 330)
        assertTrue(TileOcr.plan(listOf(line("Wartość odżywcza", 100f, 100f)), 3000, 4000).isEmpty())
        assertTrue(TileOcr.plan(emptyList(), 3000, 4000).isEmpty())
    }

    @Test fun `plan - region obejmuje nazwy wierszy bez cyfr z lewej strony kolumn z wartosciami`() {
        val labels = (0 until 5).map { line("Tłuszcz nasycone $it", 100f, 200f + it * 60f, 700f, 230f + it * 60f).copy(text = "Nazwa wiersza") }
        val values = (0 until 5).map { line("${it}1,5 g", 1400f, 200f + it * 60f, 1700f, 230f + it * 60f) }
        val t = TileOcr.plan(labels + values, 3000, 4000).single()
        assertTrue("lewa krawędź obejmuje nazwy (x=100)", t.left <= 100); assertTrue(t.left + t.width >= 1700)
    }

    @Test fun `plan - wysoka tabela jest dzielona z zakladka, kafelki w obrebie zdjecia, nie wiecej niz limit`() {
        val boxes = (0 until 40).map { line("Pole $it 1,0 g", 200f, 100f + it * 80f) }          // region ok. 3200 px wysokości
        val p = TileOcr.plan(boxes, 3000, 4000)
        assertTrue(p.size in 2..TileOcr.MAX_TILES)
        p.forEach { assertTrue(it.left >= 0 && it.top >= 0 && it.left + it.width <= 3000 && it.top + it.height <= 4000 && it.height <= TileOcr.MAX_TILE_PX && it.width <= TileOcr.MAX_TILE_PX) }
        val sorted = p.sortedBy { it.top }
        sorted.zipWithNext().forEach { (a, b) -> assertTrue("zakładka między kafelkami", b.top < a.top + a.height) }
        assertTrue("cały region pokryty", sorted.first().top <= 100 && sorted.maxOf { it.top + it.height } >= 100 + 39 * 80)
    }

    @Test fun `dedupe - ta sama tresc w tym samym miejscu z zakladki znika, inny wiersz zostaje`() {
        val a = line("Tłuszcz 76,3 g", 100f, 200f); val dup = line("Tłuszcz 76,3 g", 102f, 203f); val other = line("Tłuszcz 76,3 g", 100f, 400f); val diff = line("Białko 1,5 g", 100f, 202f)
        assertEquals(listOf(a, other, diff), TileOcr.dedupe(listOf(a, dup, other, diff)))
    }

    @Test fun `compare - kafelek z przecinkiem przy zgubionym przecinku w pierwszym odczycie daje podpowiedz, nic wiecej`() {
        val primary = LabelReading(per100 = mapOf(LabelField.SATURATED to 53.0, LabelField.FAT to 76.3, LabelField.PROTEIN to 15.0, LabelField.CARBS to 29.0))
        val tile = LabelReading(per100 = mapOf(LabelField.SATURATED to 5.3, LabelField.FAT to 76.3, LabelField.PROTEIN to 1.5, LabelField.CARBS to 31.0))
        val alts = TileOcr.compare(primary, tile)
        assertEquals(mapOf(LabelField.SATURATED to 5.3, LabelField.PROTEIN to 1.5), alts)              // 29 vs 31 to inna rozbieżność: bez podpowiedzi
        assertTrue(TileOcr.compare(tile, primary).isEmpty())                                           // kafelek WIĘKSZY niż pierwszy odczyt nie jest podpowiedzią
    }

    // --- wpięcie w sesję -------------------------------------------------------------------------------------------------------------------------------

    private val table = "Wartość odżywcza W 100 ml\nWartość energetyczna 704 kcal\nTłuszcz 76,3 g\nw tym kwasy tłuszczowe nasycone 53 g\nWęglowodany 2,9 g\nBiałko 1,5 g"
    private val boxes = listOf(line("Tłuszcz 76,3 g", 100f, 200f))

    private fun session(tile: LabelTileOcr?, withBoxes: Boolean = true) = LabelSession(
        ocr = LabelOcr { Result.success(OcrOutput(table, emptyList(), if (withBoxes) boxes else emptyList())) },
        barcode = LabelBarcodeReader { null }, ai = null, tile = tile
    )

    @Test fun `sesja - drugie przejscie daje podpowiedz, ale wartosc z pierwszego odczytu zostaje i czasy sa zapisane`() = runBlocking {
        var calls = 0
        val s = session(LabelTileOcr { _, _ -> calls++; Result.success(table.replace("nasycone 53 g", "nasycone 5,3 g")) })
        assertTrue(s.add(1))
        val st = s.state.value
        assertEquals(1, calls)
        assertEquals(53.0, st.merged.values[LabelField.SATURATED]!!.value, 0.0)
        assertEquals(5.3, st.merged.altReadings[LabelField.SATURATED]!!, 1e-9)
        assertEquals(mapOf(LabelField.SATURATED to 5.3), st.photos.single().tileAlts)
        assertTrue(st.photos.single().firstPassMs != null && st.photos.single().tileMs != null)
    }

    @Test fun `sesja - blad drugiego przejscia, brak czytnika albo brak pozycji linii nie psuje pierwszego odczytu`() = runBlocking {
        val failing = session(LabelTileOcr { _, _ -> Result.failure(IllegalStateException("atrapa")) }); failing.add(1)
        assertEquals(53.0, failing.state.value.merged.values[LabelField.SATURATED]!!.value, 0.0); assertTrue(failing.state.value.merged.altReadings.isEmpty())
        val none = session(null); none.add(1); assertNull(none.state.value.photos.single().tileMs)
        var called = false
        val noBoxes = session(LabelTileOcr { _, _ -> called = true; Result.success("") }, withBoxes = false); noBoxes.add(1)
        assertTrue("bez pozycji linii drugie przejście się nie uruchamia", !called)
    }
}
