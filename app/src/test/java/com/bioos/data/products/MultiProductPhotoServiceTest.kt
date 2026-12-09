package com.bioos.data.products

import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProductPhotoServiceTest {
    private val cottage = ProductData(
        id = 1L,
        name = "Serek wiejski lekki",
        brand = "Piątnica",
        nutrients = Nutrients100(kcal = 81.0, proteinG = 11.0, fatG = 3.0, carbsG = 2.4),
        source = ProductSource.OWN,
        confirmed = true
    )
    private val banana = ProductData(
        id = 0L, // pozycja referencyjna przed adopcją
        name = "Bananas, raw",
        nutrients = Nutrients100(kcal = 89.0, proteinG = 1.1, fatG = 0.3, carbsG = 22.8),
        source = ProductSource.USDA,
        confirmed = true
    )
    private val milk2 = ProductData(
        id = 2L,
        name = "Mleko 2%",
        nutrients = Nutrients100(kcal = 50.0, proteinG = 3.3, fatG = 2.0, carbsG = 4.8),
        source = ProductSource.OWN,
        confirmed = true
    )
    private val milk32 = ProductData(
        id = 3L,
        name = "Mleko 3,2%",
        nutrients = Nutrients100(kcal = 60.0, proteinG = 3.2, fatG = 3.2, carbsG = 4.7),
        source = ProductSource.OWN,
        confirmed = true
    )

    private val resolver = SharedResolver { phrase ->
        when (phrase.lowercase().trim()) {
            "serek wiejski lekki piątnica", "serek wiejski lekki" -> SharedResolution.Sure(cottage)
            "banan" -> SharedResolution.Sure(banana)
            "mleko" -> SharedResolution.Choose(listOf(milk2, milk32), "wybierz zawartość tłuszczu")
            "suplement testowy" -> SharedResolution.Excluded("pozycja wykluczona z produktów spożywczych")
            else -> SharedResolution.Unknown
        }
    }

    private val service = MultiProductPhotoService(
        resolver = resolver,
        adoptCandidate = { p -> if (p.id == 0L) p.copy(id = 99L) else p }
    )

    @Test fun `resolveDetectedItems dopasowuje pozycje z pustym polem ilosci oraz notatka fallbacku marki i obsluga wykluczen`() = runBlocking {
        val detected = listOf(
            DetectedPhotoItem(rawName = "Serek wiejski lekki", brand = "Piątnica", suggestedGrams = 200.0),
            DetectedPhotoItem(rawName = "Banan", brand = "NieznanaMarka", suggestedGrams = 120.0), // fallback po samej nazwie bez marki
            DetectedPhotoItem(rawName = "Mleko", brand = null, suggestedGrams = 250.0),
            DetectedPhotoItem(rawName = "Serek wiej...", brand = null, suggestedGrams = 150.0, partialRead = true),
            DetectedPhotoItem(rawName = "Suplement testowy", brand = null, suggestedGrams = null)
        )

        val drafts = service.resolveDetectedItems(detected)
        assertEquals(5, drafts.size)

        // 1. Serek wiejski lekki Piątnica -> MATCHED, pole ilości puste (wymaga świadomego wyboru użytkownika — Decyzja 41)
        assertEquals(MultiPhotoMatchStatus.MATCHED, drafts[0].status)
        assertEquals(cottage, drafts[0].selectedProduct)
        assertEquals("", drafts[0].gramsText)
        assertEquals(200.0, drafts[0].detected.suggestedGrams!!, 0.01)
        assertTrue(drafts[0].isProductMatched)
        assertFalse(drafts[0].isReadyToAdd)
        assertTrue(drafts[0].copy(gramsText = "200").isReadyToAdd)

        // 2. Banan NieznanaMarka -> fallback na "Banan" + adopcja (id = 99L) + widoczna notatka o dopasowaniu bez marki (D4)
        assertEquals(MultiPhotoMatchStatus.MATCHED, drafts[1].status)
        assertEquals(99L, drafts[1].selectedProduct?.id)
        assertEquals("dopasowano bez marki NieznanaMarka", drafts[1].note)

        // 3. Mleko -> AMBIGUOUS z dwoma kandydatami
        assertEquals(MultiPhotoMatchStatus.AMBIGUOUS, drafts[2].status)
        assertNull(drafts[2].selectedProduct)
        assertEquals(2, drafts[2].candidates.size)

        // 4. Częściowo odczytana nazwa "Serek wiej..." -> UNKNOWN do ręcznej poprawy
        assertEquals(MultiPhotoMatchStatus.UNKNOWN, drafts[3].status)
        assertNull(drafts[3].selectedProduct)
        assertTrue(drafts[3].detected.partialRead)

        // 5. Wykluczona pozycja -> EXCLUDED i odznaczona z zapisu
        assertEquals(MultiPhotoMatchStatus.EXCLUDED, drafts[4].status)
        assertFalse(drafts[4].included)
        assertEquals("Pominięto (pozycja wykluczona z produktów spożywczych). Możesz zmienić frazę lub odznaczyć.", drafts[4].note)

        // Po ręcznym poprawieniu nazwy przez użytkownika na "Serek wiejski lekki" i kliknięciu "Dopasuj" (D3: partialRead znika):
        val rematched = service.rematchItem(drafts[3], "Serek wiejski lekki")
        assertEquals(MultiPhotoMatchStatus.MATCHED, rematched.status)
        assertEquals(cottage, rematched.selectedProduct)
        assertFalse(rematched.detected.partialRead)
        assertTrue(rematched.copy(gramsText = "150").isReadyToAdd)

        // Wybór kandydata dla mleka (+ test adopcji kandydata z id=0L):
        val chosenMilk = service.selectCandidate(drafts[2], milk2)
        assertEquals(MultiPhotoMatchStatus.MATCHED, chosenMilk.status)
        assertEquals(milk2, chosenMilk.selectedProduct)
        assertTrue(chosenMilk.copy(gramsText = "250").isReadyToAdd)

        val chosenAdopted = service.selectCandidate(drafts[2], banana)
        assertEquals(99L, chosenAdopted.selectedProduct?.id)
    }
}
