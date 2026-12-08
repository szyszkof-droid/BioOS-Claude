package com.bioos.domain.products

import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scalanie odczytów z wielu zdjęć, przeliczenie porcji, kontrole spójności i zakresów, budowa produktu (bez zapisu bez potwierdzenia). */
class LabelMergeTest {
    private fun r(vararg p: Pair<LabelField, Double>, portion: Map<LabelField, Double> = emptyMap(), portionG: Double? = null, name: String? = null, assumed: Boolean = false) =
        LabelReading(per100 = p.toMap(), perPortion = portion, portionG = portionG, name = name, columnsAssumed = assumed)
    private fun photo(i: Int, reading: LabelReading, origin: ReadOrigin = ReadOrigin.LOCAL, code: String? = null) = PhotoReading(i, origin, reading, code)

    @Test fun `nieczytelne wiersze zachowuja jednostke do recznego wpisu`() {
        val portion = photo(1, LabelTable.parse("Serving Size 1 packet (8 pills)\nAmount Per Dose\nCalories\nTotal Fat"))
        val blank = photo(2, LabelTable.parse("9\n1g"))
        val label = LabelMerge.merge(listOf(portion, blank))
        assertTrue(label.portionMode)
        assertEquals("1 packet (8 pills)", label.portionLabel)
        assertTrue(label.values.isEmpty())
        val perMl = photo(3, LabelTable.parse("w 100 ml\nEnergia"))
        val mixed = LabelMerge.merge(listOf(portion, perMl))
        assertFalse(mixed.portionMode)
        assertTrue(mixed.basisMl)
        assertFalse(LabelMerge.merge(listOf(photo(1, LabelTable.parse("capsules")))).portionMode)
    }

    @Test fun `pola z roznych zdjec uzupelniaja sie, zgodne odczyty daja wysoka pewnosc`() {
        val m = LabelMerge.merge(listOf(
            photo(1, r(LabelField.KCAL to 394.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0)),
            photo(2, r(LabelField.CARBS to 50.0, LabelField.FAT to 12.2, LabelField.FIBER to 6.0), code = "4006381333931")
        ))
        assertEquals(50.0, m.values[LabelField.CARBS]!!.value, 0.0); assertEquals(6.0, m.values[LabelField.FIBER]!!.value, 0.0)
        assertEquals(MicroConfidence.HIGH, m.values[LabelField.FAT]!!.confidence); assertEquals(2, m.values[LabelField.FAT]!!.agreedPhotos)   // 12 vs 12,2 = zgodne
        assertEquals(MicroConfidence.MEDIUM, m.values[LabelField.KCAL]!!.confidence)
        assertTrue(m.missingRequired.isEmpty()); assertTrue(m.conflicts.isEmpty()); assertEquals("4006381333931", m.barcode)
    }

    @Test fun `sprzeczne wartosci to konflikt do wyboru, pole puste do czasu wyboru`() {
        val m = LabelMerge.merge(listOf(photo(1, r(LabelField.PROTEIN to 10.0)), photo(2, r(LabelField.PROTEIN to 14.0))))
        assertNull(m.values[LabelField.PROTEIN]); assertEquals(listOf(10.0, 14.0), m.conflicts[LabelField.PROTEIN]!!.map { it.value })
        assertTrue(LabelField.PROTEIN in m.missingRequired)
        val e = LabelEdit().sync(m)
        assertTrue(e.issues(m).errors.any { it.contains("różne liczby") || it.contains("Brak") })
        assertEquals("14", e.choose(LabelField.PROTEIN, 14.0).texts[LabelField.PROTEIN])
    }

    @Test fun `AI uzupelnia tylko braki i nigdy nie nadpisuje odczytu lokalnego`() {
        val m = LabelMerge.merge(listOf(
            photo(1, r(LabelField.KCAL to 394.0, LabelField.PROTEIN to 10.0)),
            photo(2, r(LabelField.KCAL to 300.0, LabelField.PROTEIN to 99.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0), origin = ReadOrigin.AI)
        ))
        assertEquals(394.0, m.values[LabelField.KCAL]!!.value, 0.0); assertEquals(ReadOrigin.LOCAL, m.values[LabelField.KCAL]!!.origin)
        assertEquals(10.0, m.values[LabelField.PROTEIN]!!.value, 0.0)
        assertEquals(ReadOrigin.AI, m.values[LabelField.FAT]!!.origin); assertEquals(MicroConfidence.LOW, m.values[LabelField.FAT]!!.confidence)
        assertTrue(m.conflicts.isEmpty())
    }

    @Test fun `porcja na 100 g tylko z jawna waga porcji, oznaczona jako przeliczona o niskiej pewnosci`() {
        val withG = LabelMerge.merge(listOf(photo(1, r(portion = mapOf(LabelField.PROTEIN to 3.0, LabelField.KCAL to 118.0), portionG = 30.0))))
        assertEquals(10.0, withG.values[LabelField.PROTEIN]!!.value, 1e-9); assertTrue(withG.values[LabelField.PROTEIN]!!.converted)
        assertEquals(MicroConfidence.LOW, withG.values[LabelField.PROTEIN]!!.confidence); assertEquals(118.0 * 100 / 30, withG.values[LabelField.KCAL]!!.value, 1e-9)
        val without = LabelMerge.merge(listOf(photo(1, r(portion = mapOf(LabelField.PROTEIN to 3.0)))))
        assertTrue(without.portionMode); assertEquals(3.0, without.values[LabelField.PROTEIN]!!.value, 0.0); assertFalse(without.values[LabelField.PROTEIN]!!.converted)   // bez wagi porcji: tryb porcji, bez przeliczania na 100 g
        // waga porcji z innego zdjęcia wystarcza
        val split = LabelMerge.merge(listOf(photo(1, r(portion = mapOf(LabelField.FAT to 6.0))), photo(2, r(portionG = 50.0))))
        assertEquals(12.0, split.values[LabelField.FAT]!!.value, 1e-9)
        // jawny odczyt na 100 g wygrywa z przeliczeniem
        val both = LabelMerge.merge(listOf(photo(1, r(LabelField.FAT to 11.0, portion = mapOf(LabelField.FAT to 6.0), portionG = 50.0))))
        assertEquals(11.0, both.values[LabelField.FAT]!!.value, 0.0); assertFalse(both.values[LabelField.FAT]!!.converted)
    }

    @Test fun `kolumny przyjete bez naglowka obnizaja pewnosc, nazwa z przodu opakowania`() {
        val m = LabelMerge.merge(listOf(photo(1, r(LabelField.KCAL to 250.0, assumed = true)), photo(2, LabelReading(name = "Skyr naturalny"))))
        assertEquals(MicroConfidence.LOW, m.values[LabelField.KCAL]!!.confidence); assertEquals("Skyr naturalny", m.name)
    }

    @Test fun `kontrole - zgodnosc kcal z makro (tolerancja z parametru), zakresy, nasycone i cukry, wymagane`() {
        fun v(vararg p: Pair<LabelField, Double?>) = p.toMap()
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 394.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0)).let { it.ok && it.warnings.isEmpty() })
        val off = LabelChecks.check(v(LabelField.KCAL to 150.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0))
        assertTrue(off.ok); assertTrue(off.warnings.single().contains("nie zgadza się"))
        // granica tolerancji: expected = 348, tolerancja 15% z max(348, k)
        val expected = 4 * 10.0 + 4 * 50.0 + 9 * 12.0
        val edge = expected * (1 + LabelParams.KCAL_TOLERANCE) - 0.5
        assertTrue(LabelChecks.check(v(LabelField.KCAL to edge, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0)).warnings.isEmpty())
        assertFalse(LabelChecks.check(v(LabelField.KCAL to expected * 1.4, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0)).warnings.isEmpty())
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 1200.0, LabelField.PROTEIN to 1.0, LabelField.FAT to 1.0, LabelField.CARBS to 1.0)).errors.any { it.contains("poza zakresem") })
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 300.0, LabelField.PROTEIN to 60.0, LabelField.FAT to 30.0, LabelField.CARBS to 30.0)).errors.any { it.contains("100 g") })
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 300.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 5.0, LabelField.CARBS to 20.0, LabelField.SATURATED to 8.0)).errors.any { it.contains("Nasycone") })
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 300.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 5.0, LabelField.CARBS to 20.0, LabelField.SUGARS to 25.0)).errors.any { it.contains("Cukry") })
        assertTrue(LabelChecks.check(v(LabelField.KCAL to 300.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 5.0, LabelField.CARBS to 20.0, LabelField.SODIUM to 90_000.0)).errors.any { it.contains("Sód") })
        assertEquals(4, LabelChecks.check(emptyMap()).errors.size)                       // brak czterech wymaganych pól
    }

    // ---------- ekran potwierdzenia: brak produktu bez potwierdzenia, źródło i pewność per pole ----------
    private val merged = LabelMerge.merge(listOf(
        photo(1, r(LabelField.KCAL to 394.0, LabelField.PROTEIN to 10.0, LabelField.FAT to 12.0, LabelField.CARBS to 50.0, LabelField.IRON to 14.0, LabelField.SODIUM to 400.0), code = "4006381333931"),
        photo(2, r(LabelField.PROTEIN to 10.0, name = "Płatki"))
    ))

    @Test fun `bez zaznaczenia sprawdzone z opakowaniem produkt nie powstaje`() {
        val e = LabelEdit().sync(merged).withName("Płatki owsiane")
        assertTrue(e.build(merged) is LabelBuild.Errors)
        assertTrue(e.withChecked(true).build(merged) is LabelBuild.Ok)
        // każda zmiana wartości cofa zaznaczenie
        assertFalse(e.withChecked(true).set(LabelField.FAT, "13").checkedWithPackage)
    }

    @Test fun `produkt ze zdjec - zrodlo LABEL_PHOTO, pewnosc per pole, kod zapisany, zle liczby i zakresy blokuja`() {
        val e = LabelEdit().sync(merged).withName("Płatki owsiane").withBrand("Marka").withChecked(true)
        val ok = e.build(merged, nowMs = 5L) as LabelBuild.Ok
        val p = ok.product
        assertEquals(ProductSource.LABEL_PHOTO, p.source); assertTrue(p.confirmed); assertEquals("4006381333931", p.barcode); assertEquals("Marka", p.brand)
        assertEquals(394.0, p.nutrients.kcal, 0.0); assertEquals(400.0, p.nutrients.sodiumMg!!, 0.0)
        val iron = p.micro.entries.first { it.key.key == "zelazo" }.value
        assertEquals(14.0, iron.value!!, 0.0); assertEquals(MicroSource.LABEL_PHOTO, iron.source); assertEquals(MicroConfidence.MEDIUM, iron.confidence)
        assertEquals(MicroConfidence.HIGH, e.set(LabelField.SODIUM, "400").confidence(merged)[LabelField.SODIUM])   // ręcznie poprawione = wysoka
        assertTrue(e.set(LabelField.KCAL, "abc").build(merged).let { it is LabelBuild.Errors })
        assertTrue(e.set(LabelField.KCAL, "2000").withChecked(true).build(merged) is LabelBuild.Errors)
        assertTrue(e.withName("").build(merged) is LabelBuild.Errors)
    }

    @Test fun `nowe odczyty nie nadpisuja pol poprawionych recznie`() {
        val e = LabelEdit().sync(merged).set(LabelField.PROTEIN, "11")
        val again = e.sync(merged)
        assertEquals("11", again.texts[LabelField.PROTEIN]); assertEquals("394", again.texts[LabelField.KCAL])
    }
}
