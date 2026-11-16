package com.bioos.domain.body

import com.bioos.domain.nutrition.WeightEntry
import com.bioos.ui.charts.ChartMath
import com.bioos.ui.charts.ChartPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMeasurementsTest {

    private fun r(a: Double?, b: Double?) = Reading(a, b)

    // ---------- odczyty i średnia ----------

    @Test fun `srednia z dwoch odczytow, jeden odczyt i brak`() {
        assertEquals(84.25, r(84.0, 84.5).average!!, 1e-9)
        assertEquals(84.0, r(84.0, null).average!!, 1e-9)
        assertEquals(84.5, r(null, 84.5).average!!, 1e-9)
        assertNull(r(null, null).average)
        assertEquals(0.5, r(84.0, 84.5).spread!!, 1e-9)
        assertNull(r(84.0, null).spread)
    }

    @Test fun `parsowanie pola - przecinek, kropka, puste i smieci`() {
        assertEquals(84.5, MeasurementRules.parseCm("84,5")!!, 1e-9)
        assertEquals(84.5, MeasurementRules.parseCm(" 84.5 ")!!, 1e-9)
        assertNull(MeasurementRules.parseCm(""))
        assertTrue(MeasurementRules.parseCm("abc")!!.isNaN())
    }

    // ---------- walidacja ----------

    @Test fun `pusty formularz to blad, jawny komunikat`() {
        val c = MeasurementRules.validate(mapOf(Site.WAIST to r(null, null)))
        assertFalse(c.ok)
        assertTrue(c.errors.single(), "co najmniej jeden pomiar" in c.errors.single())
    }

    @Test fun `zakresy na granicach - talia 40-200`() {
        assertTrue(MeasurementRules.validate(mapOf(Site.WAIST to r(40.0, 40.0))).ok)
        assertTrue(MeasurementRules.validate(mapOf(Site.WAIST to r(200.0, 200.0))).ok)
        assertFalse(MeasurementRules.validate(mapOf(Site.WAIST to r(39.9, 40.0))).ok)
        assertFalse(MeasurementRules.validate(mapOf(Site.WAIST to r(200.0, 200.1))).ok)
        assertTrue(MeasurementRules.validate(mapOf(Site.NECK to r(25.0, 25.0))).ok)
        assertFalse(MeasurementRules.validate(mapOf(Site.NECK to r(24.0, 24.0))).ok)
    }

    @Test fun `smiec w polu to blad z nazwa miejsca`() {
        val c = MeasurementRules.validate(mapOf(Site.CHEST to r(Double.NaN, 100.0)))
        assertTrue(c.errors.joinToString(), c.errors.any { it.startsWith("Klatka") && "nie jest liczba" in it })
    }

    @Test fun `roznica odczytow - do 1 cm bez uwag, powyzej 1 cm ostrzezenie, powyzej 3 cm blad`() {
        val ok = MeasurementRules.validate(mapOf(Site.WAIST to r(84.0, 85.0)))
        assertTrue(ok.ok); assertTrue(ok.warnings.isEmpty())
        val warn = MeasurementRules.validate(mapOf(Site.WAIST to r(84.0, 85.1)))
        assertTrue(warn.ok); assertTrue(warn.warnings.joinToString(), warn.warnings.single().contains("zmierz jeszcze raz"))
        val warnEdge = MeasurementRules.validate(mapOf(Site.WAIST to r(84.0, 87.0)))
        assertTrue(warnEdge.ok) // dokładnie 3 cm to jeszcze ostrzeżenie
        val err = MeasurementRules.validate(mapOf(Site.WAIST to r(84.0, 87.1)))
        assertFalse(err.ok); assertTrue(err.errors.joinToString(), "literówka" in err.errors.single())
    }

    @Test fun `jeden odczyt zamiast dwoch to ostrzezenie, nie blokada`() {
        val c = MeasurementRules.validate(mapOf(Site.WAIST to r(84.0, null)))
        assertTrue(c.ok)
        assertTrue(c.warnings.single(), "2x" in c.warnings.single())
    }

    @Test fun `proporcje talia do wzrostu i do bicepsa`() {
        assertEquals(0.5, MeasurementRules.waistToHeight(90.0, 180), 1e-9)
        assertEquals(2.4, MeasurementRules.waistToBiceps(84.0, 35.0), 1e-9)
    }

    // ---------- serie i zmiany ----------

    private fun m(day: String, waist: Double? = null, biceps: Double? = null) = BodyMeasurement(
        day, 0, buildMap {
            waist?.let { put(Site.WAIST, r(it, it)) }
            biceps?.let { put(Site.BICEPS, r(it, it)) }
        }
    )

    @Test fun `seria rosnaco po dacie, dni bez tego miejsca pomijane`() {
        val list = listOf(m("2026-03-15", waist = 83.0), m("2026-03-01", waist = 84.0, biceps = 35.0), m("2026-03-08", biceps = 35.5))
        assertEquals(listOf("2026-03-01" to 84.0, "2026-03-15" to 83.0), MeasurementSeries.series(Site.WAIST, list))
        assertEquals(listOf("2026-03-01" to 35.0, "2026-03-08" to 35.5), MeasurementSeries.series(Site.BICEPS, list))
    }

    @Test fun `zmiana wymaga odstepu - 1 tydzien to szum, 2 tygodnie to trend`() {
        val oneWeek = listOf(m("2026-03-01", waist = 84.0), m("2026-03-08", waist = 85.0))
        assertNull(MeasurementSeries.delta(Site.WAIST, oneWeek, minDays = 12, maxDays = 21))
        val twoWeeks = listOf(m("2026-03-01", waist = 84.0), m("2026-03-15", waist = 85.2))
        val d = MeasurementSeries.delta(Site.WAIST, twoWeeks, 12, 21)!!
        assertEquals(1.2, d.change, 1e-9)
        assertEquals(14, d.days)
    }

    @Test fun `granice okna dni - 12 wchodzi, 11 nie, 22 poza oknem`() {
        fun gap(days: Long) = listOf(m(com.bioos.domain.nutrition.DayKeys.plusDays("2026-03-30", -days), waist = 84.0), m("2026-03-30", waist = 85.0))
        assertNotNull(MeasurementSeries.delta(Site.WAIST, gap(12), 12, 21))
        assertNull(MeasurementSeries.delta(Site.WAIST, gap(11), 12, 21))
        assertNotNull(MeasurementSeries.delta(Site.WAIST, gap(21), 12, 21))
        assertNull(MeasurementSeries.delta(Site.WAIST, gap(22), 12, 21))
    }

    @Test fun `zmiana wybiera najstarszy pomiar w oknie - najdluzszy slad`() {
        val list = listOf(m("2026-03-01", waist = 84.0), m("2026-03-08", waist = 84.5), m("2026-03-15", waist = 85.0), m("2026-03-22", waist = 86.0))
        val d = MeasurementSeries.delta(Site.BICEPS.let { Site.WAIST }, list, 12, 28)!!
        assertEquals("2026-03-01", d.fromDay) // 21 dni wstecz
        assertEquals(2.0, d.change, 1e-9)
    }

    @Test fun `brak pomiarow lub jedno miejsce - null`() {
        assertNull(MeasurementSeries.delta(Site.WAIST, emptyList(), 12, 28))
        assertNull(MeasurementSeries.delta(Site.WAIST, listOf(m("2026-03-01", waist = 84.0)), 12, 28))
    }

    // ---------- waga: średnia 7 dni ----------

    @Test fun `srednia ruchoma 7 dni z wpisow w oknie`() {
        val w = listOf(WeightEntry("2026-03-01", 80f), WeightEntry("2026-03-02", 82f), WeightEntry("2026-03-09", 81f))
        val ma = WeightSeries.movingAverage(w)
        assertEquals(80.0, ma[0].second, 1e-9)
        assertEquals(81.0, ma[1].second, 1e-9)            // (80 + 82) / 2
        assertEquals(81.0, ma[2].second, 1e-9)            // 9.03: okno 3.03–9.03 → tylko ten wpis
        assertEquals(emptyList<Pair<String, Double>>(), WeightSeries.movingAverage(emptyList()))
    }

    // ---------- matematyka wykresu ----------

    @Test fun `zakres osi z marginesem, plaska seria dostaje sztuczny zakres, brak danych to null`() {
        val b = ChartMath.bounds(listOf(ChartPoint("2026-03-01", 80.0), ChartPoint("2026-03-08", 82.0)))!!
        assertEquals(79.8, b.minY, 1e-9); assertEquals(82.2, b.maxY, 1e-9)
        val flat = ChartMath.bounds(listOf(ChartPoint("2026-03-01", 80.0)))!!
        assertEquals(79.5, flat.minY, 1e-9); assertEquals(80.5, flat.maxY, 1e-9)
        assertNull(ChartMath.bounds(emptyList()))
    }

    @Test fun `wspolrzedne punktow - lewy dolny i prawy gorny, pojedynczy punkt na srodku`() {
        val pts = listOf(ChartPoint("2026-03-01", 80.0), ChartPoint("2026-03-11", 90.0))
        val b = ChartMath.Bounds(
            com.bioos.domain.nutrition.DayKeys.parse("2026-03-01").toEpochDay(), com.bioos.domain.nutrition.DayKeys.parse("2026-03-11").toEpochDay(), 80.0, 90.0
        )
        val first = ChartMath.toXY(pts[0], b, 100f, 50f)
        val last = ChartMath.toXY(pts[1], b, 100f, 50f)
        assertEquals(0f, first.x, 1e-3f); assertEquals(50f, first.y, 1e-3f)
        assertEquals(100f, last.x, 1e-3f); assertEquals(0f, last.y, 1e-3f)
        val single = ChartMath.bounds(listOf(pts[0]))!!
        assertEquals(50f, ChartMath.toXY(pts[0], single, 100f, 50f).x, 1e-3f)
    }

    @Test fun `zmiana w okresie wykresu`() {
        assertEquals(2.0, ChartMath.change(listOf(ChartPoint("a", 80.0), ChartPoint("b", 82.0)))!!, 1e-9)
        assertNull(ChartMath.change(listOf(ChartPoint("a", 80.0))))
    }
}
