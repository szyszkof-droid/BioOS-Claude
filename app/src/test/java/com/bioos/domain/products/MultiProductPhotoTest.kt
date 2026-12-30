package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProductPhotoTest {
    private val skyr = ProductData(
        id = 10L,
        name = "Skyr naturalny",
        brand = "Piątnica",
        nutrients = Nutrients100(kcal = 64.0, proteinG = 12.0, fatG = 0.0, carbsG = 4.1),
        source = ProductSource.OWN,
        confirmed = true
    )

    private val sachet = ProductData(
        id = 11L,
        name = "Elektrolity",
        brand = "Plusssz",
        nutrients = Nutrients100(kcal = 18.0, proteinG = 0.0, fatG = 0.0, carbsG = 4.2),
        source = ProductSource.OWN,
        confirmed = true,
        portionBased = true,
        portionLabel = "1 saszetka"
    )

    @Test fun `parseVisionJson odczytuje obiekt items z blokow markdown i normalizuje gramature`() {
        val raw = """
            ```json
            {
              "items": [
                {"name": "Serek wiejski lekki", "brand": "Piątnica", "grams": 200, "partial": false},
                {"name": "Skyr nat...", "brand": null, "grams": "150", "partial": true},
                {"name": "Banan", "brand": "", "grams": null, "partial": false}
              ]
            }
            ```
        """.trimIndent()

        val parsed = MultiProductPhotoParser.parseVisionJson(raw)
        assertEquals(3, parsed.size)

        assertEquals("Serek wiejski lekki", parsed[0].rawName)
        assertEquals("Piątnica", parsed[0].brand)
        assertEquals(200.0, parsed[0].suggestedGrams!!, 0.01)
        assertFalse(parsed[0].partialRead)
        assertEquals("Serek wiejski lekki Piątnica", parsed[0].queryPhrase)

        assertEquals("Skyr nat...", parsed[1].rawName)
        assertNull(parsed[1].brand)
        assertEquals(150.0, parsed[1].suggestedGrams!!, 0.01)
        assertTrue(parsed[1].partialRead)

        assertEquals("Banan", parsed[2].rawName)
        assertNull(parsed[2].suggestedGrams)
    }

    @Test fun `parseVisionJson zachowuje opakowania i odrzuca puste nazwy lub gramature poza zakresem`() {
        val raw = """
            [
              {"name": "Mleko 2%", "brand": "Łaciate", "grams": 250},
              {"name": "mleko 2%", "brand": "łaciate", "grams": 300},
              {"name": " ", "brand": "X", "grams": 100},
              {"name": "Twaróg chudy", "brand": null, "grams": 99999}
            ]
        """.trimIndent()

        val parsed = MultiProductPhotoParser.parseVisionJson(raw)
        assertEquals(3, parsed.size)
        assertEquals("Mleko 2%", parsed[0].rawName)
        assertEquals("mleko 2%", parsed[1].rawName)
        assertEquals(listOf(250.0, 300.0), parsed.take(2).map { it.suggestedGrams })
        assertEquals(listOf("Łaciate", "łaciate"), parsed.take(2).map { it.brand })
        assertEquals("Twaróg chudy", parsed[2].rawName)
        assertNull(parsed[2].suggestedGrams) // 99999 g odrzucone -> null (brak sugestii opakowania)
    }

    @Test fun `domyslne puste pole ilosci nie jest gotowe do zapisu dopoki uzytkownik nie poda ilosci`() {
        val itemEmptyGrams = MultiPhotoDraftItem(
            id = 1,
            detected = DetectedPhotoItem("Skyr naturalny", "Piątnica", 150.0),
            editedPhrase = "Skyr naturalny Piątnica",
            status = MultiPhotoMatchStatus.MATCHED,
            selectedProduct = skyr,
            included = true
        )
        assertEquals("", itemEmptyGrams.gramsText)
        assertTrue(itemEmptyGrams.isProductMatched)
        assertFalse(itemEmptyGrams.isReadyToAdd)
        assertNull(itemEmptyGrams.toDiaryDecision())
        assertTrue(MultiProductPhotoParser.readyToSave(listOf(itemEmptyGrams)).isEmpty())
        assertTrue(MultiProductPhotoParser.readyEntries(listOf(itemEmptyGrams)).isEmpty())

        val itemFilled = itemEmptyGrams.copy(gramsText = "150")
        assertTrue(itemFilled.isReadyToAdd)
        assertEquals(DiaryDecision.Ready(grams = 150.0, portions = null), itemFilled.toDiaryDecision())
    }

    @Test fun `produkt liczony w porcjach parsuje porcje i tworzy DiaryDecision z portions zamiast gramow`() {
        val portionItem = MultiPhotoDraftItem(
            id = 1,
            detected = DetectedPhotoItem("Elektrolity", "Plusssz", null),
            editedPhrase = "Elektrolity Plusssz",
            gramsText = "1,5",
            status = MultiPhotoMatchStatus.MATCHED,
            selectedProduct = sachet,
            included = true
        )
        assertNull(portionItem.parsedGrams())
        assertEquals(1.5, portionItem.parsedPortions()!!, 0.01)
        assertTrue(portionItem.isReadyToAdd)

        val decision = portionItem.toDiaryDecision()
        assertNotNull(decision)
        assertNull(decision!!.grams)
        assertEquals(1.5, decision.portions!!, 0.01)

        val entries = MultiProductPhotoParser.readyEntries(listOf(portionItem))
        assertEquals(1, entries.size)
        assertEquals(1, entries[0].itemId)
        assertEquals(sachet, entries[0].product)
        assertEquals(1.5, entries[0].decision.portions!!, 0.01)
    }

    @Test fun `readyToSave filtruje tylko zaznaczone i dopasowane pozycje z podana gramatura`() {
        val itemReady = MultiPhotoDraftItem(
            id = 1,
            detected = DetectedPhotoItem("Skyr naturalny", "Piątnica", 150.0),
            editedPhrase = "Skyr naturalny Piątnica",
            gramsText = "150",
            status = MultiPhotoMatchStatus.MATCHED,
            selectedProduct = skyr,
            included = true
        )
        val itemUnknown = MultiPhotoDraftItem(
            id = 2,
            detected = DetectedPhotoItem("Nierozpoznany napis", null, 100.0, partialRead = true),
            editedPhrase = "Nierozpoznany napis",
            gramsText = "100",
            status = MultiPhotoMatchStatus.UNKNOWN,
            selectedProduct = null,
            included = true
        )
        val itemUnchecked = itemReady.copy(id = 3, included = false)

        val ready = MultiProductPhotoParser.readyToSave(listOf(itemReady, itemUnknown, itemUnchecked))
        assertEquals(1, ready.size)
        assertEquals(skyr, ready[0].first)
        assertEquals(150.0, ready[0].second, 0.01)
    }
}
