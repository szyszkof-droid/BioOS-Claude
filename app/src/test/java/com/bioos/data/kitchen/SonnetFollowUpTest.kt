package com.bioos.data.kitchen

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.cooking.TimerHints
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.ProductPhrase
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Testy kontraktu do uruchomienia na obu wariantach. Nie korzystają z mikrofonu ani z usług online. */
class SonnetFollowUpTest {
    private fun product(id: Long, name: String, piece: Double? = null) =
        ProductData(id, name, nutrients = Nutrients100(245.0, 7.0, 5.0, 43.0),
            source = ProductSource.OWN, pieceWeightG = piece)

    private val catalog = object : ProductCatalog {
        override suspend fun all() = listOf(product(1L, "Bułka pszenna", 60.0),
            product(2L, "Ryż biały"), product(3L, "Chleb żytni", 35.0))
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            error("Próba nie może zmieniać danych")
    }
    private suspend fun preview(s: String) =
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(s), catalog)

    // Polityka proponowana do zatwierdzenia. Goła duża liczba ma prowadzić do doprecyzowania.
    private fun clarify(text: String) = runBlocking {
        val rows = preview(text)
        assertEquals(text, 1, rows.size)
        val r = rows.single()
        assertTrue(text, r.rawText.isNotBlank())
        assertFalse("Nie można uznać za gotową ilość: $text -> ${r.gramsText}", r.isDbMatched)
        assertTrue("Oczekiwano blokady ilości: $text", r.needsUnitConfirmation ||
            r.conflict != null || r.previewCatalogId != null || (r.product != null && r.parsedGrams == null))
    }
    private fun exact(text: String, id: Long, grams: Double) = runBlocking {
        val rows = preview(text)
        assertEquals(text, 1, rows.size)
        val r = rows.single()
        assertTrue(text, r.isDbMatched)
        assertEquals(text, id, checkNotNull(r.product).id)
        assertEquals(text, grams, checkNotNull(r.parsedGrams), 0.001)
    }
    @Test fun bareRoll80() = clarify("bułka 80")
    @Test fun bareRice150() = clarify("ryż 150")
    @Test fun bareBread50() = clarify("chleb 50")
    @Test fun bareRoll25() = clarify("bułka 25")
    @Test fun bareRoll26() = clarify("bułka 26")
    @Test fun rollWithUnit() = exact("bułka pszenna 80 g", 1L, 80.0)
    @Test fun riceWithUnit() = exact("150 g ryżu białego", 2L, 150.0)
    @Test fun twoRolls() = exact("2 bułki pszenne", 1L, 120.0)

    private fun variant(t: String) {
        val s = ProductPhrase.split(t)
        assertEquals(t, t.replace(',', '.'), s.name.replace(',', '.'))
        assertNull(t, s.measure)
    }
    @Test fun milk() = variant("mleko 3,2%")
    @Test fun kefir() = variant("kefir 1,8%")
    @Test fun yogurt() = variant("jogurt 4,25%")
    @Test fun drinkZero() = variant("napój 0,0%")
    @Test fun dotControl() = variant("mleko 3.2%")
    // Proponowany kontrakt dla zapisu STT. Dopuszczamy odstępy po przecinku lub przed %.
    private fun spaced(t: String) {
        val s = ProductPhrase.split(t)
        assertEquals(t, "mleko3.2%", s.name.replace(" ", "").replace(',', '.'))
        assertNull(t, s.measure)
    }
    @Test fun percentWithSpace() = spaced("mleko 3,2 %")
    @Test fun spaceAfterComma() = spaced("mleko 3, 2%")
    @Test fun kitchenMeasure() {
        val v = ProductPhrase.split("1,5 szklanki mleka")
        assertEquals("mleka", v.name)
        assertEquals("1.5 szklanki", v.measure?.replace(',', '.'))
    }

    private fun ignore(text: String) = assertNull(text, CookingVoiceCommands.parse(text))
    @Test fun noCancellation() = ignore("nie anuluj minutnika")
    @Test fun noCancellation2() = ignore("nie wyłącz timera")
    @Test fun doNotExit() = ignore("nie zakończ gotowania")
    @Test fun doNotAdvance() = ignore("nie idź dalej")
    @Test fun overheard() = ignore("zaraz dalej to pokroimy")
    @Test fun negatedStep() = ignore("to nie jest następny krok")
    @Test fun realNext() = assertEquals(CookingVoiceAction.Next, CookingVoiceCommands.parse("przeczytaj następny krok"))
    @Test fun realCancel() = assertEquals(CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse("anuluj stoper"))
    @Test fun realClose() = assertEquals(CookingVoiceAction.Close, CookingVoiceCommands.parse("zakończ gotowanie"))
    @Test fun quarters() = assertEquals(CookingVoiceAction.StartTimer(45.0), CookingVoiceCommands.parse("minutnik na trzy kwadranse"))
    @Test fun quarterControl() = assertEquals(CookingVoiceAction.StartTimer(15.0), CookingVoiceCommands.parse("minutnik na kwadrans"))
    private fun hint(text: String, minutes: Double) =
        assertEquals(text, minutes, checkNotNull(TimerHints.minutesIn(text)), 0.00001)
    @Test fun hoursPlusMinutes() = hint("Gotuj 1 godzinę 30 minut", 90.0)
    @Test fun hoursAbbr() = hint("Piecz 1 h 15 min", 75.0)
    @Test fun minutesPlusSeconds() = hint("Duś 40 minut 30 sekund", 40.5)
    @Test fun decimalControl() = hint("Piecz 1,5 godziny", 90.0)
    @Test fun timeRange() = hint("Smaż 2–3 minuty", 3.0)
}
