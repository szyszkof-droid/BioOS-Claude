package com.bioos.data.readiness

import com.bioos.domain.hrv.HrvQuality
import com.bioos.domain.hrv.HrvResult
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.readiness.MorningRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class InMemoryReadinessDataSource : ReadinessDataSource {
    val morning = linkedMapOf<String, MorningRecord>()
    val sessions = mutableListOf<HrvSessionRecord>()
    var failOnSave: Exception? = null
    var saveDelayMs = 0L

    override suspend fun morningSince(fromDayKey: String) = morning.values.filter { it.dayKey >= fromDayKey }.sortedBy { it.dayKey }
    override suspend fun getMorning(dayKey: String) = morning[dayKey]
    override suspend fun saveMorning(record: MorningRecord) {
        if (saveDelayMs > 0) delay(saveDelayMs)
        failOnSave?.let { throw it }
        morning[record.dayKey] = record
    }
    override suspend fun deleteMorning(dayKey: String) { morning.remove(dayKey) }
    override suspend fun saveHrvSession(session: HrvSessionRecord): Long {
        failOnSave?.let { throw it }
        val id = sessions.size + 1L
        sessions += session.copy(id = id)
        return id
    }
    override suspend fun hrvSession(id: Long) = sessions.firstOrNull { it.id == id }
}

class ReadinessRepositoryTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var now = ZonedDateTime.of(2026, 3, 22, 7, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val ds = InMemoryReadinessDataSource()
    private val repo = ReadinessRepository(ds, scope, clock = { now })
    private val today get() = DayKeys.of(now)

    private fun result(rmssd: Double? = 45.0, rhr: Int? = 55, ok: Boolean = true) = HrvResult(
        rmssd, rhr, 180, 175, 170, 0.03, 180, if (ok) HrvQuality.OK else HrvQuality.TOO_FEW_BEATS, List(180) { 820 }
    )

    @Test fun `poprawny pomiar zapisuje sesje z surowymi R-R i HRV oraz tetno dnia`() = runBlocking {
        val out = repo.recordHrv(result(), now) as ReadinessRepository.HrvOutcome.Saved
        assertTrue(out.asDayHrv); assertEquals(false, out.replacedPrevious)
        val m = ds.morning[today]!!
        assertEquals(45.0, m.rmssdMs!!, 1e-9); assertEquals(55, m.restingBpm); assertEquals(out.sessionId, m.hrvSessionId)
        assertEquals(180, ds.sessions.single().rrTicks.size); assertTrue(ds.sessions.single().accepted)
        assertEquals(m, repo.records.value.single())
    }

    @Test fun `odrzucony pomiar zachowuje surowe R-R, ale nie zmienia HRV dnia`() = runBlocking {
        repo.recordHrv(result(40.0), now)
        val out = repo.recordHrv(result(rmssd = 99.0, ok = false), now + 1000) as ReadinessRepository.HrvOutcome.Saved
        assertEquals(false, out.asDayHrv)
        assertEquals(40.0, ds.morning[today]!!.rmssdMs!!, 1e-9)
        assertEquals(2, ds.sessions.size); assertEquals(false, ds.sessions[1].accepted)
    }

    @Test fun `pozniejszy poprawny pomiar tego samego dnia zastepuje wczesniejszy i jest o tym mowa`() = runBlocking {
        repo.recordHrv(result(40.0), now)
        val out = repo.recordHrv(result(50.0), now + 60_000) as ReadinessRepository.HrvOutcome.Saved
        assertTrue(out.replacedPrevious)
        assertEquals(50.0, ds.morning[today]!!.rmssdMs!!, 1e-9)
        assertEquals(1, ds.morning.size)
    }

    @Test fun `sen i gotowosc zachowuja HRV, a HRV zachowuje sen i gotowosc`() = runBlocking {
        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(7.5, 8))
        repo.recordHrv(result(45.0), now + 1000)
        val m = ds.morning[today]!!
        assertEquals(7.5, m.sleepHours!!, 1e-9); assertEquals(8, m.readiness); assertEquals(45.0, m.rmssdMs!!, 1e-9)
        repo.recordSubjective(null, 6) // sen bez zmian
        assertEquals(7.5, ds.morning[today]!!.sleepHours!!, 1e-9); assertEquals(6, ds.morning[today]!!.readiness)
        assertEquals(45.0, ds.morning[today]!!.rmssdMs!!, 1e-9)
    }

    @Test fun `walidacja snu 0-16 i gotowosci 1-10 z granicami wlacznie, puste wejscie to blad`() = runBlocking {
        suspend fun inv(s: Double?, r: Int?) = repo.recordSubjective(s, r) is ReadinessRepository.SubjectiveOutcome.Invalid
        assertTrue(inv(-0.1, null)); assertTrue(inv(16.1, null)); assertTrue(inv(Double.NaN, null))
        assertTrue(inv(null, 0)); assertTrue(inv(null, 11)); assertTrue(inv(null, null))
        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(0.0, 1))
        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(16.0, 10))
        val msg = (repo.recordSubjective(20.0, null) as ReadinessRepository.SubjectiveOutcome.Invalid).message
        assertTrue(msg, "0 do 16" in msg)
        assertEquals(10, ds.morning[today]!!.readiness)
    }

    @Test fun `blad zapisu to jawny wynik, stan bez zmian, kolejna proba dziala`() = runBlocking {
        repo.recordSubjective(7.0, 7)
        ds.failOnSave = IllegalStateException("dysk pelny")
        val f = repo.recordSubjective(5.0, 3)
        assertTrue("wynik: $f", f is ReadinessRepository.SubjectiveOutcome.Failed && "dysk pelny" in f.message)
        val h = repo.recordHrv(result(), now)
        assertTrue("wynik: $h", h is ReadinessRepository.HrvOutcome.Failed)
        assertEquals(7.0, repo.records.value.single().sleepHours!!, 1e-9)
        ds.failOnSave = null
        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(5.0, 3))
    }

    @Test fun `zapis nie jest anulowany po wyjsciu z ekranu`() = runBlocking {
        ds.saveDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { repo.recordSubjective(7.0, 7) }
        delay(50)
        job.cancelAndJoin()
        delay(400)
        assertEquals(7.0, ds.morning[today]!!.sleepHours!!, 1e-9)
    }

    @Test fun `historia - tylko 60 dni, rosnaco po dniu`() = runBlocking {
        ds.morning[DayKeys.plusDays(today, -70)] = MorningRecord(DayKeys.plusDays(today, -70), 0, 50.0)
        ds.morning[DayKeys.plusDays(today, -2)] = MorningRecord(DayKeys.plusDays(today, -2), 0, 41.0)
        ds.morning[DayKeys.plusDays(today, -5)] = MorningRecord(DayKeys.plusDays(today, -5), 0, 43.0)
        repo.refresh()
        assertEquals(listOf(DayKeys.plusDays(today, -5), DayKeys.plusDays(today, -2)), repo.records.value.map { it.dayKey })
        assertNull(repo.records.value.firstOrNull { it.rmssdMs == 50.0 })
    }
}
