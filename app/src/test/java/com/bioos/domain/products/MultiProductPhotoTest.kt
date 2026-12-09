package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun `parseVisionJson usuwa duplikaty i odrzuca puste nazwy lub gramature poza zakresem`() {
        val raw = """
            [
              {"name": "Mleko 2%", "brand": "Łaciate", "grams": 250},
              {"name": "mleko 2%", "brand": "łaciate", "grams": 300},
              {"name": " ", "brand": "X", "grams": 100},
              {"name": "Twaróg chudy", "brand": null, "grams": 99999}
            ]
        """.trimIndent()

        val parsed = MultiProductPhotoParser.parseVisionJson(raw)
        assertEquals(2, parsed.size)
        assertEquals("Mleko 2%", parsed[0].rawName)
        assertEquals("Twaróg chudy", parsed[1].rawName)
        assertNull(parsed[1].suggestedGrams) // 99999 g odrzucone -> null (domyślne 100 g w formularzu)
    }

    @Test fun `readyToSave filtruje tylko zaznaczone i dopasowane pozycje z poprawna gramatura`() {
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
