package com.bioos.domain.dishes

import com.bioos.domain.kitchen.FoodExclusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Podpowiedź offline z Moich dań i przepisów: dobór po kcal i białku, które zostały na dziś, tylko z dań z kompletnymi danymi, liczona w kodzie. */
class DishSuggesterTest {
    private fun dish(id: Long, name: String, kcal: Int, protein: Int, portions: Int? = null, weight: Int = 400, ingr: String = "x", hasIngr: Boolean = true, confirmed: Boolean = true) =
        DishCard(id, name, ingr, weight, kcal, protein, portions, null, emptyList(), "", emptyList(), DishOrigin.MANUAL, false, null, hasIngr, confirmed)

    private val none = emptyList<FoodExclusion>()

    @Test fun `dobor po pozostalych kcal i bialku - mieszczace sie, im wiecej bialka tym lepiej, po 1 porcji`() {
        val cards = listOf(
            dish(1, "Kurczak z ryżem", 1200, 90, portions = 2),     // 600 kcal, 45 g białka na porcję
            dish(2, "Makaron", 700, 20, portions = 1),              // 700 kcal, 20 g
            dish(3, "Zupa", 300, 12),                               // całe: 300 kcal, 12 g
            dish(4, "Za duże", 1800, 100, portions = 2)             // 900 kcal na porcję — nie mieści się
        )
        val s = DishSuggester.suggest(cards, remKcal = 650, remProteinG = 50, exclusions = none)
        assertEquals(listOf("Kurczak z ryżem", "Makaron"), s.map { it.card.name })           // najlepsze białko i dopasowanie kcal; limit 2 wyników
        assertEquals(600, s[0].kcal); assertEquals(45, s[0].proteinG); assertEquals("1 z 2 porcji", s[0].portionLabel)
        assertTrue(s.none { it.card.id == 4L })                                              // 900 > 650 + 10%
    }

    @Test fun `tylko dania z kompletnymi danymi - szacunki AI, niepotwierdzone i bez skladnikow odpadaja`() {
        val cards = listOf(
            dish(1, "Stare AI", 600, 50, hasIngr = false),                 // suma z szacunku, bez składników z bazy
            dish(2, "Niepotwierdzone", 600, 50, confirmed = false),        // składnik z OFF niesprawdzony
            dish(3, "Kompletne", 600, 40)
        )
        assertEquals(listOf("Kompletne"), DishSuggester.suggest(cards, 650, 50, none).map { it.card.name })
        assertEquals(DishSuggester.NO_DISHES, DishSuggester.message(cards.take(2), 650, 50, none))
        assertTrue(DishSuggester.message(cards, 650, 50, none).contains("Kompletne"))
    }

    @Test fun `wykluczenia - danie ze skladnikiem z listy wykluczen nigdy nie jest proponowane`() {
        val cards = listOf(dish(1, "Zupa orzechowa", 500, 30, ingr = "orzechy 50 g, mleko 200 g"), dish(2, "Ryż z kurczakiem", 500, 30, ingr = "ryż 100 g, kurczak 150 g"))
        val s = DishSuggester.suggest(cards, 600, 40, listOf(FoodExclusion("alergia", "orzechy")))
        assertEquals(listOf("Ryż z kurczakiem"), s.map { it.card.name })
    }

    @Test fun `brak miejsca na posilek lub nic nie pasuje - uczciwy komunikat, bez wymyslonych liczb`() {
        val cards = listOf(dish(1, "Duże", 1500, 80))
        assertTrue(DishSuggester.suggest(cards, 100, 10, none).isEmpty())                    // zostało poniżej minimum (150 kcal)
        assertEquals(DishSuggester.NONE_FIT, DishSuggester.message(cards, 400, 30, none))
        assertEquals(DishSuggester.NO_DISHES, DishSuggester.message(emptyList(), 400, 30, none))
        val msg = DishSuggester.message(listOf(dish(1, "Ryż", 500, 30)), 500, 30, none)
        assertTrue(msg, "500 kcal" in msg && "B 30 g" in msg && "zapisane wartości" in msg)  // liczby wyłącznie z zapisanych sum dania
    }

    @Test fun `ranking jest deterministyczny, a bialko ponad potrzebe nie podbija wyniku`() {
        val a = dish(1, "A", 500, 60); val b = dish(2, "B", 500, 35)
        // potrzeba 35 g: oba pokrywają całość, wygrywa równorzędny wynik → alfabetycznie
        assertEquals(listOf("A", "B"), DishSuggester.suggest(listOf(b, a), 500, 35, none).map { it.card.name })
        assertEquals(DishSuggester.suggest(listOf(a, b), 500, 35, none), DishSuggester.suggest(listOf(b, a), 500, 35, none))
        // potrzeba 60 g: wygrywa więcej białka
        assertEquals("A", DishSuggester.suggest(listOf(b, a), 500, 60, none).first().card.name)
        assertFalse(DishSuggester.eligible(dish(9, "Zero", 0, 0)))
    }
}
