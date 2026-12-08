package com.bioos.domain.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Tekst wiersza „Ostatnie sesje” (3.7b): data dd.mm.rrrr, czas, dystans z przecinkiem, sesja trwająca. */
class CardioSessionTextTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun ms(h: Int, m: Int) = ZonedDateTime.of(2026, 11, 28, h, m, 0, 0, warsaw).toInstant().toEpochMilli()

    @Test fun `zakonczona sesja - data, czas trwania i dystans z przecinkiem`() {
        val r = CardioSessionRow(1, ms(9, 15), ms(9, 27), 3210.0)
        assertEquals("28.11.2026 09:15 • 12 min • 3,21 km", CardioSessionText.line(r, warsaw)); assertFalse(r.active)
    }

    @Test fun `sesja trwajaca - bez czasu i dystansu, oznaczona jako aktywna`() {
        val r = CardioSessionRow(2, ms(9, 15), null, 0.0)
        assertEquals("28.11.2026 09:15 • trwa", CardioSessionText.line(r, warsaw)); assertTrue(r.active)
    }

    @Test fun `czas trwania - krotszy niz minuta, minuty, godziny, ujemny jak zero`() {
        assertEquals("< 1 min", CardioSessionText.duration(45_000)); assertEquals("1 min", CardioSessionText.duration(60_000)); assertEquals("59 min", CardioSessionText.duration(59 * 60_000L))
        assertEquals("1 h 0 min", CardioSessionText.duration(60 * 60_000L)); assertEquals("2 h 5 min", CardioSessionText.duration(125 * 60_000L)); assertEquals("< 1 min", CardioSessionText.duration(-5_000))
    }

    @Test fun `dystans - zero i zaokraglenie do 10 m`() {
        assertEquals("0,00 km", CardioSessionText.km(0.0)); assertEquals("0,01 km", CardioSessionText.km(14.0)); assertEquals("12,35 km", CardioSessionText.km(12345.0))
    }

    @Test fun `teksty zatwierdzone`() {
        assertEquals("Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć.", CardioSessionText.DELETE_CONFIRM)
    }
}
