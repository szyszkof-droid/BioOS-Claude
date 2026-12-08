package com.bioos.domain.products

import com.bioos.data.products.LookupResult
import com.bioos.data.products.ScanView
import com.bioos.domain.ingredients.TypicalOffAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Reguły karty wyniku skanera (2f1): „OFF !”, ostrzeżenie 108 tą samą funkcją, chip porcji, ilość z jednostkami, mapowanie wyniku wyszukiwania. */
class ScannerRulesTest {
    private val set = TypicalOffAsset.parse(File("src/main/assets/typical_off.tsv").readLines(Charsets.UTF_8).asSequence())
    private fun p(name: String = "Mleko", kcal: Double = 60.0, source: String = ProductSource.OFF, confirmed: Boolean = false, piece: Double? = null, portion: Boolean = false) =
        ProductData(1, name, "Łaciate", "5900820000554", emptyList(), Nutrients100(kcal, 3.0, 3.0, 5.0), source, confirmed, pieceWeightG = piece, portionBased = portion, portionLabel = if (portion) "1 saszetka" else null)

    @Test fun `niepotwierdzony OFF ma znacznik OFF wykrzyknik, potwierdzony nie`() {
        assertEquals("OFF !", ScannerRules.tags(p()).first().text)
        assertTrue(ScannerRules.tags(p(confirmed = true)).none { it.text == "OFF !" })
    }

    @Test fun `ostrzezenie o odchyleniu ta sama funkcja i progi - mleko w proszku 499 vs ok 50`() {
        assertEquals("odbiega od typowej: 499 vs ok. 50 kcal/100 g", ScannerRules.deviationNote(p("Łaciate mleko", 499.0), set))
        assertNull(ScannerRules.deviationNote(p("Mleko 2%", 50.0), set))
        assertNull(ScannerRules.deviationNote(p("Łaciate mleko", 499.0, confirmed = true), set))
    }

    @Test fun `chip porcji tylko z waga sztuki i nie dla produktow porcjowych`() {
        assertEquals("1 porcja (55 g)", ScannerRules.portionChip(p(piece = 55.0))!!.label)
        assertNull(ScannerRules.portionChip(p()))
        assertNull(ScannerRules.portionChip(p(piece = 55.0, portion = true)))
    }

    @Test fun `ilosc - puste pole to bez ilosci, gramy, brak gestosci to blad, produkt porcjowy zablokowany`() {
        assertEquals(KitchenUse.Ready(null), ScannerRules.kitchenUse(p(), ""))
        assertEquals(KitchenUse.Ready(150.0), ScannerRules.kitchenUse(p(), "150 g"))
        assertTrue(ScannerRules.kitchenUse(p(), "2 szt.") is KitchenUse.BadAmount)
        assertEquals(KitchenUse.Ready(110.0), ScannerRules.kitchenUse(p(piece = 55.0), "2 szt."))
        assertEquals(KitchenUse.PortionProduct, ScannerRules.kitchenUse(p(portion = true), "100 g"))
    }

    @Test fun `mapowanie wyniku wyszukiwania - nieznany i niekompletny przechodza na zakladke Etykieta z kodem`() {
        assertTrue(ScanView.from(LookupResult.Local(p()), "1") is ScanView.Found)
        val u = ScanView.from(LookupResult.NotFound("5900000000000"), "5900000000000") as ScanView.Unknown
        assertEquals("5900000000000", u.code)
        assertTrue(ScanView.from(LookupResult.Failed("brak sieci"), "1") is ScanView.Failed)
    }
}
