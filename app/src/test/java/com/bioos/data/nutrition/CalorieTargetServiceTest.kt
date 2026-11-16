package com.bioos.data.nutrition

import com.bioos.data.db.WeightEntryEntity
import com.bioos.data.profile.InMemoryProfileDataSource
import com.bioos.data.profile.ProfileMapper
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayIntake
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Goal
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FakeCalorieDataSource : CalorieDataSource {
    var intake: List<DayIntake> = emptyList()
    var state: CalorieTargetState? = null
    var saves = 0
    var saveDelayMs = 0L

    override suspend fun dailyKcalSince(fromDayKey: String) = intake.filter { it.dayKey >= fromDayKey }
    override suspend fun getState() = state
    override suspend fun saveState(state: CalorieTargetState) {
        if (saveDelayMs > 0) delay(saveDelayMs)
        this.state = state
        saves++
    }
}

/** Serwis celu kcal na prawdziwym ProfileRepository (dane w pamięci): jedno miejsce oceny i zapisu stanu. */
class CalorieTargetServiceTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var profileStore: InMemoryProfileDataSource
    private lateinit var calories: FakeCalorieDataSource
    private lateinit var repo: ProfileRepository
    private var nowMs = at(2026, 11, 16)
    private var override: Int? = null
    private lateinit var service: CalorieTargetService

    private fun at(y: Int, m: Int, d: Int) =
        ZonedDateTime.of(y, m, d, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun today() = DayKeys.of(nowMs)
    private fun day(offset: Int) = DayKeys.plusDays(today(), offset.toLong())

    /** Profil 80 kg / masa oraz pełne dane: 21 dni wagi (płaskie 80 kg) i 14 dni jedzenia po 2800 kcal. */
    @Before
    fun setUp() {
        profileStore = InMemoryProfileDataSource()
        profileStore.profile = ProfileMapper.toEntity(validProfile(), 1, 1, 1)
        (-20..0).forEach { profileStore.weights[day(it)] = WeightEntryEntity(day(it), 80f, nowMs) }
        calories = FakeCalorieDataSource().apply { intake = (-14..-1).map { DayIntake(day(it), 2800) } }
        repo = ProfileRepository(profileStore, scope, clock = { nowMs })
        service = CalorieTargetService(calories, repo, overrideKcal = { override }, clock = { nowMs })
    }

    private suspend fun awaitLoaded() { withTimeout(5_000) { repo.state.first { it is ProfileState.Ready } } }

    @Test fun `bez profilu serwis nic nie liczy`() = runBlocking {
        profileStore.profile = null
        val fresh = ProfileRepository(profileStore, scope, clock = { nowMs })
        withTimeout(5_000) { fresh.state.first { it !is ProfileState.Loading } }
        val s = CalorieTargetService(calories, fresh, { null }, clock = { nowMs })
        assertNull(s.refresh())
        assertNull(s.decision.value)
    }

    @Test fun `pierwsza ocena zapisuje stan i ustawia decision, druga tego samego dnia go nie rusza`() = runBlocking {
        awaitLoaded()
        val first = service.refresh()!!
        assertEquals(CalorieMode.ADAPTIVE, first.mode)
        assertEquals(2953, first.targetKcal)
        assertEquals(CalorieTargetState(2953, today(), Goal.MASS, 2703), calories.state)
        assertEquals(1, calories.saves)

        val second = service.refresh()!!
        assertEquals(2953, second.targetKcal)
        assertEquals(1, calories.saves)               // brak ponownego zapisu
        assertEquals(second, service.decision.value)
    }

    @Test fun `blokada 7 dni dziala miedzy wywolaniami serwisu - po 3 dniach stoi, po 7 sie zmienia`() = runBlocking {
        awaitLoaded()
        service.refresh()
        val day0Target = calories.state!!.targetKcal

        nowMs = at(2026, 11, 19) // +3 dni
        calories.intake = (-14..-1).map { DayIntake(DayKeys.plusDays(today(), it.toLong()), 2800) }
        (-20..0).forEach { profileStore.weights[day(it)] = WeightEntryEntity(day(it), 80f, nowMs) }
        repo.recordWeight(80f) // odśwież serię wagi w repozytorium
        val after3 = service.refresh()!!
        assertEquals(day0Target, after3.targetKcal)
        assertEquals(1, calories.saves)
        assertTrue(after3.explanation.joinToString(), "kolejna możliwa za 4 dni" in after3.explanation.joinToString())

        nowMs = at(2026, 11, 23) // +7 dni
        calories.intake = (-14..-1).map { DayIntake(DayKeys.plusDays(today(), it.toLong()), 2800) }
        (-20..0).forEach { profileStore.weights[day(it)] = WeightEntryEntity(day(it), 80f, nowMs) }
        repo.recordWeight(80f)
        val after7 = service.refresh()!!
        assertEquals(3035, after7.targetKcal) // 2953 → propozycja 3035 (+82, w limicie ±250)
        assertEquals(2, calories.saves)
    }

    @Test fun `za mala ilosc danych - tryb wzoru, nic nie zapisane`() = runBlocking {
        awaitLoaded()
        calories.intake = emptyList()
        val d = service.refresh()!!
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertNull(calories.state)
        assertEquals(0, calories.saves)
    }

    @Test fun `reczna korekta z ustawien jest czytana przy kazdej ocenie`() = runBlocking {
        awaitLoaded()
        override = 100
        val d = service.refresh()!!
        assertEquals(2753, d.targetKcal) // 2503 (wzór + 100) → +250
        assertTrue(d.explanation.joinToString(), "Twoja ręczna korekta" in d.explanation.joinToString())
    }

    @Test fun `nowa waga z szybkiego wpisu wchodzi do nastepnej oceny`() = runBlocking {
        awaitLoaded()
        // płaska waga 80 kg; wpis +2 kg z dziś to skok z wody (odstający) — trend zostaje 80,0 → 80,0 kg
        service.refresh()
        assertTrue(repo.recordWeight(82f))
        assertEquals(82f, (repo.state.value as ProfileState.Ready).profile.weightKg) // profil = najnowszy wpis
        val after = service.refresh()!!
        assertTrue(after.explanation.joinToString(), "80,0 → 80,0 kg" in after.explanation.joinToString())
    }

    @Test fun `ekran Dieta, AI i czat czytaja ten sam cel - forToday z jednej decyzji`() = runBlocking {
        awaitLoaded()
        service.refresh()
        val p = (repo.state.value as ProfileState.Ready).profile
        val decision = service.decision.value
        val dieta = DailyTargets.forToday(p, decision, stepsToday = 7000, userOverrideKcal = null)
        val ai = DailyTargets.forToday(p, decision, stepsToday = 7000, userOverrideKcal = null).kcal
        assertEquals(dieta.kcal, ai)
        assertEquals(2953, dieta.kcal) // kroki nie zmieniają celu adaptacyjnego
    }

    @Test fun `ocena nie jest anulowana przy wyjsciu z ekranu - stan zapisany mimo cancel`() = runBlocking {
        awaitLoaded()
        calories.saveDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { service.refresh() }
        delay(40)
        job.cancelAndJoin()
        withTimeout(2_000) { service.decision.first { it != null } }
        assertEquals(1, calories.saves)
        assertEquals(2953, calories.state!!.targetKcal)
    }
}
