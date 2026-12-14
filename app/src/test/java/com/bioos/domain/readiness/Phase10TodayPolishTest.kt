package com.bioos.domain.readiness

import com.bioos.data.profile.InMemoryProfileDataSource
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.data.readiness.InMemoryReadinessDataSource
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.history.DayOutcome
import com.bioos.domain.history.DayResult
import com.bioos.domain.history.SeriesKind
import com.bioos.domain.history.StreakTexts
import com.bioos.domain.history.Streaks
import com.bioos.domain.hrv.BatteryReminder
import com.bioos.domain.hrv.HrvQuality
import com.bioos.domain.hrv.HrvResult
import com.bioos.domain.hrv.ReconnectPolicy
import com.bioos.domain.profile.validProfile
import com.bioos.domain.steps.StepsTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class Phase10TodayPolishTest {

    private fun at(y: Int, m: Int, d: Int): Long =
        ZonedDateTime.of(y, m, d, 10, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `hasUnsavedChanges wykrywa edycje i ignoruje format przecinka lub kropki`() {
        assertFalse(MorningStatus.hasUnsavedChanges("80,0", "7,5", 7, 80.0f, 7.5, 7))
        assertFalse(MorningStatus.hasUnsavedChanges("80.0", "7.5", 7, 80.0f, 7.5, 7))
        assertFalse(MorningStatus.hasUnsavedChanges("", "7,5", 7, 80.0f, 7.5, 7))
        assertTrue(MorningStatus.hasUnsavedChanges("80,0", "7,0", 7, 80.0f, 7.5, 7))
        assertTrue(MorningStatus.hasUnsavedChanges("80,5", "7,5", 7, 80.0f, 7.5, 7))
        assertTrue(MorningStatus.hasUnsavedChanges("80,0", "7,5", 8, 80.0f, 7.5, 7))
        assertTrue(MorningStatus.hasUnsavedChanges("80,0", "", null, null, null, null))
    }

    @Test
    fun `isZeroSleep rozpoznaje dokladnie zero godzin snu`() {
        assertTrue(MorningStatus.isZeroSleep("0"))
        assertTrue(MorningStatus.isZeroSleep("0,0"))
        assertTrue(MorningStatus.isZeroSleep("0.0"))
        assertFalse(MorningStatus.isZeroSleep(""))
        assertFalse(MorningStatus.isZeroSleep("0,5"))
        assertFalse(MorningStatus.isZeroSleep("7,5"))
        assertFalse(MorningStatus.isZeroSleep("abc"))
    }

    @Test
    fun `usuniecie dzisiejszej wagi cofa wage profilu do poprzedniego wpisu`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var nowMs = at(2026, 12, 10)
        val store = InMemoryProfileDataSource()
        val repo = ProfileRepository(store, scope, clock = { nowMs })
        withTimeout(5_000) { repo.state.first { it !is ProfileState.Loading } }
        repo.save(validProfile(), disclaimerAcceptedAtMs = 1L) // 80.0 kg (2026-12-10)

        nowMs = at(2026, 12, 14)
        assertTrue(repo.recordWeight(81.2f))
        assertEquals(81.2f, (repo.state.value as ProfileState.Ready).profile.weightKg, 0.01f)
        assertEquals(2, repo.weights.value.size)

        assertTrue(repo.deleteWeightForDay("2026-12-14"))
        assertEquals(1, repo.weights.value.size)
        assertEquals(80.0f, (repo.state.value as ProfileState.Ready).profile.weightKg, 0.01f)
        assertFalse(repo.deleteWeightForDay("2026-12-14"))
    }

    @Test
    fun `usuniecie poranka kasuje wiersz bez HRV i zachowuje HRV gdy istnieje`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nowMs = at(2026, 12, 14)
        val ds = InMemoryReadinessDataSource()
        val repo = ReadinessRepository(ds, scope, clock = { nowMs })

        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(7.5, 7))
        assertNotNull(ds.getMorning("2026-12-14"))
        assertTrue(repo.deleteSubjectiveForDay("2026-12-14"))
        assertNull(ds.getMorning("2026-12-14"))
        assertFalse(repo.deleteSubjectiveForDay("2026-12-14"))

        // Gdy tego samego dnia zapisano tez HRV, usuniecie snu i gotowosci zachowuje HRV
        val hrv = HrvResult(
            rmssdMs = 54.0,
            restingBpm = 58,
            totalBeats = 180,
            validBeats = 178,
            validPairs = 177,
            artifactFraction = 0.01,
            durationSec = 180,
            quality = HrvQuality.OK,
            rawTicks = listOf(1024, 1030, 1020)
        )
        assertTrue(repo.recordHrv(hrv, nowMs - 180_000L) is ReadinessRepository.HrvOutcome.Saved)
        assertEquals(ReadinessRepository.SubjectiveOutcome.Saved, repo.recordSubjective(8.0, 8))
        assertTrue(repo.deleteSubjectiveForDay("2026-12-14"))
        val kept = ds.getMorning("2026-12-14")
        assertNotNull(kept)
        assertEquals(54.0, kept!!.rmssdMs!!, 0.01)
        assertNull(kept.sleepHours)
        assertNull(kept.readiness)
    }

    @Test
    fun `komunikat baterii H9 i krokow jest bezosobowy`() {
        val st = BatteryReminder.status(null, at(2026, 12, 14))
        assertEquals(BatteryReminder.Level.UNKNOWN, st.level)
        assertFalse(st.message.contains("Nie wiem", ignoreCase = true))
        val step = StepsTracker.apply(null, 5_000L, at(2026, 12, 14), "2026-12-14", at(2026, 12, 14) - 36_000_000L, 0L)
        assertFalse(step.note.orEmpty().contains("nie znam", ignoreCase = true))
    }

    @Test
    fun `polityka ponownego laczenia H9 ma limit prob poczatkowego skanowania`() {
        val policy = ReconnectPolicy()
        assertFalse(policy.isInitialScanExhausted(1))
        assertFalse(policy.isInitialScanExhausted(2))
        assertTrue(policy.isInitialScanExhausted(3))
        assertEquals(1_000L, policy.delayMs(1))
        assertEquals(2_000L, policy.delayMs(2))
    }

    @Test
    fun `seria bez zbudowanego ciagu lub z odnowiona tarcza nie pokazuje komunikatu o wpadce`() {
        val d0 = LocalDate.of(2026, 12, 1)
        val failOnly = Streaks.evaluate(SeriesKind.ENTRIES_COMPLETE, listOf(DayResult(d0, DayOutcome.FAIL, "poniżej 1000 kcal")))
        assertNull(failOnly.message)

        val recovered = Streaks.evaluate(
            SeriesKind.ENTRIES_COMPLETE,
            listOf(
                DayResult(d0, DayOutcome.SUCCESS),
                DayResult(d0.plusDays(1), DayOutcome.SUCCESS),
                DayResult(d0.plusDays(2), DayOutcome.SUCCESS),
                DayResult(d0.plusDays(3), DayOutcome.FAIL, "poniżej 1000 kcal")
            ) + (4..10).map { DayResult(d0.plusDays(it.toLong()), DayOutcome.NO_DATA) }
        )
        assertEquals(StreakTexts.rank[recovered.rank], recovered.message)
    }
}
