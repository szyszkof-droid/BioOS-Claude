package com.bioos.domain.products

import com.bioos.data.db.ProductEntity
import com.bioos.data.products.MultiProductPhotoService
import com.bioos.data.products.PickerHit
import com.bioos.data.products.ProductMapper
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase8MultiPhotoAndOffTest {

    @Test
    fun `Wazne 1 stripPackagingNoise usuwa dopiski z etykiety bez ruszania procentow tluszczu i nazwy`() {
        assertEquals(
            "Śmietana 18% Piątnica",
            MultiProductPhotoService.stripPackagingNoise("Śmietana 18% do zupy Piątnica")
        )
        assertEquals(
            "Ser Złoty Mazur Mlekpol",
            MultiProductPhotoService.stripPackagingNoise("Ser Złoty Mazur w plastrach Mlekpol")
        )
        assertEquals(
            "Ser Gouda",
            MultiProductPhotoService.stripPackagingNoise("Ser Gouda krojony w plastrach")
        )
        assertEquals(
            "Serek wiejski lekki 3%",
            MultiProductPhotoService.stripPackagingNoise("Serek wiejski lekki 3% w kubku")
        )
    }

    @Test
    fun `Wazne 1 dopasowanie z uproszczeniem etykiety i fallbackiem katalogu przed UNKNOWN`() = runBlocking {
        val cream18 = ProductData(
            id = 10L,
            name = "Śmietana 18%",
            brand = "Piątnica",
            nutrients = Nutrients100(186.0, 2.5, 18.0, 3.6),
            source = ProductSource.OWN,
            confirmed = true
        )
        val mazurGood = ProductData(
            id = 0L,
            name = "Złoty Mazur",
            brand = "Mlekpol",
            nutrients = Nutrients100(347.0, 26.0, 27.0, 0.0),
            source = ProductSource.OFF,
            confirmed = false,
            qualityNote = null
        )
        val mazurFlaggedDup = ProductData(
            id = 0L,
            name = "Ser złoty mazur",
            brand = "Mlekpol",
            nutrients = Nutrients100(347.0, 26.0, 27.0, 17.0),
            source = ProductSource.OFF,
            confirmed = false,
            qualityNote = DataQuality.NOTE_OFF_FLAGGED
        )
        val mazurLight = ProductData(
            id = 0L,
            name = "Ser Złoty Mazur lekki",
            brand = "Mlekpol",
            nutrients = Nutrients100(270.0, 28.0, 17.0, 1.0),
            source = ProductSource.OFF,
            confirmed = false,
            qualityNote = null
        )

        val resolver = SharedResolver { phrase ->
            when (phrase.lowercase().trim()) {
                "śmietana 18% piątnica", "śmietana 18%" -> SharedResolution.Sure(cream18)
                else -> SharedResolution.Unknown
            }
        }
        val service = MultiProductPhotoService(
            resolver = resolver,
            adoptCandidate = { p -> if (p.id == 0L) p.copy(id = 77L) else p },
            searchFallback = { q ->
                if (q.lowercase().contains("mazur")) listOf(mazurFlaggedDup, mazurGood, mazurLight)
                else emptyList()
            }
        )

        val drafts = service.resolveDetectedItems(
            listOf(
                DetectedPhotoItem(rawName = "Śmietana 18% do zupy", brand = "Piątnica", suggestedGrams = 200.0),
                DetectedPhotoItem(rawName = "Ser Złoty Mazur w plastrach", brand = "Mlekpol", suggestedGrams = 150.0)
            )
        )

        // 1. Śmietana 18% do zupy Piątnica -> dopasowana po oczyszczeniu z „do zupy”
        assertEquals(MultiPhotoMatchStatus.MATCHED, drafts[0].status)
        assertEquals(cream18, drafts[0].selectedProduct)
        assertTrue(drafts[0].note.orEmpty().contains("uproszczeniu"))

        // 2. Ser Złoty Mazur w plastrach -> AMBIGUOUS z kandydatami z fallbacku, spójny przed oflagowanym, zdeduplikowany
        assertEquals(MultiPhotoMatchStatus.AMBIGUOUS, drafts[1].status)
        assertNull(drafts[1].selectedProduct)
        assertEquals(2, drafts[1].candidates.size)
        assertEquals("Złoty Mazur", drafts[1].candidates[0].name)
        assertNull(drafts[1].candidates[0].qualityNote)

        // Ręczny rematch z dopiskiem również korzysta z uproszczenia
        val manual = MultiPhotoDraftItem(
            id = 99,
            detected = DetectedPhotoItem(rawName = "", brand = null, suggestedGrams = null),
            editedPhrase = "Śmietana 18% do zupy Piątnica",
            gramsText = "",
            status = MultiPhotoMatchStatus.UNKNOWN
        )
        val rematched = service.rematchItem(manual, "Śmietana 18% do zupy Piątnica")
        assertEquals(MultiPhotoMatchStatus.MATCHED, rematched.status)
        assertEquals(cream18, rematched.selectedProduct)
    }

    @Test
    fun `Wazne 2 parseVisionJson odrzuca gramature gdy grams_confidence to low lub niska`() {
        val json = """
            {
              "items": [
                {"name": "Majonez", "brand": "Winiary", "grams": 400, "grams_confidence": "high", "partial": false},
                {"name": "Jogurt naturalny", "brand": "Bakoma", "grams": 300, "grams_confidence": "low", "partial": false},
                {"name": "Śmietana 18%", "brand": "Piątnica", "grams": 200, "grams_confidence": "niska", "partial": false},
                {"name": "Kefir", "brand": "Krasnystaw", "grams": 420, "partial": false}
              ]
            }
        """.trimIndent()

        val parsed = MultiProductPhotoParser.parseVisionJson(json)
        assertEquals(4, parsed.size)
        assertEquals(400.0, parsed[0].suggestedGrams!!, 0.01)
        assertNull(parsed[1].suggestedGrams)
        assertNull(parsed[2].suggestedGrams)
        assertEquals(420.0, parsed[3].suggestedGrams!!, 0.01)
    }

    @Test
    fun `Wazne 3 onlineOffQualityNote i OffParser oznaczaja niespojne makro z OFF a przepuszczaja poprawne produkty`() {
        // Ser złoty mazur (Mlekpol) z realnego testu: 347 kcal, B 26, T 27, W 17 -> 4*26+9*27+4*17 = 415 kcal (różnica 68 > 15%)
        val badMazurJson = """
            {"status":1,"product":{"product_name_pl":"Ser złoty mazur","brands":"Mlekpol",
             "nutriments":{"energy-kcal_100g":347,"proteins_100g":26,"fat_100g":27,"carbohydrates_100g":17}}}
        """.trimIndent()
        val parsedBad = OffParser.parse("5900820001234", badMazurJson) as OffResult.Found
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, parsedBad.product.qualityNote)

        // Poprawny ser żółty: 347 kcal, B 26, T 27, W 0 -> calc = 347 kcal
        val goodCheese = Nutrients100(kcal = 347.0, proteinG = 26.0, fatG = 27.0, carbsG = 0.0)
        assertNull(DataQuality.onlineOffQualityNote(goodCheese))

        // Chleb żytni bogaty w błonnik (2 kcal/g dla błonnika zamiast 4): B 6, T 1.5, W 46 (w tym błonnik 9) -> 24+13.5+148+18 = 203.5 kcal
        val ryeBread = Nutrients100(kcal = 205.0, proteinG = 6.0, fatG = 1.5, carbsG = 46.0, fiberG = 9.0)
        assertNull(DataQuality.onlineOffQualityNote(ryeBread))

        // Suma makro > 102 g/100 g -> oflagowane
        val overHundred = Nutrients100(kcal = 460.0, proteinG = 35.0, fatG = 35.0, carbsG = 35.0)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, DataQuality.onlineOffQualityNote(overHundred))
    }

    @Test
    fun `Drobne 9 deduplikacja markowych wariantow OFF i pierwszenstwo spojnych wynikow w ProductPickerController`() = runBlocking {
        val mazurFlagged = ProductData(
            id = 0L,
            name = "Ser złoty mazur",
            brand = "Mlekpol",
            barcode = "5900001",
            nutrients = Nutrients100(347.0, 26.0, 27.0, 17.0),
            source = ProductSource.OFF,
            confirmed = false,
            qualityNote = DataQuality.NOTE_OFF_FLAGGED
        )
        val mazurConsistent = ProductData(
            id = 0L,
            name = "Złoty mazur",
            brand = "Mlekpol",
            barcode = "5900002",
            nutrients = Nutrients100(347.0, 26.0, 27.0, 0.0),
            source = ProductSource.OFF,
            confirmed = false,
            qualityNote = null
        )

        // Ta sama sygnatura dla „Ser złoty mazur (Mlekpol)” i „Złoty mazur (Mlekpol)” przy 347 kcal
        assertEquals(
            ProductPickerController.dedupSignature(mazurFlagged),
            ProductPickerController.dedupSignature(mazurConsistent)
        )
        assertEquals(0, ProductPickerController.hitTrustRank(mazurFlagged))
        assertEquals(1, ProductPickerController.hitTrustRank(mazurConsistent))

        val cat = Kit.FakeCatalog(mutableListOf())
        cat.online = true
        cat.webResults["zloty mazur"] = OnlineLookup.Hits(
            listOf(mazurFlagged, mazurConsistent),
            "Dane: Open Food Facts"
        )
        val controller = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        controller.open("Szukaj")
        controller.setQuery("zloty mazur")
        controller.searchOnline()

        assertEquals(1, controller.state.value.hits.size)
        val winner = controller.state.value.hits.single()
        assertEquals("Złoty mazur", winner.product.name)
        assertNull(winner.product.qualityNote)
        assertNotNull(mazurFlagged.qualityNote)
    }

    @Test
    fun `8b P2-1 niemal identyczne warianty jogurtu dopasowuja sie automatycznie a rozne mleka zostaja AMBIGUOUS`() = runBlocking {
        val jogurt62 = ProductData(
            id = 21L,
            name = "Jogurt naturalny",
            brand = "Carrefour Extra",
            barcode = "590111",
            nutrients = Nutrients100(62.0, 3.8, 3.0, 4.9),
            source = ProductSource.OFF,
            confirmed = false
        )
        val jogurt622 = ProductData(
            id = 22L,
            name = "Jogurt naturalny",
            brand = "Carrefour Extra",
            barcode = "590112",
            nutrients = Nutrients100(62.2, 3.9, 3.0, 4.8),
            source = ProductSource.OFF,
            confirmed = false
        )
        val mleko2 = ProductData(
            id = 23L,
            name = "Mleko 2%",
            brand = "Łaciate",
            nutrients = Nutrients100(50.0, 3.3, 2.0, 4.8),
            source = ProductSource.OWN,
            confirmed = true
        )
        val mleko32 = ProductData(
            id = 24L,
            name = "Mleko 3,2%",
            brand = "Łaciate",
            nutrients = Nutrients100(60.0, 3.2, 3.2, 4.7),
            source = ProductSource.OWN,
            confirmed = true
        )

        val resolver = SharedResolver { phrase ->
            when {
                phrase.lowercase().contains("jogurt") -> SharedResolution.Choose(listOf(jogurt62, jogurt622))
                phrase.lowercase().contains("mleko") -> SharedResolution.Choose(listOf(mleko2, mleko32))
                else -> SharedResolution.Unknown
            }
        }
        val service = MultiProductPhotoService(resolver = resolver)
        val drafts = service.resolveDetectedItems(
            listOf(
                DetectedPhotoItem(rawName = "Jogurt naturalny", brand = "Carrefour Extra", suggestedGrams = 250.0),
                DetectedPhotoItem(rawName = "Mleko", brand = "Łaciate", suggestedGrams = null)
            )
        )

        // Jogurt 62 vs 62,2 kcal -> auto-dopasowany (MATCHED), z zachowaniem obu wariantów do ewentualnego przełączenia
        assertEquals(MultiPhotoMatchStatus.MATCHED, drafts[0].status)
        assertNotNull(drafts[0].selectedProduct)
        assertEquals(2, drafts[0].candidates.size)

        // Mleko 50 vs 60 kcal (różnica 10 kcal > 2%) -> nadal AMBIGUOUS
        assertEquals(MultiPhotoMatchStatus.AMBIGUOUS, drafts[1].status)
        assertNull(drafts[1].selectedProduct)
        assertEquals(2, drafts[1].candidates.size)
    }

    @Test
    fun `8b P2-2 fallback odrzuca szumowe trafienia typu Kakao Creme i Krem orzechowy dla Kawa Nescafe Crema`() = runBlocking {
        val kakaoCreme = ProductData(
            id = 0L,
            name = "Kakao Creme",
            brand = "Kaufland",
            nutrients = Nutrients100(540.0, 6.0, 32.0, 56.0),
            source = ProductSource.OFF,
            confirmed = false
        )
        val nutCreamShort = ProductData(
            id = 0L,
            name = "Krem orzechowy",
            brand = "Go On",
            nutrients = Nutrients100(560.0, 8.0, 36.0, 50.0),
            source = ProductSource.OFF,
            confirmed = false
        )
        val nutCreamChunks = ProductData(
            id = 0L,
            name = "Krem orzechowy z kawałkami orzechów",
            brand = "Go on",
            nutrients = Nutrients100(590.0, 26.0, 48.0, 14.0),
            source = ProductSource.OFF,
            confirmed = false
        )
        val peanutCreamChunks = ProductData(
            id = 0L,
            name = "Krem z orzechów ziemnych z kawałkami",
            brand = "Go Vege",
            nutrients = Nutrients100(595.0, 26.0, 49.0, 12.0),
            source = ProductSource.OFF,
            confirmed = false
        )
        val nescafeCremaNestle = ProductData(
            id = 0L,
            name = "Nescafé Crema",
            brand = "Nestlé",
            nutrients = Nutrients100(296.0, 14.0, 0.2, 41.0),
            source = ProductSource.OFF,
            confirmed = false
        )

        // Regresja: „kawa” (rdzeń 4 znaki) NIE może dopasować się jako prefiks do „kawałkami” („kawalk”)
        for (brand in listOf("Nescafe", null)) {
            assertFalse(MultiProductPhotoService.isRelevantFallbackCandidate("Kawa Nescafe Crema", brand, kakaoCreme))
            assertFalse(MultiProductPhotoService.isRelevantFallbackCandidate("Kawa Nescafe Crema", brand, nutCreamShort))
            assertFalse(MultiProductPhotoService.isRelevantFallbackCandidate("Kawa Nescafe Crema", brand, nutCreamChunks))
            assertFalse(MultiProductPhotoService.isRelevantFallbackCandidate("Kawa Nescafe Crema", brand, peanutCreamChunks))
            assertTrue(MultiProductPhotoService.isRelevantFallbackCandidate("Kawa Nescafe Crema", brand, nescafeCremaNestle))
        }

        // Gdy fallback zwraca miks kremów z kawałkami i właściwej Nescafé Crema, zostaje wyłącznie Nescafé Crema
        val serviceWithMix = MultiProductPhotoService(
            resolver = SharedResolver { SharedResolution.Unknown },
            searchFallback = { listOf(nutCreamChunks, peanutCreamChunks, kakaoCreme, nescafeCremaNestle) }
        )
        val manualNescafe = MultiPhotoDraftItem(
            id = 1,
            detected = DetectedPhotoItem(rawName = "Kawa Nescafe Crema", brand = null, suggestedGrams = null),
            editedPhrase = "Kawa Nescafe Crema",
            gramsText = "",
            status = MultiPhotoMatchStatus.UNKNOWN
        )
        val rematched = serviceWithMix.rematchItem(manualNescafe, "Kawa Nescafe Crema")
        assertEquals(MultiPhotoMatchStatus.AMBIGUOUS, rematched.status)
        assertEquals(listOf("Nescafé Crema"), rematched.candidates.map { it.name })

        // Gdy fallback zwraca wyłącznie szum, pozycja zostaje UNKNOWN zamiast pokazywać kremy orzechowe
        val serviceNoiseOnly = MultiProductPhotoService(
            resolver = SharedResolver { SharedResolution.Unknown },
            searchFallback = { listOf(kakaoCreme, nutCreamShort, nutCreamChunks, peanutCreamChunks) }
        )
        val resNoise = serviceNoiseOnly.resolveDetectedItems(
            listOf(DetectedPhotoItem(rawName = "Kawa Nescafe Crema", brand = null, suggestedGrams = null))
        )
        assertEquals(MultiPhotoMatchStatus.UNKNOWN, resNoise.single().status)
        assertTrue(resNoise.single().candidates.isEmpty())
    }

    @Test
    fun `8b P2-4 wsteczna kontrola spojnosci OFF flaguje juz zapisane niepotwierdzone produkty z Room i znika po potwierdzeniu`() {
        val savedBeforePhase8 = ProductEntity(
            id = 42L,
            name = "Ser złoty mazur",
            brand = "Mlekpol",
            barcode = "5900820001234",
            kcal100 = 347.0,
            protein100 = 26.0,
            fat100 = 27.0,
            carbs100 = 17.0,
            fiber100 = null,
            sodiumMg100 = null,
            potassiumMg100 = null,
            magnesiumMg100 = null,
            zincMg100 = null,
            seleniumMcg100 = null,
            vitaminDIu100 = null,
            omega3Mg100 = null,
            source = ProductSource.OFF,
            confirmed = false,
            createdAtMs = 1L,
            updatedAtMs = 1L
        )

        val mapped = ProductMapper.toData(savedBeforePhase8)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, mapped.qualityNote)
        assertTrue(ProductCardModel.tags(mapped).any { it.text == DataQuality.NOTE_OFF_FLAGGED && it.tone == TagTone.DANGER })
        assertTrue(PickerHit(mapped, "własne produkty").flags.any { it.contains(DataQuality.NOTE_OFF_FLAGGED) })
        assertEquals(0, ProductPickerController.hitTrustRank(mapped))

        // Nawet ProductData bez ustawionego pola qualityNote dostaje wsteczną flagę w effectiveQualityNote
        val rawUnflagged = mapped.copy(qualityNote = null)
        assertEquals(DataQuality.NOTE_OFF_FLAGGED, DataQuality.effectiveQualityNote(rawUnflagged))
        assertTrue(ProductCardModel.tags(rawUnflagged).any { it.text == DataQuality.NOTE_OFF_FLAGGED })

        // Po potwierdzeniu przez użytkownika lub zmianie źródła na OWN ostrzeżenie znika
        val confirmed = ProductMapper.toData(savedBeforePhase8.copy(confirmed = true))
        assertNull(confirmed.qualityNote)
        assertNull(DataQuality.effectiveQualityNote(confirmed))
    }
}
