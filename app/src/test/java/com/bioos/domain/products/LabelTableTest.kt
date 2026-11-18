package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parser tabeli wartości odżywczych z tekstu OCR: kolumny (na 100 g / na porcję), kJ→kcal, sól→sód, mikro, pomijanie %RWS. */
class LabelTableTest {
    private val twoColumns = """
        Wartość odżywcza     na 100 g     w porcji (30 g)
        Wartość energetyczna 1650 kJ / 394 kcal 495 kJ / 118 kcal
        Tłuszcz 12 g 3,6 g
        w tym kwasy tłuszczowe nasycone 3,5 g 1,1 g
        Węglowodany 50 g 15 g
        w tym cukry 20 g 6 g
        Błonnik 6 g 1,8 g
        Białko 10 g 3 g
        Sól 1,0 g 0,3 g
        Witamina C 80 mg 100% 24 mg 30%
        Wapń 120 mg 15% 36 mg 5%
        Opakowanie zawiera 8 porcji
        Zawartość netto 240 g
    """.trimIndent()

    @Test fun `dwie kolumny - na 100 g i na porcje rozdzielone, kJ pomijane gdy jest kcal`() {
        val r = LabelTable.parse(twoColumns)
        assertEquals(listOf(LabelColumn.PER_100, LabelColumn.PER_PORTION), r.columns); assertFalse(r.columnsAssumed)
        assertEquals(394.0, r.per100[LabelField.KCAL]!!, 0.0); assertEquals(118.0, r.perPortion[LabelField.KCAL]!!, 0.0)
        assertEquals(12.0, r.per100[LabelField.FAT]!!, 0.0); assertEquals(3.6, r.perPortion[LabelField.FAT]!!, 1e-9)
        assertEquals(3.5, r.per100[LabelField.SATURATED]!!, 0.0); assertEquals(20.0, r.per100[LabelField.SUGARS]!!, 0.0)
        assertEquals(50.0, r.per100[LabelField.CARBS]!!, 0.0); assertEquals(10.0, r.per100[LabelField.PROTEIN]!!, 0.0); assertEquals(6.0, r.per100[LabelField.FIBER]!!, 0.0)
        assertEquals(30.0, r.portionG!!, 0.0); assertEquals(240.0, r.packageG!!, 0.0); assertEquals(8.0, r.portionsPerPack!!, 0.0)
    }

    @Test fun `procent RWS jest pomijany, mikro w mg i ug`() {
        val r = LabelTable.parse(twoColumns)
        assertEquals(80.0, r.per100[LabelField.VITAMIN_C]!!, 0.0); assertEquals(24.0, r.perPortion[LabelField.VITAMIN_C]!!, 0.0)
        assertEquals(120.0, r.per100[LabelField.CALCIUM]!!, 0.0); assertEquals(36.0, r.perPortion[LabelField.CALCIUM]!!, 0.0)
        val u = LabelTable.parse("Wartości na 100 g\nWitamina D 5 µg 100%\nWitamina B12 2,5 µg 100%\nSelen 55 µg 100%\nŻelazo 14 mg 100%\nFoliany 200 µg")
        assertEquals(5 * LabelParams.VITAMIN_D_IU_PER_UG, u.per100[LabelField.VITAMIN_D]!!, 1e-9)
        assertEquals(2.5, u.per100[LabelField.VITAMIN_B12]!!, 0.0)                    // „12” w nazwie to nie wartość
        assertEquals(55.0, u.per100[LabelField.SELENIUM]!!, 0.0); assertEquals(14.0, u.per100[LabelField.IRON]!!, 0.0); assertEquals(200.0, u.per100[LabelField.FOLATE]!!, 0.0)
    }

    @Test fun `sol na sod i sod w g na mg, sod podany wprost ma pierwszenstwo`() {
        val salt = LabelTable.parse("na 100 g\nSól 1,25 g")
        assertEquals(1.25 * 1000 / LabelParams.SALT_PER_SODIUM, salt.per100[LabelField.SODIUM]!!, 1e-9); assertTrue(salt.warnings.any { it.contains("sól") || it.contains("soli") })
        val direct = LabelTable.parse("na 100 g\nSód 0,4 g\nSól 1,0 g")
        assertEquals(400.0, direct.per100[LabelField.SODIUM]!!, 1e-9)
        assertEquals(300.0, LabelTable.parse("na 100 g\nSód 300 mg").per100[LabelField.SODIUM]!!, 0.0)
    }

    @Test fun `tylko kJ jest przeliczone na kcal z ostrzezeniem`() {
        val r = LabelTable.parse("na 100 g\nEnergia 1046 kJ")
        assertEquals(250.0, r.per100[LabelField.KCAL]!!, 0.0); assertTrue(r.warnings.any { it.contains("kJ") })
    }

    @Test fun `bez naglowka kolumn - przyjete na 100 g z ostrzezeniem, tylko porcja - brak per100`() {
        val none = LabelTable.parse("Energia 250 kcal\nBiałko 12 g\nTłuszcz 5 g\nWęglowodany 30 g")
        assertTrue(none.columnsAssumed); assertEquals(12.0, none.per100[LabelField.PROTEIN]!!, 0.0); assertTrue(none.warnings.any { it.contains("nagłówka") })
        val portion = LabelTable.parse("W 1 porcji (25 g)\nEnergia 100 kcal\nBiałko 5 g\nTłuszcz 2 g\nWęglowodany 12 g")
        assertTrue(portion.per100.isEmpty()); assertEquals(5.0, portion.perPortion[LabelField.PROTEIN]!!, 0.0); assertEquals(25.0, portion.portionG!!, 0.0)
    }

    @Test fun `mniejsze niz i zera`() {
        val r = LabelTable.parse("na 100 g\nTłuszcz <0,5 g\nBiałko 0 g\nWitamina C <1 mg")
        assertEquals(0.0, r.per100[LabelField.FAT]!!, 0.0); assertEquals(0.0, r.per100[LabelField.PROTEIN]!!, 0.0)
        assertNull(r.per100[LabelField.VITAMIN_C])                                    // mikro z „<” nie dostaje zera
    }

    @Test fun `nazwy i wartosci w osobnych blokach - parowanie kolejnoscia, ostrzezenie`() {
        val r = LabelTable.parse("na 100 g\nEnergia\nBiałko\nTłuszcz\nWęglowodany\n394 kcal\n10 g\n12 g\n50 g")
        assertEquals(394.0, r.per100[LabelField.KCAL]!!, 0.0); assertEquals(10.0, r.per100[LabelField.PROTEIN]!!, 0.0)
        assertEquals(12.0, r.per100[LabelField.FAT]!!, 0.0); assertEquals(50.0, r.per100[LabelField.CARBS]!!, 0.0)
        assertTrue(r.warnings.any { it.contains("sparowano") })
        // różna liczba nazw i wartości → nie zgadujemy
        assertTrue(LabelTable.parse("na 100 g\nEnergia\nBiałko\nTłuszcz\n394 kcal\n10 g").per100.isEmpty())
    }

    @Test fun `nasycone w tej samej linii co tluszcz, nazwa z przodu opakowania`() {
        val r = LabelTable.parse("na 100 g\nTłuszcz 12 g w tym kwasy tłuszczowe nasycone 3,5 g")
        assertEquals(12.0, r.per100[LabelField.FAT]!!, 0.0); assertEquals(3.5, r.per100[LabelField.SATURATED]!!, 0.0)
        assertEquals("Kefir naturalny", LabelTable.guessName(listOf(OcrLine("500 g", 40f), OcrLine("Kefir naturalny", 90f), OcrLine("Białko 3 g", 95f), OcrLine("mlekovita", 30f))))
        assertNull(LabelTable.guessName(listOf(OcrLine("250 kcal", 50f))))
    }

    @Test fun `waga sztuki i porcji z tekstu`() {
        val r = LabelTable.parse("na 100 g\nBiałko 10 g\n1 sztuka (25 g)\nPorcja 50 g")
        assertEquals(25.0, r.pieceG!!, 0.0); assertEquals(50.0, r.portionG!!, 0.0)
    }

    @Test fun `wiersze z pozycji OCR - nazwy i wartosci z osobnych blokow w jednym wierszu`() {
        val rows = OcrRows.build(listOf(
            PosLine("12 g", 300f, 100f, 360f, 130f), PosLine("Tłuszcz", 10f, 102f, 120f, 132f),
            PosLine("Białko", 10f, 160f, 120f, 190f), PosLine("10 g", 300f, 162f, 360f, 192f)
        ))
        assertEquals("Tłuszcz 12 g\nBiałko 10 g", rows)
        assertEquals("", OcrRows.build(emptyList()))
    }
}
