package com.bioos.domain.products

import com.bioos.data.products.MultiProductPhotoService
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
