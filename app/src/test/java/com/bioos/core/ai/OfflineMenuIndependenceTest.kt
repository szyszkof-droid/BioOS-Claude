package com.bioos.core.ai

import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Generatory offline nie zależą od mikroelementów: te same kalorie/makro = ten sam wynik; podpowiedź mikro tylko dopisywana na końcu. */
class OfflineMenuIndependenceTest {
    @Test fun `jadlospis offline - ten sam wynik niezaleznie od czegokolwiek poza kalorie i dieta, bez parametrow mikro`() {
        listOf(false, true).forEach { vege ->
            assertEquals(OfflineMeals.buildOfflineFullDayMenu(2650, vege), OfflineMeals.buildOfflineFullDayMenu(2650, vege))
        }
        val m = OfflineMeals::class.java.methods.first { it.name == "buildOfflineFullDayMenu" }
        assertEquals(listOf(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType), m.parameterTypes.toList())
    }

    @Test fun `propozycja posilku offline - wariant zalezy tylko od bialka, a sygnatura nie ma wartosci mikro`() {
        val high = OfflineMeals.suggestPolishStoreMealOffline(700, 40, 50)
        val low = OfflineMeals.suggestPolishStoreMealOffline(700, 20, 50)
        assertTrue(high.startsWith("OPCJA 1 (Obiad wytrawny")); assertTrue(low.startsWith("OPCJA 1 (Szybka kolacja"))
        assertEquals(high, OfflineMeals.suggestPolishStoreMealOffline(700, 40, 50))          // deterministycznie
        val m = OfflineMeals::class.java.methods.first { it.name == "suggestPolishStoreMealOffline" && it.parameterCount == 4 }
        assertEquals(4, m.parameterCount)                                                      // kcal, białko, węgle, podpowiedź — żadnych potasu/magnezu/cynku/selenu
        listOf(high, low).forEach { assertFalse(it, Regex("(?i)potas|magnez|cynk|selen|ug |mg ").containsMatchIn(it)) }
    }

    @Test fun `podpowiedz mikro tylko dopisuje tekst na koncu - kalorie, makro i reszta posilku bez zmian`() {
        val base = OfflineMeals.suggestPolishStoreMealOffline(700, 40, 50)
        val h1 = OfflineMeals.suggestPolishStoreMealOffline(700, 40, 50, MicroHint(Micro.POTASSIUM, listOf("ziemniaki", "banan")))
        val h2 = OfflineMeals.suggestPolishStoreMealOffline(700, 40, 50, MicroHint(Micro.IRON, listOf("soczewica")))
        assertTrue(h1.startsWith(base) && h2.startsWith(base))
        assertEquals(base, h1.substringBefore("\n\nPodpowiedź")); assertEquals(base, h2.substringBefore("\n\nPodpowiedź"))
        assertEquals(1, Regex("Podpowiedź").findAll(h1).count())
    }
}
