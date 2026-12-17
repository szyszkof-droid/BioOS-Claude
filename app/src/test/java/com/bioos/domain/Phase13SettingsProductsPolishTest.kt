package com.bioos.domain

import com.bioos.core.ai.AiDataCatalog
import com.bioos.core.config.AiProvider
import com.bioos.data.export.JournalCsv
import com.bioos.domain.micro.ProductsFile
import com.bioos.domain.micro.ProductsLicenses
import com.bioos.domain.products.CardTag
import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductCardModel
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.ProductValidation
import com.bioos.domain.products.TagTone
import com.bioos.ui.about.offSnapshotDisplayText
import com.bioos.ui.newui.friendlyPolishVoiceLabel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Testy regresyjne dla Etapu 13 (polishing Ustawień i Produktów — Ważne 1–4 + Drobne). */
class Phase13SettingsProductsPolishTest {

    @Test fun `AiDataCatalog opisuje STT w Kuchni i wszystkie sciezki wysylania danych do AI`() {
        val allText = AiDataCatalog.FEATURES.joinToString("\n") { f ->
            (listOf(f.title, f.trigger) + f.sent).joinToString(" ")
        }
        assertFalse("Kuchnia nie nagrywa wyłącznie lokalnie bez wysyłki audio", allText.contains("nagrywanie odbywa się lokalnie w aplikacji"))
        assertTrue("Kuchnia informuje o wysyłce audio do STT (Gemini / Groq Whisper)", allText.contains("Groq Whisper") && allText.contains("STT"))
        assertTrue("Katalog zawiera zdjęcia etykiety produktu", allText.contains("etykiety"))
        assertTrue("Katalog zawiera import przepisu z linku URL i tłumaczenie", allText.contains("URL") && allText.contains("tłumaczeni"))
        assertTrue("Katalog zawiera szacowanie produktu / wagi sztuki / mikroelementów", allText.contains("Oszacuj AI") && allText.contains("mikroelementów"))
        assertTrue("Katalog zawiera propozycje przepisów w Kuchni", allText.contains("propozycję przepisu") || allText.contains("propozycjach przepisów"))
    }

    @Test fun `produkt wlasny z niespojnymi kcal wzgledem makro dostaje ostrzezenie przed zapisem i znacznik na karcie`() {
        val badNutrients = Nutrients100(kcal = 500.0, proteinG = 10.0, fatG = 5.0, carbsG = 20.0)
        val check = ProductValidation.check("Testowy baton", badNutrients)
        assertTrue("walidacja nie blokuje twardo, lecz zwraca ostrzeżenie", check.ok && check.warnings.isNotEmpty())

        val saved = ProductData(
            id = 42L,
            name = "Testowy baton",
            brand = null,
            barcode = null,
            aliases = emptyList(),
            nutrients = badNutrients,
            source = ProductSource.OWN,
            confirmed = true
        )
        assertEquals(DataQuality.NOTE_ATWATER, DataQuality.effectiveQualityNote(saved))
        assertTrue(ProductCardModel.needsAttention(saved))
        assertTrue(ProductCardModel.tags(saved).contains(CardTag(DataQuality.NOTE_ATWATER, TagTone.DANGER)))
    }

    @Test fun `bazy referencyjne z alkoholem (USDA, Matvaretabellen, CIQUAL) nie dostaja falszywego znacznika Atwatera`() {
        val redWine = Nutrients100(kcal = 85.0, proteinG = 0.1, fatG = 0.0, carbsG = 2.6)
        listOf(ProductSource.USDA, ProductSource.MATVARE, ProductSource.CIQUAL).forEach { src ->
            val ref = ProductData(
                id = 0L,
                name = "Wino czerwone",
                brand = null,
                barcode = null,
                aliases = emptyList(),
                nutrients = redWine,
                source = src,
                confirmed = true
            )
            assertEquals("źródło referencyjne $src nie dostaje znacznika Atwatera", null, DataQuality.effectiveQualityNote(ref))
            assertFalse("źródło referencyjne $src nie wymaga uwagi", ProductCardModel.needsAttention(ref))
        }
    }

    @Test fun `Groq nie zawiera twierdzen o darmowym planie`() {
        assertEquals("Groq", AiProvider.GROQ.displayName)
        assertFalse(AiProvider.GROQ.displayName.contains("Darmowy", ignoreCase = true))
    }

    @Test fun `eksport CSV ma nazwe pliku z data`() {
        val d = LocalDate.of(2026, 12, 17)
        assertEquals("bioos_dieta_dziennik_20261217.csv", JournalCsv.MEALS.datedFileName(d))
        assertEquals("bioos_trening_serie_20261217.csv", JournalCsv.TRAINING.datedFileName(d))
        assertEquals("bioos_pomiary_ciala_20261217.csv", JournalCsv.BODY.datedFileName(d))
    }

    @Test fun `eksport bazy produktow zawiera licencje Matvaretabellen i CIQUAL CC BY 4`() {
        val sources = ProductsLicenses.entries.map { it.first }
        assertTrue(sources.any { it.contains("Matvaretabellen") })
        assertTrue(sources.any { it.contains("CIQUAL") })
        val encoded = JSONObject(ProductsFile.encode(emptyList(), dbVersion = 1, exportedAtMs = 1L))
        val licenses = encoded.getJSONArray("licenses")
        val licenseNames = (0 until licenses.length()).map { licenses.getJSONObject(it).getString("source") }
        assertTrue(licenseNames.any { it.contains("Matvaretabellen") })
        assertTrue(licenseNames.any { it.contains("CIQUAL") })
    }

    @Test fun `friendlyPolishVoiceLabel zamienia techniczny identyfikator TTS na czytelna etykiete`() {
        val local = friendlyPolishVoiceLabel("pl-pl-x-oda-local", 1)
        assertTrue(local, local.contains("Głos polski #1") && local.contains("offline") && local.contains("ODA"))
        assertFalse(local, local.contains("pl-pl-x-"))
        val net = friendlyPolishVoiceLabel("pl-pl-x-jmk-network")
        assertTrue(net, net.contains("sieciowy") && net.contains("JMK"))
    }

    @Test fun `offSnapshotDisplayText formatuje date po polsku i wyjasnia roznice liczby delta OFF`() {
        val meta = mapOf(
            "snapshot_date" to "2026-11-22",
            "hf_commit" to "32c2d405893ab1404ca8489465178966a090dcc5",
            "products_ok" to "21967",
            "products_dq" to "176",
            "products_inconsistent" to "839"
        )
        val txt = offSnapshotDisplayText(meta, liveCount = 23601)
        assertTrue(txt, txt.contains("22.11.2026"))
        assertFalse(txt, txt.contains("2026-11-22"))
        assertTrue(txt, txt.contains("22982") && txt.contains("23601") && txt.contains("delta OFF"))
    }

    @Test fun `CIQUAL_NOTICE zawiera polskie znaki i nie zawiera notatki roboczej`() {
        val notice = File("src/main/assets/CIQUAL_NOTICE.txt").readText(Charsets.UTF_8)
        assertNotNull(notice)
        assertTrue(notice.contains("Źródło:"))
        assertTrue(notice.contains("Właściciel:"))
        assertFalse("brak notatki roboczej", notice.contains("do potwierdzenia ze strony ANSES"))
    }
}
