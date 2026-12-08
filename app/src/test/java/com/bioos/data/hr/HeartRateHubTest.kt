package com.bioos.data.hr

import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.SensorStatus
import com.bioos.domain.hrv.HrPacket
import com.bioos.sensors.HrLink
import com.bioos.sensors.MockHeartRateSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateHubTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val bus = BioEventBus()
    private val source = MockHeartRateSource()

    /**
     * Testy wołające onPacket/onLink/tick wprost są DETERMINISTYCZNE: hub dostaje zakończony scope, więc jego korutyny z init
     * (odbiór pakietów i łącza, tick co 1 s na zegarze rzeczywistym) nie startują. Wcześniej działały równolegle z testem:
     * początkowy stan łącza (DISCONNECTED) docierał asynchronicznie i czyścił okno / zmieniał status, a tick z prawdziwym zegarem
     * (~1,7e12 ms) przy sztucznych znacznikach czasu (10 000 ms) od razu ustawiał STALE.
     */
    private val hub = HeartRateHub(source, bus, CoroutineScope(Job().also { it.cancel() }), clock = { 0L })

    /** Hub z działającymi korutynami (tylko do testów okablowania z MockHeartRateSource). */
    private fun liveHub() = HeartRateHub(source, bus, scope)

    private fun p(ts: Long, ms: Double, bpm: Int = 75) = HrPacket(ts, bpm, listOf(Math.round(ms * 1024.0 / 1000.0).toInt()))

    private fun feed(count: Int, startTs: Long = 1_000, a: Double = 800.0, b: Double = 820.0): Long {
        var ts = startTs
        repeat(count) { ts += 800; hub.onPacket(p(ts, if (it % 2 == 0) a else b)) }
        return ts
    }

    private suspend fun awaitTrue(what: String, cond: () -> Boolean) = withTimeout(5_000) {
        while (!cond()) kotlinx.coroutines.delay(20)
    }.also { assertTrue(what, cond()) }

    @Test fun `pakiet daje status LIVE z tetnem i oknem R-R, RMSSD dopiero po min 10 parach`() {
        feed(5)
        assertEquals(SensorStatus.LIVE, bus.heartRate.value.status)
        assertEquals(75, bus.heartRate.value.bpm); assertEquals(5, bus.heartRate.value.rrCountInWindow)
        assertNull(bus.heartRate.value.rmssdMs) // 4 pary < 10
        feed(20, startTs = 5_000)
        assertEquals(20.5, bus.heartRate.value.rmssdMs!!, 1.0) // 819 i 840 tików → 799,8 i 820,3 ms
    }

    @Test fun `artefakt R-R jest liczony i opisany, a nie psuje RMSSD i wypada po 60 czystych uderzeniach oraz przy rozlaczeniu`() {
        feed(20)
        val before = bus.heartRate.value.rmssdMs!!
        hub.onPacket(p(30_000, 480.0)) // pobudzenie dodatkowe
        val s = bus.heartRate.value
        assertEquals(1, s.rhythmJumpsCount)
        assertTrue(s.latestRhythmNote, "artefakt" in s.latestRhythmNote && "20%" in s.latestRhythmNote)
        assertEquals(before, s.rmssdMs!!, 1.0)
        assertEquals(21, s.rrCountInWindow)
        // po 60 czystych uderzeniach artefakt wypada z okna, więc licznik wraca do 0
        feed(HeartRateHub.WINDOW_SIZE, startTs = 40_000)
        assertEquals(0, bus.heartRate.value.rhythmJumpsCount)
        // nowy artefakt i rozłączenie → licznik również zerowany
        hub.onPacket(p(120_000, 480.0))
        assertEquals(1, bus.heartRate.value.rhythmJumpsCount)
        hub.onLink(HrLink(SensorStatus.DISCONNECTED, "Rozłączono"))
        assertEquals(0, bus.heartRate.value.rhythmJumpsCount)
    }

    @Test fun `okno R-R ma limit 60 uderzen`() {
        feed(100)
        assertEquals(HeartRateHub.WINDOW_SIZE, bus.heartRate.value.rrCountInWindow)
    }

    @Test fun `tetno 0 to brak kontaktu elektrod, nie LIVE`() {
        hub.onPacket(HrPacket(1_000, 0, emptyList()))
        assertEquals(SensorStatus.CONNECTED_NO_DATA, bus.heartRate.value.status)
        assertTrue(bus.heartRate.value.statusNote, "kontaktu" in bus.heartRate.value.statusNote)
        assertNull(bus.heartRate.value.bpm)
    }

    @Test fun `stale po 5 sekundach bez pakietu - granica wlacznie, potem STALE z opisem`() {
        hub.onPacket(p(10_000, 800.0))
        hub.tick(15_000) // dokładnie 5 s
        assertEquals(SensorStatus.LIVE, bus.heartRate.value.status)
        hub.tick(16_000)
        assertEquals(SensorStatus.STALE, bus.heartRate.value.status)
        assertTrue(bus.heartRate.value.statusNote, "6s" in bus.heartRate.value.statusNote)
        assertFalse(bus.heartRate.value.isFresh(16_000))
    }

    @Test fun `utrata lacza czyści okno i pokazuje stan, a CONNECTED_NO_DATA nie obnizy LIVE`() {
        feed(15)
        hub.onLink(HrLink(SensorStatus.CONNECTED_NO_DATA, "Połączono"))
        assertEquals(SensorStatus.LIVE, bus.heartRate.value.status)
        hub.onLink(HrLink(SensorStatus.CONNECTING, "Ponowne łączenie (próba 1) za 1 s"))
        assertEquals(SensorStatus.CONNECTING, bus.heartRate.value.status)
        assertTrue(bus.heartRate.value.statusNote, "Ponowne łączenie" in bus.heartRate.value.statusNote)
        feed(3, startTs = 50_000)
        assertEquals(3, bus.heartRate.value.rrCountInWindow) // okno zaczęło się od nowa
    }

    @Test fun `odbiorcy surowych pakietow - dostaja pakiety, mozna ich odpiac, wyjatek jednego nie psuje reszty`() {
        val got = mutableListOf<HrPacket>()
        val off = hub.addListener { got += it }
        hub.addListener { throw IllegalStateException("zepsuty odbiorca") }
        hub.onPacket(p(1_000, 800.0))
        assertEquals(1, got.size)
        assertEquals(SensorStatus.LIVE, bus.heartRate.value.status) // hub działa mimo wyjątku
        off()
        hub.onPacket(p(2_000, 800.0))
        assertEquals(1, got.size)
    }

    // ---------- z MockHeartRateSource (okablowanie przepływów) ----------

    @Test fun `MockHeartRateSource - pakiety ze zrodla trafiaja na magistrale`() = runBlocking {
        liveHub()
        awaitTrue("hub podpięty") { source.subscribers >= 1 }
        val end = source.playRr(List(30) { if (it % 2 == 0) 800.0 else 820.0 }, startTs = 1_000)
        awaitTrue("ostatni pakiet dotarł") { bus.heartRate.value.lastPacketTimestampMs == end }
        assertEquals(SensorStatus.LIVE, bus.heartRate.value.status)
        assertEquals(end, bus.heartRate.value.lastPacketTimestampMs)
        assertEquals(20.5, bus.heartRate.value.rmssdMs!!, 1.0)
    }

    @Test fun `MockHeartRateSource - start i stop zrodla widac w statusie lacza`() = runBlocking {
        liveHub()
        source.start()
        awaitTrue("połączono") { bus.heartRate.value.status == SensorStatus.CONNECTED_NO_DATA }
        assertEquals(1, source.startCalls)
        source.stop()
        awaitTrue("rozłączono") { bus.heartRate.value.status == SensorStatus.DISCONNECTED }
        assertEquals(1, source.stopCalls)
        assertNotNull(bus.heartRate.value.statusNote)
    }
}
