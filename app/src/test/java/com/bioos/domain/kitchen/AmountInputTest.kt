package com.bioos.domain.kitchen

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pole ilości przyjmuje jednostki i przelicza je mechanizmem czatu; brak udokumentowanej gęstości / wagi sztuki = prośba o gramy. */
class AmountInputTest {
    private fun prod(name: String, tbsp: Double? = null, tsp: Double? = null, cup: Double? = null, piece: Double? = null, density: Double? = null, pieceAi: Boolean = false) =
        ProductData(1, name, null, null, emptyList(), Nutrients100(100.0, 1.0, 1.0, 1.0), ProductSource.OWN, true, pieceWeightG = piece, pieceWeightAi = pieceAi, cupG = cup, tbspG = tbsp, tspG = tsp, densityGPerMl = density)

    private fun ok(r: AmountResult) = r as AmountResult.Ok
    private fun bad(r: AmountResult) = (r as AmountResult.Bad).message

    @Test fun `sama liczba i gramy`() {
        assertEquals(150.0, ok(AmountInput.parse("150", prod("Mąka"))).grams, 0.001)
        assertEquals(150.5, ok(AmountInput.parse("150,5 g", prod("Mąka"))).grams, 0.001)
        assertEquals(200.0, ok(AmountInput.parse("200 gramów", prod("Mąka"))).grams, 0.001)
    }

    @Test fun `200 ml mleka - gestosc z listy znanych plynow, oznaczone zalozeniem`() {
        val r = ok(AmountInput.parse("200 ml", prod("Mleko 2%")))
        assertEquals(206.0, r.grams, 0.01); assertTrue(r.assumed); assertTrue(r.label, r.label.startsWith("200 ml = 206 g ! — ")); assertEquals("jedno \"!\"", 1, r.label.count { it == '!' })
    }

    @Test fun `200 ml mleka - gestosc z danych produktu bez zalozenia`() {
        val r = ok(AmountInput.parse("200 ml", prod("Mleko", density = 1.03)))
        assertEquals(206.0, r.grams, 0.01); assertTrue(!r.assumed)
    }

    @Test fun `1 lyzka cukru - waga z danych produktu`() {
        val r = ok(AmountInput.parse("1 łyżka", prod("Cukier", tbsp = 12.6)))
        assertEquals(12.6, r.grams, 0.01); assertTrue(!r.assumed)
        assertEquals(25.2, ok(AmountInput.parse("2 łyżki", prod("Cukier", tbsp = 12.6))).grams, 0.01)
    }

    @Test fun `2 szt jajka - waga sztuki z produktu`() {
        val r = ok(AmountInput.parse("2 szt.", prod("Jajko", piece = 50.0)))
        assertEquals(100.0, r.grams, 0.01); assertTrue(r.label.contains("2 szt. × 50 g"))
        assertEquals(100.0, ok(AmountInput.parse("2 szt", prod("Jajko", piece = 50.0))).grams, 0.01)
    }

    @Test fun `szklanka mleka - plyn o znanej gestosci`() {
        val r = ok(AmountInput.parse("szklanka", prod("Mleko")))
        assertEquals(250 * 1.03, r.grams, 0.01); assertTrue(r.assumed)
    }

    @Test fun `produkt bez gestosci i bez wagi lyzki - prosba o gramy, bez domyslnego 1 g na ml`() {
        val flourMl = bad(AmountInput.parse("200 ml", prod("Mąka pszenna")))
        assertTrue(flourMl, flourMl.contains("podaj gramy") && !flourMl.contains("albo ml"))
        assertTrue(bad(AmountInput.parse("1 łyżka", prod("Mąka pszenna"))).contains("podaj gramy albo ml"))
        assertTrue(bad(AmountInput.parse("1 szklanka", prod("Mąka pszenna"))).contains("podaj gramy albo ml"))
    }

    @Test fun `sztuki bez wagi sztuki - prosba o gramy`() {
        assertTrue(bad(AmountInput.parse("2 szt.", prod("Ser żółty"))).contains("podaj gramy"))
    }

    @Test fun `szacunek AI wagi sztuki jest oznaczony`() {
        val r = ok(AmountInput.parse("3 szt.", prod("Pomidor", piece = 120.0, pieceAi = true)))
        assertTrue(r.assumed); assertTrue(r.label.contains("szacunek AI"))
    }

    @Test fun `produkt jeszcze nieznany - tylko gramy albo plyn o znanej gestosci z nazwy`() {
        assertEquals(206.0, ok(AmountInput.parse("200 ml", null, "mleko")).grams, 0.01)
        val unknownMl = bad(AmountInput.parse("200 ml", null, "mąka"))
        assertTrue(unknownMl, unknownMl.contains("podaj gramy") && !unknownMl.contains("albo ml"))
        assertEquals(80.0, ok(AmountInput.parse("80", null, "mąka")).grams, 0.001)
    }

    @Test fun `smieci puste zero i ponad limit`() {
        assertTrue(bad(AmountInput.parse("", prod("X"))).startsWith("Wpisz ilość"))
        assertTrue(bad(AmountInput.parse("abc", prod("X"))).startsWith("Nie rozpoznano"))
        assertTrue(bad(AmountInput.parse("0", prod("X"))).contains("większa od zera"))
        assertTrue(bad(AmountInput.parse("20000", prod("X"))).contains("pomyłkę"))
        assertTrue(bad(AmountInput.parse("2-3 łyżki", prod("X", tbsp = 10.0))).contains("dokładną"))
    }

    @Test fun `przecinek dziesietny w podgladzie i jedno wykrzyknik przy zalozeniu`() {
        val r = ok(AmountInput.parse("200 ml", prod("Cukier", density = 0.8455)))
        assertEquals("200 ml = 169,1 g", r.label); assertTrue(!r.assumed)
        val m = ok(AmountInput.parse("250 ml", prod("Mleko")))
        assertEquals(1, m.label.count { it == '!' }); assertTrue(m.label, m.label.contains("1,03") && !m.label.contains("1.03"))
    }

    @Test fun `popularne miary kulinarne (jajka, kromki chleba, lyzka masla, plaster sera) dzialaja z jawnym zalozeniem`() {
        val eggs = ok(AmountInput.parse("2 szt.", prod("Jajka z wolnego wybiegu")))
        assertEquals(110.0, eggs.grams, 0.01)
        assertTrue(eggs.assumed)
        assertEquals(1, eggs.label.count { it == '!' })

        val bread = ok(AmountInput.parse("2 kromki", prod("Chleb wiejski")))
        assertEquals(70.0, bread.grams, 0.01)
        assertTrue(bread.assumed)

        val butter = ok(AmountInput.parse("1 łyżka", prod("Masło ekstra 82%")))
        assertEquals(15.0, butter.grams, 0.01)
        assertTrue(butter.assumed)

        val cheeseSlice = ok(AmountInput.parse("2 plastry", prod("Ser żółty")))
        assertEquals(40.0, cheeseSlice.grams, 0.01)
        assertTrue(cheeseSlice.assumed)
    }
}
