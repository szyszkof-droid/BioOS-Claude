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

    @Test fun `zakonczona sesja - data, czas trwania, dystans z przecinkiem i tempo`() {
        val r = CardioSessionRow(1, ms(9, 15), ms(9, 27), 3210.0)
        assertEquals("28.11.2026 09:15 • 12 min • 3,21 km • 3:44 /km", CardioSessionText.line(r, warsaw)); assertFalse(r.active)
    }

    @Test fun `zakonczona sesja z tetnem oraz granice 100 m i 30 s dla tempa`() {
        val withHr = CardioSessionRow(3, ms(9, 15), ms(9, 27), 3210.0, avgBpm = 129)
        assertEquals("28.11.2026 09:15 • 12 min • 3,21 km • śr. 129 bpm • 3:44 /km", CardioSessionText.line(withHr, warsaw))
        val shortDist = CardioSessionRow(4, ms(9, 15), ms(9, 20), 99.0, avgBpm = 125)
        assertEquals("28.11.2026 09:15 • 5 min • 0,10 km • śr. 125 bpm", CardioSessionText.line(shortDist, warsaw))
        val shortTime = CardioSessionRow(5, ms(9, 15), ms(9, 15) + 29_000L, 200.0)
        assertEquals("28.11.2026 09:15 • < 1 min • 0,20 km", CardioSessionText.line(shortTime, warsaw))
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

    @Test fun `zakonczona sesja ze wskaznikami Z2 i dryfem Pa_HR`() {
        val r = CardioSessionRow(6, ms(9, 15), ms(9, 45), 5000.0, avgBpm = 131, zone2Pct = 88, hrDriftPct = 3.4)
        assertEquals("28.11.2026 09:15 • 30 min • 5,00 km • śr. 131 bpm • 6:00 /km • Z2 88% • dryf +3,4%", CardioSessionText.line(r, warsaw))
        val pahr = CardioSessionRow(7, ms(9, 15), ms(9, 45), 5000.0, avgBpm = 131, zone2Pct = 88, hrDriftPct = 3.4, driftKind = DriftKind.PA_HR, metersPerBeat = 1.27, hrr60DropBpm = 24)
        assertEquals("28.11.2026 09:15 • 30 min • 5,00 km • śr. 131 bpm • 6:00 /km • Z2 88% • Pa:HR +3,4% • 1,27 m/skurcz • HRR60 −24 bpm", CardioSessionText.line(pahr, warsaw))
    }

    @Test fun `teksty zatwierdzone`() {
        assertEquals("Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć.", CardioSessionText.DELETE_CONFIRM)
    }
}
