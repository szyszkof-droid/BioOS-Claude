package com.bioos.data.profile

import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Seria wagi (`weight_log`) i jej zgodność z wagą w profilu — jedno źródło prawdy:
 * każdy zapis wagi (szybki wpis, pomiary ciała, edycja profilu, onboarding) trafia do serii,
 * a waga w profilu zawsze równa się NAJNOWSZEMU wpisowi serii.
 */
class WeightLogTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var store: InMemoryProfileDataSource
    private var nowMs = at(2026, 11, 16)
    private lateinit var repo: ProfileRepository

    private fun at(y: Int, m: Int, d: Int) =
        ZonedDateTime.of(y, m, d, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        store = InMemoryProfileDataSource()
        repo = ProfileRepository(store, scope, clock = { nowMs })
    }

    private suspend fun awaitLoaded() { withTimeout(5_000) { repo.state.first { it !is ProfileState.Loading } } }
    private fun profileWeight() = (repo.state.value as ProfileState.Ready).profile.weightKg

    private suspend fun seed() {
        awaitLoaded()
        repo.save(validProfile(), disclaimerAcceptedAtMs = 1) // 80 kg, tworzy pierwszy wpis serii
    }

    @Test fun `onboarding zapisuje wage startowa jako pierwszy wpis serii`() = runBlocking {
        seed()
        assertEquals(listOf(WeightEntry("2026-11-16", 80f)), repo.weights.value)
    }

    @Test fun `szybki wpis wagi trafia do serii i do profilu, drugi tego samego dnia nadpisuje`() = runBlocking {
        seed()
        assertTrue(repo.recordWeight(79.3f))
        assertEquals(listOf(WeightEntry("2026-11-16", 79.3f)), repo.weights.value)
        assertEquals(79.3f, profileWeight())

        assertTrue(repo.recordWeight(79.1f))
        assertEquals(1, repo.weights.value.size) // jeden wpis na dzień
        assertEquals(79.1f, profileWeight())
        assertEquals(79.1f, store.weights["2026-11-16"]!!.weightKg)
    }

    @Test fun `waga w profilu to zawsze najnowszy wpis serii, takze po wpisie z wczesniejszej daty`() = runBlocking {
        seed()
        nowMs = at(2026, 11, 17); repo.recordWeight(79f)
        nowMs = at(2026, 11, 16); repo.recordWeight(81f) // zegar cofnięty / późne dopisanie wczorajszej wagi
        assertEquals(79f, profileWeight()) // najnowszy dzień (17.11) wygrywa
        assertEquals(listOf("2026-11-16", "2026-11-17"), repo.weights.value.map { it.dayKey })
        assertEquals(81f, repo.weights.value.first().weightKg)
    }

    @Test fun `waga poza zakresem lub brak profilu - false i nic sie nie zmienia`() = runBlocking {
        awaitLoaded()
        assertFalse(repo.recordWeight(80f)) // brak profilu (onboarding jeszcze nie zrobiony)
        assertTrue(store.weights.isEmpty())

        seed()
        assertFalse(repo.recordWeight(20f))
        assertFalse(repo.recordWeight(400f))
        assertEquals(80f, profileWeight())
        assertEquals(1, repo.weights.value.size)
    }

    @Test fun `edycja wagi w profilu trafia do serii, edycja innych pol nie dodaje wpisu`() = runBlocking {
        seed()
        val p = (repo.state.value as ProfileState.Ready).profile

        nowMs = at(2026, 11, 17)
        SaveProfileAction(repo).run(ProfileDraft.fromProfile(p).copy(maxCookMinutes = "45"), previous = p)
        assertEquals(1, repo.weights.value.size) // waga bez zmian → brak nowego wpisu

        SaveProfileAction(repo).run(ProfileDraft.fromProfile(p).copy(weight = "78,5"), previous = p)
        assertEquals(listOf(WeightEntry("2026-11-16", 80f), WeightEntry("2026-11-17", 78.5f)), repo.weights.value)
        assertEquals(78.5f, profileWeight())
    }

    @Test fun `seria wagi wczytana z bazy przy starcie`() = runBlocking {
        seed()
        repo.recordWeight(79f)
        val restarted = ProfileRepository(store, scope, clock = { nowMs })
        withTimeout(5_000) { restarted.state.first { it !is ProfileState.Loading } }
        assertEquals(listOf(WeightEntry("2026-11-16", 79f)), restarted.weights.value)
    }

    @Test fun `anulowanie zapisu wagi w trakcie nie gubi wpisu`() = runBlocking {
        seed()
        store.writeDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { repo.recordWeight(77f) }
        delay(40)
        job.cancelAndJoin()
        withTimeout(2_000) { repo.weights.first { list -> list.any { it.weightKg == 77f } } }
        assertEquals(WeightEntryEntity("2026-11-16", 77f, nowMs), store.weights["2026-11-16"])
    }
}
