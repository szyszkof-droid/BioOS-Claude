package com.bioos.domain.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Karta „Serie” (2h): aktywacja, pierwszy tydzień zbierania danych, rzadko zapisywana waga, przejście po 7 dniach, dzień bieżący nieoceniany, wpisy, tarcza, zawieszenie, teksty. */
class SeriesCardTest {
    private val act = LocalDate.of(2026, 11, 28)
    private fun d(n: Int) = act.plusDays(n.toLong())
    private fun build(today: LocalDate, weight: Map<LocalDate, Boolean> = emptyMap(), entries: Map<LocalDate, Boolean> = emptyMap()) = SeriesCard.build(act, today, weight, entries)
    private fun w(rows: List<SeriesRow>) = rows.single { it.kind == SeriesKind.WEIGHT_LOG }
    private fun e(rows: List<SeriesRow>) = rows.single { it.kind == SeriesKind.ENTRIES_COMPLETE }

    @Test fun `dwie serie w kolejnosci - waga rano i kompletne wpisy, bez kalorii treningu cardio i krokow`() {
        val kinds = build(act).map { it.kind }
        assertEquals(listOf(SeriesKind.WEIGHT_LOG, SeriesKind.ENTRIES_COMPLETE), kinds)
    }

    @Test fun `aktywacja - dzien pierwszego pokazania - brak danych to start a nie 0 dni`() {
        val rows = build(act)
        assertEquals(SeriesCard.START_TEXT, w(rows).headline); assertEquals(SeriesCard.START_TEXT, e(rows).headline)
        assertEquals(SeriesRowState.START, e(rows).state); assertFalse(rows.any { it.headline.contains("0 dni") })
    }

    @Test fun `brak oceny wstecznej - dane sprzed aktywacji sie nie licza`() {
        val before = (1..10).associate { act.minusDays(it.toLong()) to true }
        val rows = build(d(3), weight = before, entries = before)
        assertEquals(SeriesCard.START_TEXT, e(rows).headline); assertEquals(SeriesCard.START_TEXT, w(rows).headline)
    }

    @Test fun `pierwszy tydzien - waga zbiera dane N z 7 bez wpadek`() {
        val some = mapOf(d(0) to true, d(1) to true, d(2) to false, d(3) to true)
        val r = w(build(d(4), weight = some))
        assertEquals(SeriesRowState.GATHERING, r.state); assertEquals("Zbieranie danych: waga w 3 z 7 dni", r.headline); assertNull(r.detail)
        assertEquals("zero zapisów = start, nie '0 z 7'", SeriesCard.START_TEXT, w(build(d(4))).headline)
        assertEquals("ostatni dzień zbierania (aktywacja + 6, yesterday = +6)", SeriesRowState.GATHERING, w(build(d(7), weight = some)).state)
    }

    @Test fun `przejscie po 7 dniach - pierwszy oceniony dzien to aktywacja plus 7 przy dzis aktywacja plus 8`() {
        val all = (0..7).associate { d(it) to true }
        val r = w(build(d(8), weight = all))
        assertEquals(SeriesRowState.ACTIVE, r.state); assertEquals("1 dzień", r.headline); assertEquals("zaczynasz serię", r.badge); assertNull(r.rank)
    }

    @Test fun `rzadko zapisywana waga - po tygodniu zbierania pierwsza wpadka z powodem a tarcza chroni serie`() {
        val rare = mapOf(d(0) to true, d(2) to true, d(4) to true, d(6) to true, d(7) to false)
        val r = w(build(d(8), weight = rare))
        assertEquals(SeriesRowState.ACTIVE, r.state); assertEquals("0 dni", r.headline)
        assertTrue(r.detail!!, r.detail!!.contains("waga zapisana tylko w"))
        assertTrue("pierwsza wpadka zużywa tarczę", r.shieldText!!.startsWith("Tarcza zużyta"))
    }

    @Test fun `dzis jest w toku - nieoceniany - seria liczy dni do wczoraj`() {
        val rows = (0..6).associate { d(it) to true }
        assertEquals("3 dni (aktywacja..+2), dziś (+3) nie liczy się", "3 dni", e(build(d(3), entries = rows)).headline)
        val withTodayFail = rows + (d(3) to false)
        assertEquals("zapisy dzisiejsze nie zmieniają oceny", "3 dni", e(build(d(3), entries = withTodayFail)).headline)
    }

    @Test fun `wpisy - ranga Braz od 3 dni, do nastepnej, nizej zaczynasz serie`() {
        val ok = (0..5).associate { d(it) to true }
        val two = e(build(d(2), entries = ok)); assertEquals("2 dni", two.headline); assertEquals("zaczynasz serię", two.badge); assertNull(two.rank)
        val three = e(build(d(3), entries = ok)); assertEquals(Rank.BRONZE, three.rank); assertEquals("Brąz", three.badge); assertEquals("do następnej (Srebro): 6 dni", three.nextText)
        assertEquals("Tarcza gotowa", three.shieldText)
    }

    @Test fun `dzien niepelny w serii wpisow - wpadka z neutralnym tekstem bez zachety do jedzenia`() {
        val rows = mapOf(d(0) to true, d(1) to true, d(2) to true, d(3) to false)
        val r = e(build(d(4), entries = rows))
        assertEquals(Rank.BRONZE, r.rank); assertEquals("3 dni", r.headline)   // pierwsza wpadka: tarcza, seria bez zmian
        assertTrue(r.detail!!, r.detail!!.contains("zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane"))
        val low = r.detail!!.lowercase()
        listOf("jedz", "zjedz", "więcej jedzenia", "mniej jedzenia", "dojedz", "najedz").forEach { assertFalse(it, low.contains(it)) }
    }

    @Test fun `druga wpadka w 7 dniach skraca serie o polowe a tarcza zuzyta`() {
        val rows = (0..9).associate { d(it) to true } + (d(4) to false) + (d(6) to false)
        val r = e(build(d(10), entries = rows))
        // dni 0-3 zaliczone (4), wpadka d4 = tarcza, d5 (5), wpadka d6 w 7 dniach = połowa (2), dni 7-9 (+3) = 5
        assertEquals("5 dni", r.headline)
        assertTrue(r.shieldText!!.startsWith("Tarcza zużyta")); assertNotNull(r.detail)
    }

    @Test fun `zawieszenie - dni bez wpisow nie przerywaja ani nie wydluzaja serii`() {
        val rows = mapOf(d(0) to true, d(1) to true, d(2) to true, d(5) to true)   // dni 3 i 4 bez wiersza
        val r = e(build(d(6), entries = rows)); assertEquals("4 dni", r.headline); assertNull(r.detail)
    }

    @Test fun `zmiana dnia - wczorajszy dzien zostaje oceniony dopiero gdy staje sie wczoraj`() {
        val rows = mapOf(d(0) to true, d(1) to true)
        assertEquals("1 dzień", e(build(d(1), entries = rows)).headline)       // dziś = +1: oceniony tylko dzień aktywacji
        assertEquals("2 dni", e(build(d(2), entries = rows)).headline)         // po północy +1 jest już wczoraj
    }

    @Test fun `liczba dni - odmiana`() {
        assertEquals("1 dzień", SeriesCard.days(1)); assertEquals("2 dni", SeriesCard.days(2)); assertEquals("5 dni", SeriesCard.days(5)); assertEquals("0 dni", SeriesCard.days(0))
    }

    @Test fun `odnowienie liczy sie od ostatniej wpadki a data zuzycia zostaje przy ochronionej`() {
        val rows = (0..3).associate { d(it) to true } + (d(4) to false) + (d(6) to false)
        val shield = e(build(d(9), entries = rows)).usedShield!!
        assertEquals(d(4), shield.use.date)
        assertEquals(d(6), shield.subsequentFailure!!.date)
        assertEquals(d(13), shield.returnsOn)
        assertEquals(4, shield.daysRemaining)
        assertEquals(1, e(build(d(12), entries = rows)).usedShield!!.daysRemaining)
        val recovered = e(build(d(13), entries = rows))
        assertNull(recovered.usedShield)
        assertEquals("Tarcza gotowa", recovered.shieldText)
        val nextUse = e(build(d(14), entries = rows + (d(13) to false))).usedShield!!
        assertEquals(d(13), nextUse.use.date)
        assertNull(nextUse.subsequentFailure)
    }

    @Test fun `silnik z aktywacja - waga i wpisy - granice`() {
        val rows = (0..13).associate { d(it) to true }
        val wd = Streaks.weightDays(d(0), d(13), rows, act)
        assertTrue("pierwsze 7 dni to brak danych", wd.take(7).all { it.outcome == DayOutcome.NO_DATA })
        assertEquals(DayOutcome.SUCCESS, wd[7].outcome)
        assertEquals("bez aktywacji silnik działa jak dotąd", DayOutcome.SUCCESS, Streaks.weightDays(d(0), d(13), rows).first { it.date == d(6) }.outcome)
    }

    @Test fun `teksty serii nie sugeruja ilosci jedzenia`() {
        val all = StreakTexts.rank.values + listOf(StreakTexts.FIRST_FAILURE, StreakTexts.SECOND_FAILURE)
        val banned = listOf("jedz", "zjedz", "kcal", "kalori", "porcj", "gram", "głod", "tłuszcz", "białk", "węgl", "schud", "przytyj")
        all.forEach { t -> banned.forEach { b -> assertFalse("„$t” zawiera „$b”", t.lowercase().contains(b)) } }
    }
}
