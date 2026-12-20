package com.bioos.domain.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberGuardTest {
    private fun safe(text: String) {
        val g = NumberGuard.sanitize(text)
        assertEquals("Powinno przejść bez zmian: $text", text, g.text); assertEquals(0, g.removedClauses)
    }

    private fun flagged(text: String) = NumberGuard.sanitize(text).also {
        assertTrue("Powinno zostać zastąpione: $text → ${it.text}", it.removedClauses >= 1 && NumberGuard.MARKER in it.text)
    }

    // ---------- NIE ruszamy: ilości składników, czasy, temperatury, porcje ----------

    @Test fun `ilosci skladnikow zostaja`() {
        safe("Dodałem 200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 100 g masła i 2 jajka.")
        safe("Dodaj 150 g białego sera i 50 ml mleka.")
        safe("Zmieniłem ilość masła z 100 g na 50 g.")
    }

    @Test fun `czasy, temperatury i liczba porcji zostaja`() {
        safe("Piecz 25 minut w 180°C, potem odstaw na 10 minut.")
        safe("Danie wystarczy na 4 porcje, smaż 3 minuty z każdej strony.")
        safe("Gotuj ryż przez 12 minut.")
    }

    @Test fun `opisy bez liczb odzywczych zostaja, nawet gdy wspominaja o makro slowami`() {
        safe("To danie ma dużo białka i mało tłuszczu.")
        safe("Kalorie policzę po zapisaniu składników.")
    }

    // ---------- ZASTĘPUJEMY: liczby wartości odżywczych ----------

    @Test fun `kcal i kJ`() {
        flagged("To będzie około 450 kcal.")
        flagged("Całość ma 1700 kJ.")
        flagged("Kalorie: 420.")
    }

    @Test fun `makro z liczba w obu kolejnosciach`() {
        flagged("Białko: 30 g.")
        flagged("Masz tu 30 g białka.")
        flagged("Tłuszcz około 12 g.")
        flagged("Węglowodany 55 g na porcję.")
        flagged("Błonnik 8 g.")
    }

    @Test fun `mikro`() {
        flagged("Zawiera 2 mg cynku.")
        flagged("Potas: 600 mg.")
        flagged("Witamina D 400 IU.")
    }

    @Test fun `zastapiona jest tylko czesc zdania, ilosci skladnikow obok zostaja`() {
        val g = NumberGuard.sanitize("Dodałem 200 g serka wiejskiego, to daje 25 g białka, 10 g kakao też jest w szkicu.")
        assertTrue(g.text, "Dodałem 200 g serka wiejskiego," in g.text)
        assertTrue(g.text, "10 g kakao też jest w szkicu." in g.text)
        assertFalse(g.text, "25 g białka" in g.text)
        assertEquals(1, g.removedClauses)
    }

    @Test fun `liczby dziesietne i wielokrotne zdania`() {
        val g = NumberGuard.sanitize("Masz 12,5 g białka. Dodaj jeszcze 50 g ryżu. Razem 480 kcal.")
        assertFalse(g.text, "12,5" in g.text || "480" in g.text)
        assertTrue(g.text, "Dodaj jeszcze 50 g ryżu." in g.text)
        assertEquals(2, g.removedClauses)
    }

    @Test fun `pusty tekst i same biale znaki`() {
        assertEquals("", NumberGuard.sanitize("").text)
        assertEquals("", NumberGuard.sanitize("   ").text)
    }

    @Test fun `etykiety produktow z procentem tluszczu to nazwa produktu, a nie wartosc odzywcza`() {
        safe("Dodaj 200 g serka wiejskiego 5% tłuszczu.")
        safe("Wlej 250 ml mleka 2% tłuszczu.")
        safe("Kup wołowinę mieloną 10% tłuszczu.")
        safe("Na wierzch daj 150 g jogurtu 0% tłuszczu i garść owoców.")
        assertFalse(NumberGuard.mentionsNutrition("serka wiejskiego 5% tłuszczu"))
        assertFalse(NumberGuard.mentionsNutrition("mleka 2% tłuszczu"))
    }

    @Test fun `procent tluszczu jako wartosc odzywcza nadal jest ukrywany`() {
        assertTrue(NumberGuard.mentionsNutrition("50% tłuszczu"))
        flagged("Ten ser ma 50% tłuszczu.")
        flagged("Danie zawiera 35% tłuszczu.")
        flagged("To jest 40% tłuszczu w porcji.")
        // etykieta produktu nie przykrywa liczby odżywczej w tej samej wypowiedzi
        val g = NumberGuard.sanitize("Dodaj 150 g jogurtu 0% tłuszczu, to daje 15 g białka.")
        assertTrue(g.text, "Dodaj 150 g jogurtu 0% tłuszczu," in g.text)
        assertFalse(g.text, "15 g białka" in g.text)
        assertEquals(1, g.removedClauses)
        flagged("Wołowina mielona 10% tłuszczu zawiera 20 g białka.")
    }

    @Test fun `ostrzezenie - bialko jako skladnik tez jest ukrywane (znane ograniczenie)`() {
        assertTrue(NumberGuard.mentionsNutrition("Dodaj 30 g białka jajka."))
    }
}
