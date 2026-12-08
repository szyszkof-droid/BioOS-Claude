package com.bioos.domain.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Zmiana typu posiłku i godziny wpisu (2e2): tylko dziś, nie później niż teraz, bez zmiany dnia; granice północy, przyszłość, brak typu, zmiana czasu. */
class LogMetaTest {
    private val utc = ZoneId.of("UTC")
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private fun ms(z: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) = LocalDateTime.of(y, mo, d, h, mi, s).atZone(z).toInstant().toEpochMilli()
    private val day = "2026-11-27"

    private fun apply(logTs: Long, type: String?, edit: LogMetaEdit, now: Long, z: ZoneId = utc, dayKey: String = day) = LogMeta.apply(dayKey, logTs, type, edit, now, z)

    @Test fun parsowanieGodziny() {
        assertEquals(740, LogMeta.parseTime("12:20")); assertEquals(545, LogMeta.parseTime("9:05")); assertEquals(0, LogMeta.parseTime("0:00")); assertEquals(1439, LogMeta.parseTime(" 23:59 "))
        for (bad in listOf("", "24:00", "12:60", "1220", "12.20", "12:5", "ab:cd", "-1:30", "12:200")) assertNull(bad, LogMeta.parseTime(bad))
        assertEquals("09:05", LogMeta.formatTime(545)); assertEquals("00:00", LogMeta.formatTime(0)); assertEquals("23:59", LogMeta.formatTime(1439))
    }

    @Test fun zmianaSamegoTypuZostawiaDokladnyZnacznikCzasu() {
        val ts = ms(utc, 2026, 11, 27, 12, 20, 32); val now = ms(utc, 2026, 11, 27, 13, 0)
        val r = apply(ts, null, LogMetaEdit("LUNCH", 740), now) as LogMetaResult.Ok
        assertEquals(ts, r.timestampMs); assertEquals("LUNCH", r.mealTypeId); assertTrue(r.typeChanged); assertTrue(!r.timeChanged)
    }

    @Test fun zmianaGodzinyWTymSamymDniuUstawiaSekundyNaZero() {
        val ts = ms(utc, 2026, 11, 27, 12, 20, 32); val now = ms(utc, 2026, 11, 27, 13, 0)
        val r = apply(ts, "BREAKFAST", LogMetaEdit("BREAKFAST", 8 * 60 + 5), now) as LogMetaResult.Ok
        assertEquals(ms(utc, 2026, 11, 27, 8, 5), r.timestampMs); assertTrue(r.timeChanged); assertTrue(!r.typeChanged)
        assertEquals(day, DayKeys.of(r.timestampMs, utc))
    }

    @Test fun godzinaPozniejszaNizTerazJestOdrzucona() {
        val ts = ms(utc, 2026, 11, 27, 12, 20); val now = ms(utc, 2026, 11, 27, 12, 30, 15)
        val r = apply(ts, "LUNCH", LogMetaEdit("LUNCH", 12 * 60 + 31), now)
        assertTrue(r is LogMetaResult.Rejected && r.message.contains("12:30"))
        assertTrue("dokładnie teraz (ta sama minuta) jest dozwolone", apply(ts, "LUNCH", LogMetaEdit("LUNCH", 12 * 60 + 30), now) is LogMetaResult.Ok)
        assertTrue(apply(ts, "LUNCH", LogMetaEdit("LUNCH", 23 * 60 + 59), now) is LogMetaResult.Rejected)
    }

    @Test fun granicaPolnocyPoczatekDniaDozwolonyIPrzyszloscOdrzucona() {
        val now = ms(utc, 2026, 11, 27, 0, 10); val ts = ms(utc, 2026, 11, 27, 0, 5)
        val ok = apply(ts, null, LogMetaEdit(null, 0), now) as LogMetaResult.Ok
        assertEquals(ms(utc, 2026, 11, 27, 0, 0), ok.timestampMs); assertEquals(day, DayKeys.of(ok.timestampMs, utc))
        assertTrue(apply(ts, null, LogMetaEdit(null, 11), now) is LogMetaResult.Rejected)
        val late = ms(utc, 2026, 11, 27, 23, 59, 30)
        val ok2 = apply(ms(utc, 2026, 11, 27, 23, 58), null, LogMetaEdit(null, 23 * 60 + 59), late) as LogMetaResult.Ok
        assertEquals(ms(utc, 2026, 11, 27, 23, 59), ok2.timestampMs); assertEquals("dzień wpisu bez zmian", day, DayKeys.of(ok2.timestampMs, utc))
    }

    @Test fun wpisZInnegoDniaNieJestEdytowalnyAniPrzedPolnocaniPoNiej() {
        val yesterdayTs = ms(utc, 2026, 11, 26, 23, 50)
        val r = apply(yesterdayTs, "DINNER", LogMetaEdit("LUNCH", 12 * 60), ms(utc, 2026, 11, 27, 0, 5), dayKey = "2026-11-26")
        assertTrue(r is LogMetaResult.Rejected && r.message.contains("dzisiaj"))
        assertTrue("sama zmiana typu też tylko dla dzisiejszych", apply(yesterdayTs, "DINNER", LogMetaEdit("LUNCH", 23 * 60 + 50), ms(utc, 2026, 11, 27, 0, 5), dayKey = "2026-11-26") is LogMetaResult.Rejected)
    }

    @Test fun brakTypuMoznaUstawicIWyczyscic() {
        val ts = ms(utc, 2026, 11, 27, 9, 0); val now = ms(utc, 2026, 11, 27, 10, 0)
        val set = apply(ts, null, LogMetaEdit("SNACK", 9 * 60), now) as LogMetaResult.Ok
        assertEquals("SNACK", set.mealTypeId); assertTrue(set.typeChanged)
        val clear = apply(ts, "SNACK", LogMetaEdit(null, 9 * 60), now) as LogMetaResult.Ok
        assertNull(clear.mealTypeId); assertTrue(clear.typeChanged)
        val same = apply(ts, null, LogMetaEdit(null, 9 * 60), now) as LogMetaResult.Ok
        assertTrue(!same.typeChanged && !same.timeChanged)
    }

    @Test fun nieznanyTypIGodzinaPozaZakresemSaOdrzucane() {
        val ts = ms(utc, 2026, 11, 27, 9, 0); val now = ms(utc, 2026, 11, 27, 10, 0)
        assertTrue(apply(ts, null, LogMetaEdit("BRUNCH", 9 * 60), now) is LogMetaResult.Rejected)
        assertTrue(apply(ts, null, LogMetaEdit(null, -1), now) is LogMetaResult.Rejected)
        assertTrue(apply(ts, null, LogMetaEdit(null, 1440), now) is LogMetaResult.Rejected)
    }

    @Test fun godzinaZLukiZmianyCzasuJestOdrzucanaNiePrzesuwana() {
        val springDay = "2026-03-29"                                  // Europa/Warszawa: 02:00 → 03:00, godziny 02:xx nie ma
        val ts = ms(warsaw, 2026, 3, 29, 1, 30); val now = ms(warsaw, 2026, 3, 29, 12, 0)
        val gap = LogMeta.apply(springDay, ts, null, LogMetaEdit(null, 2 * 60 + 30), now, warsaw)
        assertTrue(gap is LogMetaResult.Rejected && gap.message.contains("zmiana czasu"))
        val ok = LogMeta.apply(springDay, ts, null, LogMetaEdit(null, 3 * 60 + 30), now, warsaw) as LogMetaResult.Ok
        assertEquals(ms(warsaw, 2026, 3, 29, 3, 30), ok.timestampMs); assertEquals(springDay, DayKeys.of(ok.timestampMs, warsaw))
    }

    @Test fun minutaDniaIPodpisZeStrefy() {
        assertEquals(12 * 60 + 20, LogMeta.minuteOfDay(ms(warsaw, 2026, 11, 27, 12, 20, 59), warsaw))
        assertEquals(11 * 60 + 20, LogMeta.minuteOfDay(ms(warsaw, 2026, 11, 27, 12, 20), utc))
    }
}
