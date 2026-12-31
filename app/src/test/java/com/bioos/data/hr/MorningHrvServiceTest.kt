package com.bioos.data.hr

import com.bioos.core.bus.BioEventBus
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.data.readiness.InMemoryReadinessDataSource
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.hrv.HrPacket
import com.bioos.domain.hrv.HrvProtocolParams
import com.bioos.domain.nutrition.DayKeys
import com.bioos.sensors.MockHeartRateSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Poranny protokół HRV na prawdziwym koncentratorze i repozytorium (dane w pamięci), z MockHeartRateSource. */
class MorningHrvServiceTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var now = ZonedDateTime.of(2026, 3, 22, 7, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val bus = BioEventBus()
    private val source = MockHeartRateSource()
    private val hub = HeartRateHub(source, bus, scope, clock = { now })
    private val ds = InMemoryReadinessDataSource()
    private val repo = ReadinessRepository(ds, scope, clock = { now })
    private val today get() = DayKeys.of(now)

    @org.junit.After fun close() { scope.cancel() }

    private fun service(params: HrvProtocolParams = HrvProtocolParams(prepSec = 0, durationSec = 10, minValidPairs = 5)) =
        MorningHrvService(hub, bus, repo, scope, params, clock = { now })

    /** Jeden pakiet R-R (alternujące 819/840 tików ≈ 800/820 ms) z zegarem ustawionym na znacznik pakietu. */
    private var ts = 0L
    private var i = 0
    private fun beat(rrTicks: Int = if (i % 2 == 0) 819 else 840, gapMs: Long = 800) {
        ts += gapMs; now = ts; i++
        hub.onPacket(HrPacket(ts, 62, listOf(rrTicks)))
    }

    private fun goLive() { ts = now; i = 0; beat() }

    private suspend fun await(what: String, cond: () -> Boolean) {
        withTimeout(5_000) { while (!cond()) delay(20) }
        assertTrue(what, cond())
    }

    @Test fun `start bez sygnalu z paska - jawna odmowa i stan Failed z powodem`() {
        val s = service()
        val msg = s.start()
        assertTrue("msg: $msg", msg != null && "H9" in msg)
        assertTrue(s.state.value is ProtocolState.Failed)
        assertFalse(s.isBusy)
    }

    @Test fun `pelny pomiar - nagranie, zapis surowych R-R, HRV dnia i tetno spoczynkowe`() = runBlocking {
        val s = service()
        goLive()
        assertNull(s.start())
        assertTrue(s.state.value is ProtocolState.Recording)
        repeat(14) { beat() } // ~11 s
        s.tick(now)
        await("zakończono") { s.state.value is ProtocolState.Done }
        val done = s.state.value as ProtocolState.Done
        assertTrue(done.message, done.accepted && "Pomiar poprawny" in done.message && "Zapisano jako HRV dnia" in done.message)
        val m = ds.morning[today]!!
        assertEquals(20.5, m.rmssdMs!!, 1.0)
        assertEquals(74.0, m.restingBpm!!.toDouble(), 2.0)
        val session = ds.sessions.single()
        assertTrue(session.accepted); assertTrue(session.rrTicks.size >= 12)
        assertEquals(session.id, m.hrvSessionId)
    }

    @Test fun `zbyt malo uderzen - pomiar odrzucony z liczbami, surowe R-R zapisane, HRV dnia nietkniete`() = runBlocking {
        val s = service(HrvProtocolParams(prepSec = 0, durationSec = 5, minValidPairs = 100))
        goLive()
        s.start()
        repeat(8) { beat() }
        s.tick(now)
        await("zakończono") { s.state.value is ProtocolState.Done }
        val done = s.state.value as ProtocolState.Done
        assertFalse(done.accepted)
        assertTrue(done.message, "Za mało poprawnych uderzeń" in done.message && "wymagane 100" in done.message && "Nie zapisano jako HRV dnia" in done.message)
        assertNull(ds.morning[today])
        assertFalse(ds.sessions.single().accepted)
        assertTrue(ds.sessions.single().rrTicks.isNotEmpty())
    }

    @Test fun `utrata sygnalu podczas nagrania - pomiar przerwany, nic nie zapisane, komunikat z powodem`() = runBlocking {
        val s = service()
        goLive(); s.start()
        beat(); beat()
        now = ts + 11_000 // 11 s ciszy (limit 10 s)
        s.tick(now)
        val st = s.state.value
        assertTrue("stan: $st", st is ProtocolState.Failed && "Utracono sygnał" in st.message)
        assertTrue(ds.sessions.isEmpty()); assertNull(ds.morning[today])
        // spóźniony pakiet po przerwaniu nie wskrzesza pomiaru
        beat()
        assertTrue(s.state.value is ProtocolState.Failed)
    }

    @Test fun `przygotowanie - odliczanie, potem nagranie, a w przygotowaniu tez pilnuje sygnalu`() {
        val s = service(HrvProtocolParams(prepSec = 5, durationSec = 10, minValidPairs = 5))
        goLive(); s.start()
        val prep = s.state.value as ProtocolState.Preparing
        assertEquals(5, prep.secondsLeft)
        repeat(3) { beat(gapMs = 1000) } // +3 s
        s.tick(now)
        assertEquals(2, (s.state.value as ProtocolState.Preparing).secondsLeft)
        repeat(3) { beat(gapMs = 1000) } // +3 s → po terminie
        s.tick(now)
        assertTrue(s.state.value is ProtocolState.Recording)

        val s2 = service(HrvProtocolParams(prepSec = 5, durationSec = 10, minValidPairs = 5))
        goLive(); s2.start()
        now += 11_000 // sygnał zniknął w trakcie przygotowania
        s2.tick(now)
        assertTrue(s2.state.value.let { it is ProtocolState.Failed && "przygotowania" in it.message })
    }

    @Test fun `anulowanie wraca do Idle i odpina odbiorce - kolejne pakiety nic nie zmieniaja`() {
        val s = service()
        goLive(); s.start()
        beat()
        s.cancel()
        assertEquals(ProtocolState.Idle, s.state.value)
        repeat(20) { beat() }
        s.tick(now)
        assertEquals(ProtocolState.Idle, s.state.value)
        assertTrue(ds.sessions.isEmpty())
    }

    @Test fun `drugi start w trakcie pomiaru jest odmowa, po zakonczeniu mozna zaczac od nowa`() = runBlocking {
        val s = service()
        goLive(); s.start()
        assertEquals("Pomiar już trwa.", s.start())
        repeat(14) { beat() }
        s.tick(now)
        await("zakończono") { s.state.value is ProtocolState.Done }
        s.reset()
        assertEquals(ProtocolState.Idle, s.state.value)
        goLive()
        assertNull(s.start())
    }

    @Test fun `blad zapisu - stan Failed z komunikatem, nie ciche zniknięcie wyniku`() = runBlocking {
        val s = service()
        goLive(); s.start()
        ds.failOnSave = IllegalStateException("blad bazy")
        repeat(14) { beat() }
        s.tick(now)
        await("błąd") { s.state.value is ProtocolState.Failed }
        assertTrue((s.state.value as ProtocolState.Failed).message.contains("blad bazy"))
    }

    @Test fun `drugi poprawny pomiar tego samego dnia mowi, ze zastapil pierwszy`() = runBlocking {
        val s = service()
        for (round in 1..2) {
            goLive(); s.start()
            repeat(14) { beat() }
            s.tick(now)
            await("zakończono $round") { s.state.value is ProtocolState.Done }
            if (round == 1) s.reset()
        }
        assertTrue((s.state.value as ProtocolState.Done).message, "zastąpiło wcześniejszy pomiar" in (s.state.value as ProtocolState.Done).message)
        assertEquals(1, ds.morning.size); assertEquals(2, ds.sessions.size)
    }

    @Test fun `okablowanie ze zrodlem - pakiety z MockHeartRateSource uruchamiaja protokol`() = runBlocking {
        val s = service(HrvProtocolParams(prepSec = 0, durationSec = 5, minValidPairs = 3))
        await("hub podpięty") { source.subscribers >= 1 }
        val base = now
        source.emit(HrPacket(base, 60, listOf(819)))
        await("LIVE") { bus.heartRate.value.isFresh(base) }
        assertNull(s.start())
        val end = source.playRr(List(10) { if (it % 2 == 0) 800.0 else 820.0 }, startTs = base)
        // Wysłanie do bufora nie oznacza odebrania pakietów. Nie przesuwaj czasu źródła
        // o cały pomiar przed odbiorem, bo symulowałoby to również utratę sygnału.
        await("zakończono") {
            if (bus.heartRate.value.lastPacketTimestampMs == end) now = end
            s.tick(now)
            now == end && s.state.value.let { it is ProtocolState.Done || it is ProtocolState.Saving }
        }
        await("Done") { s.state.value is ProtocolState.Done }
        assertTrue((s.state.value as ProtocolState.Done).accepted)
    }

    @Test fun lastPacketIsCommittedBeforeTheClockCanFinishRecording() = runBlocking {
        val s = service(HrvProtocolParams(prepSec = 0, durationSec = 5, minValidPairs = 3))
        goLive()
        assertNull(s.start())
        val initial = List(7) { if (it % 2 == 0) 819 else 840 }
        initial.forEach { beat(it) }
        val end = now + 800
        val copying = java.util.concurrent.CountDownLatch(1)
        val deliver = java.util.concurrent.CountDownLatch(1)
        val finalPacket = object : AbstractList<Int>() {
            override val size = 1
            override fun get(index: Int): Int {
                require(index == 0)
                copying.countDown()
                deliver.await()
                return 840
            }
        }
        // Zatrzymaj odbiór pomiędzy zapisaniem czasu pakietu i skopiowaniem jego odstępu.
        val packet = kotlin.concurrent.thread { hub.onPacket(HrPacket(end, 62, finalPacket)) }
        val clock = kotlin.concurrent.thread(start = false) { s.tick(end) }
        try {
            await("trwa odbiór ostatniego pakietu") { copying.count == 0L }
            clock.start()
            await("zegar dotarł do chronionego odczytu lub już zakończył pracę") {
                clock.state == Thread.State.BLOCKED || !clock.isAlive
            }
            assertTrue(s.state.value is ProtocolState.Recording)
        } finally {
            deliver.countDown()
            packet.join()
            clock.join()
        }
        await("zapis po pełnym pakiecie") { s.state.value is ProtocolState.Done }
        assertTrue((s.state.value as ProtocolState.Done).accepted)
        assertEquals(initial + 840, ds.sessions.single().rrTicks)
    }
}
