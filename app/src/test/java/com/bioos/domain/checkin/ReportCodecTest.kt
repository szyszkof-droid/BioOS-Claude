package com.bioos.domain.checkin

import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.SetRecord
import com.bioos.domain.strength.StrengthTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertThrows

class ReportCodecTest {

    private val full = CorrectionReport(
        goal = Goal.CUT, verdictKind = VerdictKind.CHANGES, verdict = "Redukcja stoi — zmieniam „kalorie” i ćwiczenia.",
        changes = listOf(
            Change.KcalOffset(8, -450, -50, "kcal tekst"),
            Change.Volume(9, MuscleGroup.BACK, 2, false, "objętość tekst", lagging = false),
            Change.Volume(5, MuscleGroup.BICEPS, 3, true, "biceps tekst", lagging = true),
            Change.Deload(0, "deload tekst"),
            Change.StepsAdvice(8, 2000, "kroki tekst")
        ),
        deferred = listOf(Deferred("a", "b")), unchanged = listOf("u1", "u2"), advice = listOf("rada"), trends = listOf("t1"), matchedRules = listOf(8, 9)
    )

    @Test fun `raport przechodzi przez JSON bez utraty - wszystkie typy zmian, polskie znaki i cudzyslowy`() {
        val back = ReportCodec.decodeReport(ReportCodec.encodeReport(full))
        assertEquals(full, back)
    }

    @Test fun `decyzje przechodza przez JSON, takze notatka null`() {
        val d = listOf(ChangeDecision(), ChangeDecision(DecisionStatus.ACCEPTED, "Dodano 2 serie"), ChangeDecision(DecisionStatus.REJECTED))
        assertEquals(d, ReportCodec.decodeDecisions(ReportCodec.encodeDecisions(d)))
        assertEquals(emptyList<ChangeDecision>(), ReportCodec.decodeDecisions(ReportCodec.encodeDecisions(emptyList())))
    }

    @Test fun `decyzja z dniem akceptacji przechodzi przez JSON, a stary JSON bez tego pola daje null`() {
        val d = listOf(ChangeDecision(DecisionStatus.ACCEPTED, "Naddatek +150 kcal", decidedOnDayKey = "2026-03-27"), ChangeDecision(DecisionStatus.REJECTED), ChangeDecision())
        val json = ReportCodec.encodeDecisions(d)
        assertEquals(d, ReportCodec.decodeDecisions(json))
        assertTrue(json, "\"decidedOnDayKey\":\"2026-03-27\"" in json)

        // zapis sprzed pola decidedOnDayKey (kolumna tekstowa w Room bez zmiany schematu)
        val old = """[{"status":"ACCEPTED","note":"Naddatek +150 kcal"},{"status":"REJECTED","note":null},{"status":"PENDING","note":null}]"""
        val decoded = ReportCodec.decodeDecisions(old)
        assertEquals(listOf(ChangeDecision(DecisionStatus.ACCEPTED, "Naddatek +150 kcal"), ChangeDecision(DecisionStatus.REJECTED), ChangeDecision()), decoded)
        assertNull(decoded[0].decidedOnDayKey)
        assertNull(ReportCodec.decodeDecisions("""[{"status":"ACCEPTED","note":"x","decidedOnDayKey":null}]""").single().decidedOnDayKey)
    }

    @Test fun `nieznany typ zmiany w JSON to jawny wyjatek, a nie ciche pominiecie`() {
        val json = ReportCodec.encodeReport(full).replace("\"type\":\"kcal\"", "\"type\":\"kosmos\"")
        assertThrows(IllegalArgumentException::class.java) { ReportCodec.decodeReport(json) }
    }

    @Test fun `klucz tygodnia to poniedzialek`() {
        assertEquals("2026-03-16", WeekKeys.of("2026-03-22")) // niedziela
        assertEquals("2026-03-16", WeekKeys.of("2026-03-16")) // poniedziałek
        assertEquals("2026-03-16", WeekKeys.of("2026-03-18"))
        assertEquals("2026-03-23", WeekKeys.of("2026-03-23"))
        assertEquals("2025-12-29", WeekKeys.of("2026-01-01")) // przełom roku
    }

    @Test fun `stored report - anyDecided`() {
        val r = StoredReport(1, "2026-03-16", "2026-03-22", 0, null, full, listOf(ChangeDecision(), ChangeDecision()))
        assertFalse(r.anyDecided)
        assertTrue(r.copy(decisions = listOf(ChangeDecision(), ChangeDecision(DecisionStatus.REJECTED))).anyDecided)
    }

    // ---------- trend siły ----------

    private val day = 24L * 3600 * 1000
    private val now = 100 * day
    private fun rec(key: String, session: Long, daysAgo: Int, kg: Float, reps: Int) = SetRecord(key, session, now - daysAgo * day, kg, reps, 2)

    private fun lift(key: String, prior: Float, recent: Float, base: Long) = listOf(
        rec(key, base + 1, 50, prior, 8), rec(key, base + 2, 40, prior, 8), rec(key, base + 3, 20, recent, 8), rec(key, base + 4, 10, recent, 8)
    )

    @Test fun `trend sily - srednia zmiana, najslabsza grupa to ta z najwiekszym spadkiem`() {
        val r = StrengthTrend.compute(lift("bench_bb", 100f, 90f, 0) + lift("squat_bb", 100f, 97f, 10) + lift("row_bb", 100f, 102f, 20), now)
        assertEquals(3, r.compared)
        assertEquals(-0.037, r.changePct!!, 0.002) // (−10% −3% +2%) / 3
        assertEquals(MuscleGroup.CHEST, r.weakestGroup) // bench_bb → klatka
    }

    @Test fun `trend sily - wymaga min 2 cwiczen i 2 sesji w kazdym oknie, wlasne cwiczenia sa pomijane`() {
        assertNull(StrengthTrend.compute(lift("bench_bb", 100f, 90f, 0), now).changePct) // 1 ćwiczenie
        val oneSession = lift("squat_bb", 100f, 90f, 10).filterNot { it.sessionId == 14L }
        assertNull(StrengthTrend.compute(lift("bench_bb", 100f, 90f, 0) + oneSession, now).changePct)
        assertNull(StrengthTrend.compute(lift("custom:moje", 100f, 90f, 0) + lift("custom:inne", 100f, 90f, 10), now).changePct)
    }

    @Test fun `trend sily - wzrost nie daje najslabszej grupy`() {
        val r = StrengthTrend.compute(lift("bench_bb", 100f, 110f, 0) + lift("squat_bb", 100f, 105f, 10), now)
        assertTrue(r.changePct!! > 0)
        assertNull(r.weakestGroup)
    }
}
