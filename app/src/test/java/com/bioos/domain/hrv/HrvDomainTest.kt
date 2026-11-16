package com.bioos.domain.hrv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HrvDomainTest {

    // ---------- parser pakietu 0x2A37 ----------
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun `parser - tetno uint8 z jednym R-R w 1 na 1024 s`() {
        val p = HrPacketParser.parse(bytes(0x10, 60, 0x20, 0x03), 1000)!! // 0x0320 = 800 tików
        assertEquals(60, p.bpm); assertEquals(listOf(800), p.rrTicks); assertEquals(1000, p.timestampMs)
        assertEquals(781.25, p.rrMs.single(), 1e-9)
    }

    @Test fun `parser - uint16, energia i dwa R-R`() {
        // flagi: uint16 (0x01) + energia (0x08) + RR (0x10) = 0x19; bpm 300 = 0x012C
        val p = HrPacketParser.parse(bytes(0x19, 0x2C, 0x01, 0xAA, 0xBB, 0x00, 0x04, 0x10, 0x04), 5)!!
        assertEquals(300, p.bpm); assertEquals(listOf(1024, 1040), p.rrTicks)
    }

    @Test fun `parser - brak R-R gdy flaga wylaczona, nieparzysty koncowy bajt ignorowany`() {
        assertEquals(emptyList<Int>(), HrPacketParser.parse(bytes(0x00, 72), 1)!!.rrTicks)
        assertEquals(listOf(800), HrPacketParser.parse(bytes(0x10, 60, 0x20, 0x03, 0x99), 1)!!.rrTicks)
    }

    @Test fun `parser - uszkodzone pakiety daja null, nie wyjatek`() {
        assertNull(HrPacketParser.parse(ByteArray(0), 1))
        assertNull(HrPacketParser.parse(bytes(0x00), 1))          // brak bajtu tętna
        assertNull(HrPacketParser.parse(bytes(0x01, 0x40), 1))    // uint16 niepełne
    }

    // ---------- kodek surowych R-R ----------
    @Test fun `kodek R-R - round trip, pusta lista i jawny blad przy uszkodzeniu`() {
        val t = listOf(816, 820, 1024)
        assertEquals(t, RrCodec.decode(RrCodec.encode(t)))
        assertEquals(emptyList<Int>(), RrCodec.decode(RrCodec.encode(emptyList())))
        assertThrows(IllegalArgumentException::class.java) { RrCodec.decode("816,abc,820") }
    }

    // ---------- filtr artefaktów ----------
    @Test fun `filtr - rytm rowny nie ma artefaktow, RMSSD z naprzemiennych 800 i 820 to 20`() {
        val rr = List(20) { if (it % 2 == 0) 800.0 else 820.0 }
        val a = RrFilter.analyze(rr)
        assertEquals(0, a.artifactCount)
        assertEquals(20.0, Hrv.rmssd(rr, a.valid)!!, 1e-9)
    }

    @Test fun `filtr - pojedyncze pobudzenie dodatkowe jest odrzucone, a roznica przez dziure nie liczy sie do RMSSD`() {
        val rr = listOf(800.0, 820.0, 800.0, 480.0, 810.0, 830.0)
        val a = RrFilter.analyze(rr)
        assertEquals(listOf(true, true, true, false, true, true), a.valid)
        // pary: (0,1)=20, (1,2)=20, (4,5)=20; para (2,4) „przez dziurę” pominięta
        assertEquals(3, Hrv.validPairs(a.valid))
        assertEquals(20.0, Hrv.rmssd(rr, a.valid)!!, 1e-9)
    }

    @Test fun `filtr - granica 20 procent wlacznie, powyzej odrzuca (w obie strony)`() {
        assertEquals(listOf(true, true), RrFilter.analyze(listOf(1000.0, 1200.0)).valid)
        assertEquals(listOf(true, false), RrFilter.analyze(listOf(1000.0, 1201.0)).valid)
        assertEquals(listOf(true, true), RrFilter.analyze(listOf(1000.0, 800.0)).valid)
        assertEquals(listOf(true, false), RrFilter.analyze(listOf(1000.0, 799.0)).valid)
    }

    @Test fun `filtr - zakres fizjologiczny 300-2000 ms wlacznie`() {
        assertEquals(listOf(false), RrFilter.analyze(listOf(299.0)).valid)
        assertEquals(listOf(true), RrFilter.analyze(listOf(300.0)).valid)
        assertEquals(listOf(true), RrFilter.analyze(listOf(2000.0)).valid)
        assertEquals(listOf(false), RrFilter.analyze(listOf(2001.0)).valid)
    }

    @Test fun `filtr - po trzech kolejnych odrzuceniach przyjmuje nowy rytm, smieci spoza zakresu nie resetuja punktu odniesienia`() {
        assertEquals(listOf(true, false, false, true), RrFilter.analyze(listOf(1000.0, 1500.0, 1500.0, 1500.0)).valid)
        // trzy śmieci spoza zakresu nie zmieniają odniesienia: 1000 → 100 → 100 → 100 → 1010 (ważne)
        assertEquals(listOf(true, false, false, false, true), RrFilter.analyze(listOf(1000.0, 100.0, 100.0, 100.0, 1010.0)).valid)
    }

    @Test fun `filtr - parametry sa konfigurowalne (30 procent przepuszcza 25 procent)`() {
        val rr = listOf(1000.0, 1250.0)
        assertEquals(listOf(true, false), RrFilter.analyze(rr).valid)
        assertEquals(listOf(true, true), RrFilter.analyze(rr, RrFilterParams(maxJump = 0.30)).valid)
    }

    @Test fun `RMSSD - brak par to null, a srednie tetno z poprawnych uderzen`() {
        assertNull(Hrv.rmssd(listOf(800.0), listOf(true)))
        assertNull(Hrv.rmssd(listOf(800.0, 820.0), listOf(true, false)))
        assertEquals(75.0, Hrv.meanBpm(listOf(800.0, 800.0, 100.0), listOf(true, true, false))!!, 1e-9)
        assertNull(Hrv.meanBpm(listOf(100.0), listOf(false)))
    }

    // ---------- nagranie protokołu ----------
    private val fast = HrvProtocolParams(prepSec = 0, durationSec = 10, minValidPairs = 5, maxArtifactFraction = 0.15)

    /** Pakiety po jednym R-R co ~800 ms; ticks naprzemiennie 820/830 (800,78 i 810,55 ms → RMSSD 9,77). */
    private fun packets(count: Int, startTs: Long = 0, ticks: (Int) -> Int = { if (it % 2 == 0) 820 else 830 }) =
        (0 until count).map { HrPacket(startTs + it * 800L, 75, listOf(ticks(it))) }

    @Test fun `nagranie - kompletne po czasie z pakietow, wynik poprawny z RMSSD i tetnem`() {
        val rec = HrvRecording(fast)
        packets(12).forEach { rec.onPacket(it) } // 11 * 800 ms = 8,8 s
        assertFalse(rec.isComplete)
        rec.onPacket(HrPacket(12 * 800L, 75, listOf(820)))   // 9,6 s
        rec.onPacket(HrPacket(13 * 800L, 75, listOf(830)))   // 10,4 s
        assertTrue(rec.isComplete)
        val r = rec.result()
        assertEquals(HrvQuality.OK, r.quality); assertTrue(r.accepted)
        assertEquals(9.766, r.rmssdMs!!, 0.01)
        assertEquals(74, r.restingBpm) // 60000 / 805,66 ≈ 74,5 → 74 (zaokrąglenie do najbliższej, 74,47)
        assertEquals(14, r.totalBeats); assertEquals(14, r.validBeats)
        assertEquals(14, r.rawTicks.size)
    }

    @Test fun `nagranie - po zakonczeniu kolejne pakiety sa ignorowane`() {
        val rec = HrvRecording(fast)
        packets(14).forEach { rec.onPacket(it) }
        val n = rec.beatCount
        rec.onPacket(HrPacket(99_999, 75, listOf(820)))
        assertEquals(n, rec.beatCount)
    }

    @Test fun `nagranie - brak R-R, za malo uderzen i za duzo artefaktow to jawne odrzucenia z komunikatem`() {
        val none = HrvRecording(fast).result()
        assertEquals(HrvQuality.NO_RR, none.quality); assertFalse(none.accepted)
        assertTrue(none.message(fast), "R-R" in none.message(fast))

        val few = HrvRecording(fast); packets(4).forEach { few.onPacket(it) }
        assertEquals(HrvQuality.TOO_FEW_BEATS, few.result().quality)
        assertTrue(few.result().message(fast), "wymagane 5" in few.result().message(fast))

        val noisy = HrvRecording(fast)
        // co trzecie uderzenie to artefakt spoza zakresu (100 ms)
        packets(30) { if (it % 3 == 2) 102 else 820 }.forEach { noisy.onPacket(it) }
        val r = noisy.result()
        assertEquals(HrvQuality.TOO_MANY_ARTIFACTS, r.quality); assertFalse(r.accepted)
        assertTrue(r.message(fast), "29%" in r.message(fast) && "limit 15%" in r.message(fast))
    }

    @Test fun `nagranie - graniczny odsetek artefaktow 15 procent jest jeszcze przyjety, 16 nie`() {
        val params = HrvProtocolParams(prepSec = 0, durationSec = 200, minValidPairs = 10, maxArtifactFraction = 0.15)
        fun run(badEvery: Set<Int>): HrvResult {
            val rec = HrvRecording(params)
            packets(100) { if (it in badEvery) 102 else 820 }.forEach { rec.onPacket(it) }
            return rec.result()
        }
        assertEquals(HrvQuality.OK, run((0 until 15).map { it * 6 + 1 }.toSet()).quality)      // 15/100
        assertEquals(HrvQuality.TOO_MANY_ARTIFACTS, run((0 until 16).map { it * 6 + 1 }.toSet()).quality) // 16/100
    }

    @Test fun `nagranie - podglad artefaktow na zywo i znacznik ostatniego pakietu`() {
        val rec = HrvRecording(fast)
        assertEquals(0.0, rec.liveArtifactFraction(), 0.0); assertNull(rec.lastPacketTs)
        packets(4) { if (it == 2) 102 else 820 }.forEach { rec.onPacket(it) }
        assertEquals(0.25, rec.liveArtifactFraction(), 1e-9)
        assertEquals(3 * 800L, rec.lastPacketTs)
    }

    // ---------- polityka ponownego łączenia ----------
    @Test fun `ponowne laczenie - 1, 2, 4, 8, 16 s a potem stale 30 s`() {
        val p = ReconnectPolicy()
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L), (1..7).map { p.delayMs(it) })
        assertEquals(30000L, p.delayMs(500)) // bez przepełnienia
        assertThrows(IllegalArgumentException::class.java) { p.delayMs(0) }
    }

    // ---------- bateria H9 ----------
    private val day = 24L * 3600 * 1000

    @Test fun `bateria - nieznana data, swieza, graniczne 30 dni do wymiany i po terminie`() {
        val now = 1_000L * day
        assertEquals(BatteryReminder.Level.UNKNOWN, BatteryReminder.status(null, now).level)
        assertEquals(BatteryReminder.Level.OK, BatteryReminder.status(now, now).level)
        assertEquals(BatteryReminder.Level.OK, BatteryReminder.status(now - 334 * day, now).level)
        val soon = BatteryReminder.status(now - 335 * day, now)
        assertEquals(BatteryReminder.Level.SOON, soon.level); assertEquals(30, soon.daysLeft)
        assertEquals(BatteryReminder.Level.OVERDUE, BatteryReminder.status(now - 365 * day, now).level)
        val over = BatteryReminder.status(now - 400 * day, now)
        assertEquals(BatteryReminder.Level.OVERDUE, over.level)
        assertTrue(over.message, "CR2025" in over.message && "400 dni" in over.message)
        assertNotNull(BatteryReminder.status(now + day, now).daysSince) // data z przyszłości nie daje ujemnych dni
        assertEquals(0, BatteryReminder.status(now + day, now).daysSince)
    }
}
