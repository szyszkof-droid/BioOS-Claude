package com.bioos.domain.products

import com.bioos.data.products.OffClient
import com.bioos.data.products.OffRateLimitException
import com.bioos.ui.about.offSnapshotText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plik OFF v3 (kolumna quality, metadane `#bioos-off-pl`), ostrzeżenie „dane niespójne w OFF”, limit zapytań do OFF i tekst zrzutu w „O aplikacji”. */
class OffPlV3Test {
    private val header = listOf("code", "product_name", "brands", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g", "fiber_100g", "categories_tags", "unique_scans_n", "quality")
        .joinToString("\t")
    private fun row(vararg c: String) = c.joinToString("\t")
    private val meta = "#bioos-off-pl\tformat=3\tsnapshot_date=2026-11-22\thf_commit=32c2d405893ab1404ca8489465178966a090dcc5\tproducts_ok=1\tproducts_dq=1\tproducts_inconsistent=1"

    private fun parse(vararg lines: String): Pair<List<CommunityProduct>, OffPlStats> {
        val out = ArrayList<CommunityProduct>()
        val stats = OffPlParser.parse(lines.asSequence(), { out += it })
        return out to stats
    }

    @Test fun `plik v3 - metadane, kategorie i jakosc`() {
        val (out, st) = parse(
            meta, header,
            row("5900353700082", "Hello zelo cola", "Zozole", "en:poland", "365", "2.3", "2.1", "84", "0", "en:candies,en:gummi-candies", "12", "ok"),
            row("5900334000781", "Napój Xyz", "Tymbark", "en:poland", "40", "0", "0", "10", "0", "en:beverages", "5", "dq"),
            row("5900334025708", "Sok abc", "Tymbark", "en:poland", "100", "0", "0", "10", "0", "en:fruit-juices", "1", "inconsistent")
        )
        assertEquals(3, out.size); assertEquals(2, st.flagged)
        assertEquals("2026-11-22", st.meta["snapshot_date"]); assertEquals("32c2d405893ab1404ca8489465178966a090dcc5", st.meta["hf_commit"])
        assertEquals(listOf("en:candies", "en:gummi-candies"), out[0].toProductData().categories); assertEquals(12, out[0].scans)
        assertNull(out[0].toProductData().qualityNote)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, out[1].toProductData().qualityNote)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, out[2].toProductData().qualityNote)   // niespójny kcal (100 vs 40) zostaje, ale z ostrzeżeniem — nie jest odrzucany po cichu
    }

    @Test fun `stary plik bez kolumny quality - niespojna energia nadal odrzucana`() {
        val h = listOf("code", "product_name", "brands", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g").joinToString("\t")
        val (out, st) = parse(h, row("5900334025708", "Sok abc", "Tymbark", "en:poland", "300", "0", "0", "10"), row("5900334000781", "Sok def", "Tymbark", "en:poland", "40", "0", "0", "10"))
        assertEquals(1, out.size); assertEquals(1, st.skippedInconsistent); assertEquals(0, st.flagged)
        assertEquals(CommunityProduct.QUALITY_OK, out[0].quality)
    }

    @Test fun `ostrzezenie jakosci OFF idzie na koniec wynikow wyszukiwania`() {
        val flagged = ProductData(name = "Mleko", nutrients = Nutrients100(60.0, 3.0, 3.0, 5.0), source = ProductSource.OFF, qualityNote = DataQuality.NOTE_OFF_FLAGGED)
        val ok = ProductData(name = "Mleko", nutrients = Nutrients100(61.0, 3.0, 3.0, 5.0), source = ProductSource.OFF)
        val ranked = DataQuality.annotate(listOf(flagged, ok))
        assertEquals(listOf(ok.nutrients.kcal, flagged.nutrients.kcal), ranked.map { it.nutrients.kcal })
        assertTrue(DataQuality.suffix(ranked.last()).contains("dane niespójne w OFF"))
    }

    @Test fun `User-Agent bez adresu e-mail i w formie AppName slash Version`() {
        assertFalse(OffClient.USER_AGENT.contains("@")); assertTrue(OffClient.USER_AGENT.matches(Regex("""BioOS/\S+""")))
    }

    @Test fun `limit zapytan o kod - po wyczerpaniu zapytanie nie jest wysylane`() = runBlocking {
        assertEquals("limit poniżej oficjalnych 15/min", true, OffClient.BARCODE_MAX_PER_MINUTE < 15)
        val limiter = RateLimiter(1, 60_000L) { 0L }
        limiter.tryAcquire()                                     // slot zajęty
        val r = OffClient(barcodeLimiter = limiter).fetch("5900334000781")
        assertTrue(r.isFailure); assertTrue(r.exceptionOrNull() is OffRateLimitException)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("Limit zapytań"))
    }

    @Test fun `tekst zrzutu w O aplikacji - z metadanymi i bez`() {
        val t = offSnapshotText(mapOf("snapshot_date" to "2026-11-22", "hf_commit" to "32c2d405893ab1404ca8489465178966a090dcc5", "products_ok" to "21967", "products_dq" to "176", "products_inconsistent" to "839"))
        assertTrue(t, t.contains("2026-11-22") && t.contains("32c2d405") && t.contains("21967") && t.contains("1015"))
        assertTrue(offSnapshotText(emptyMap()).contains("brak informacji"))
        val partial = offSnapshotText(mapOf("snapshot_date" to "2026-11-22", "products_ok" to "5", "products_dq" to "0"))
        assertTrue(partial, partial.contains("5 produktów OK, — z ostrzeżeniem") && partial.contains("commit zrzutu —"))
    }

    @Test fun invalidOptionalValuesAreUnknownAndFlaggedInsteadOfNegativeOrInventedZero() {
        val cols = "$header\tsugars_100g\tsalt_100g\tsodium_100g"
        for (invalid in listOf("-0,003", "100.01", "NaN", "brak")) {
            val (items, stats) = parse(meta, cols,
                row("5900334000781", "Produkt kontrolny", "", "en:poland", "40", "0", "0", "10",
                    "", "", "0", "ok", invalid, invalid, invalid))
            assertEquals(invalid, 1, stats.kept)
            assertEquals(invalid, 1, stats.flagged)
            val item = items.single()
            assertNull(item.fiberG)
            assertNull(item.sugarsG)
            assertNull(item.saltG)
            assertNull(item.sodiumMg)
            assertEquals(DataQuality.NOTE_OFF_FLAGGED, item.toProductData().qualityNote)
        }
    }

    @Test fun v3RejectsInvalidNutritionCardEvenIfOtherFieldsAreAlsoInvalid() {
        for (invalid in listOf("-0,003", "100.01", "NaN", "brak")) {
            for (extra in listOf("0", invalid)) {
                val (items, stats) = parse(meta, "$header\tsugars_100g\tsalt_100g\tsodium_100g",
                    row("5900334000781", "Produkt kontrolny", "", "en:poland", "40", "0", "0", "10",
                        invalid, "", "0", "ok", extra, extra, extra))
                assertTrue(invalid, items.isEmpty())
                assertEquals(invalid, 0, stats.kept)
                assertEquals(invalid, 1, stats.skippedIncomplete)
            }
        }
    }

    @Test fun keepGoodValuesPriorFlagsAndMandatoryValidation() {
        val (items, stats) = parse(meta, "$header\tsugars_100g\tsalt_100g\tsodium_100g",
            row("5900334000781", "Z ostrzeżeniem", "", "en:poland", "40", "0", "0", "10",
                "0", "", "0", "dq", "8,5", "-1", "0,25"),
            row("5900334025708", "Brak pola", "", "en:poland", "40", "0", "0", "10",
                "", "", "0", "ok", "", "", ""),
            row("5900353700082", "Błędne makro", "", "en:poland", "40", "-1", "0", "10",
                "0", "", "0", "ok", "0", "0", "0"))
        assertEquals(2, stats.kept)
        assertEquals(1, stats.skippedIncomplete)
        assertEquals(1, stats.flagged)
        assertEquals("dq", items.first().quality)
        assertEquals(0.0, items.first().fiberG!!, 0.0)
        assertEquals(8.5, items.first().sugarsG!!, 0.0)
        assertNull(items.first().saltG)
        assertEquals(250.0, items.first().sodiumMg!!, 0.0)
        assertNull(items.last().fiberG)
        assertFalse(items.last().flagged)
    }

    @Test fun legacyFileStillRejectsInvalidFiberAndDoesNotSynthesizeQuality() {
        val (items, stats) = parse(header.substringBeforeLast('\t'),
            row("5900334000781", "Zły błonnik", "", "en:poland", "40", "0", "0", "10",
                "-0.003", "", "0"))
        assertTrue(items.isEmpty())
        assertEquals(1, stats.skippedIncomplete)
    }
}
