package com.bioos.domain.nutrition

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.AmountResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** Wejście ekranu „Dziennik: edycja wpisu” (2e1): pola ilości z jednostkami → gramy, podtytuł nagłówka. */
class LogEditInputsTest {
    private val refs = listOf(IngredientRef(1, "Ryż", 100.0), IngredientRef(2, "Olej", 10.0))

    @Test fun formatGramowDoPola() {
        assertEquals("100", LogEditInputs.fmt(100.0)); assertEquals("12,5", LogEditInputs.fmt(12.5))      // przecinek dziesiętny w nowym interfejsie
    }

    @Test fun poprawneGramyIJednostkiPrzechodzaNaGramy() {
        val eff = LogEditInputs.effective(refs, listOf("150", "10 g"))!!
        assertEquals(listOf(150.0, 10.0), eff.map { it.grams }); assertEquals(listOf(1L, 2L), eff.map { it.productId })
        assertEquals(150.0, (LogEditInputs.results(refs, listOf("150", "10"))[0] as AmountResult.Ok).grams, 1e-9)
    }

    @Test fun plynZDanychGestosciPrzechodziZOznaczeniemZalozenia() {
        val r = LogEditInputs.results(listOf(IngredientRef(2, "Mleko", 100.0)), listOf("200 ml"))[0] as AmountResult.Ok
        assertEquals(206.0, r.grams, 1e-6); assertTrue(r.assumed)
    }

    @Test fun pustePoleINiepoprawnaIloscBlokujaPrzeliczenie() {
        assertNull(LogEditInputs.effective(refs, listOf("150", "")))
        assertNull(LogEditInputs.effective(refs, listOf("150", "abc")))
        assertNull(LogEditInputs.effective(refs, listOf("0", "10")))
        assertNull(LogEditInputs.effective(refs, listOf("20000", "10")))
        assertNull(LogEditInputs.effective(emptyList(), emptyList()))
        assertTrue(LogEditInputs.results(refs, listOf("150", ""))[1] == null)
    }

    @Test fun miaraBezGestosciToProsbaOGramyNieDomyslne1gNaMl() {
        assertTrue(LogEditInputs.results(listOf(IngredientRef(5, "Mąka", 50.0)), listOf("1 szklanka"))[0] is AmountResult.Bad)
        assertTrue(LogEditInputs.results(listOf(IngredientRef(5, "Jajko", 50.0)), listOf("2 szt."))[0] is AmountResult.Bad)
    }

    @Test fun zmianaWykrywanaPoGramaturzeIProdukcie() {
        assertFalse(LogEditInputs.changed(refs, refs))
        assertTrue(LogEditInputs.changed(refs, refs.map { it.copy(grams = it.grams + 1) }))
        assertTrue(LogEditInputs.changed(refs, listOf(refs[0].copy(productId = 9), refs[1])))
        assertTrue(LogEditInputs.changed(refs, null))
    }

    @Test fun podtytulNaglowkaZTypemGodzinaIDniem() {
        val utc = TimeZone.getTimeZone("UTC")
        val ts = 1_800_000_000_000L + 10 * 3_600_000L           // dowolny moment; godzina z podanej strefy
        val h = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).apply { timeZone = utc }.format(java.util.Date(ts))
        assertEquals("śniadanie · $h · dziś", LogEditHeader.subtitle("BREAKFAST", ts, "2026-11-27", "2026-11-27", utc))
        assertEquals("bez typu posiłku · $h · 26.11.2026", LogEditHeader.subtitle(null, ts, "2026-11-26", "2026-11-27", utc))
    }
}
