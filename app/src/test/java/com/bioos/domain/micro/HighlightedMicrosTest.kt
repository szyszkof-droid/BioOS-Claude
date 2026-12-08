package com.bioos.domain.micro

import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HighlightedMicrosTest {
    private fun logged(extra: Map<Micro, Double> = emptyMap(), ai: Set<Micro> = emptySet(), mg: Double = 0.0, zn: Double = 0.0) =
        LoggedMicros(mapOf(Micro.MAGNESIUM to mg, Micro.ZINC to zn), extra, emptySet(), ai, false, "DATABASE")

    @Test fun `domyslne wyroznione zaleza od plci`() {
        assertEquals(setOf(Micro.IRON, Micro.CALCIUM, Micro.FOLATE, Micro.VITAMIN_D), HighlightedMicros.resolve(Sex.FEMALE, null))
        assertEquals(setOf(Micro.ZINC, Micro.MAGNESIUM, Micro.POTASSIUM, Micro.VITAMIN_D), HighlightedMicros.resolve(Sex.MALE, null))
        assertTrue(HighlightedMicros.resolve(null, null).isEmpty())
        assertEquals(setOf(Micro.IRON), HighlightedMicros.resolve(Sex.MALE, setOf(Micro.IRON)))     // własna lista ma pierwszeństwo
    }

    @Test fun `pamiec wlasnej listy - osobno dla plci, null przywraca domyslne`() {
        val s = MemoryHighlightStore()
        s.set(Sex.MALE, setOf(Micro.IRON, Micro.CALCIUM))
        assertEquals(setOf(Micro.IRON, Micro.CALCIUM), HighlightedMicros.resolve(Sex.MALE, s.get(Sex.MALE)))
        assertEquals(HighlightedMicros.DEFAULT_FEMALE.toSet(), HighlightedMicros.resolve(Sex.FEMALE, s.get(Sex.FEMALE)))
        s.set(Sex.MALE, null)
        assertEquals(HighlightedMicros.DEFAULT_MALE.toSet(), HighlightedMicros.resolve(Sex.MALE, s.get(Sex.MALE)))
    }

    @Test fun `podsumowanie - w normie, szacunki AI i chipy tylko wyroznionych`() {
        // mężczyzna 30 l.: Mg 400 → 420 mg = 105%; Zn 11 → 5,5 = 50%; żelazo 10 → 12 = 120% z szacunku AI
        val rows = MicroReport.today(listOf(logged(extra = mapOf(Micro.IRON to 12.0), ai = setOf(Micro.IRON), mg = 420.0, zn = 5.5)), PolishNorms.TABLE, Sex.MALE, 30)
        val sum = MicroSummary.build(rows, HighlightedMicros.resolve(Sex.MALE, null))
        assertEquals(2, sum.inNorm)                                  // magnez i żelazo
        assertEquals(13, sum.withNorm)                               // omega-3 nie ma normy, sód to tylko informacja (AI nie jest celem)
        assertEquals(1, sum.aiCount)
        assertEquals("mikro: 2/13 w normie · ! 1 szacunek", sum.text)
        assertEquals(listOf(Micro.ZINC, Micro.MAGNESIUM, Micro.POTASSIUM, Micro.VITAMIN_D).toSet(), sum.chips.map { it.micro }.toSet())
        assertEquals(105.0, sum.chips.first { it.micro == Micro.MAGNESIUM }.percent!!, 1e-9)
        assertFalse(sum.chips.any { it.micro == Micro.IRON })
    }

    @Test fun `odmiana szacunkow i brak szacunkow`() {
        fun t(n: Int) = MicroSummary(1, 14, n, emptyList()).text
        assertEquals("mikro: 1/14 w normie", t(0))
        assertTrue(t(1).endsWith("! 1 szacunek")); assertTrue(t(3).endsWith("! 3 szacunki")); assertTrue(t(5).endsWith("! 5 szacunków")); assertTrue(t(12).endsWith("! 12 szacunków")); assertTrue(t(22).endsWith("! 22 szacunki"))
    }

    @Test fun `wyroznienie nie zmienia obliczen - wiersze identyczne, a lista nie jest uzywana poza UI i konfiguracja`() {
        val e = listOf(logged(mg = 100.0))
        val rows = MicroReport.today(e, PolishNorms.TABLE, Sex.MALE, 30)
        assertEquals(rows, MicroReport.today(e, PolishNorms.TABLE, Sex.MALE, 30))      // MicroReport nie przyjmuje listy wyróżnionych
        val allowed = setOf("HighlightedMicros.kt", "HighlightPrefs.kt", "MicroToday.kt", "MicroHighlightSettings.kt", "NutritionModule.kt", "TodayCards.kt", "MainActivity.kt")   // TodayCards.kt: karta wydzielona z NutritionModule (2c0), też tylko UI
        val users = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && it.readText().contains("HighlightedMicros") }.map { it.name }.toSet()
        assertEquals(emptySet<String>(), users - allowed)                               // żadnych odwołań w obliczeniach, planach i promptach
    }
}
