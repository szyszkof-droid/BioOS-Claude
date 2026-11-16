package com.bioos.data.profile

import com.bioos.core.log.BioLog
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ProfileField
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Test przepływu z telefonu: ekran Profil (zmiana celu i wagi) → „Zapisz profil” → odczyt tak, jak robi to ekran Dieta.
 * Cała logika kliknięcia siedzi w [SaveProfileAction], a stan w [ProfileRepository], więc przechodzimy je prawdziwym kodem;
 * jedyną atrapą jest baza w pamięci o semantyce transakcji Room (patrz [InMemoryProfileDataSource]).
 * Czego NIE pokrywa: renderowania Compose i samego SQL-a Room (to sprawdzają testy migracji i logi na telefonie).
 */
class ProfileScreenFlowTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var store: InMemoryProfileDataSource
    private lateinit var repo: ProfileRepository
    private val logs = mutableListOf<String>()
    private var goalChangedCalls = 0

    @Before
    fun setUp() {
        store = InMemoryProfileDataSource()
        repo = ProfileRepository(store, scope)
        logs.clear()
        BioLog.sink = { synchronized(logs) { logs += it } }
    }

    @After
    fun tearDown() {
        BioLog.sink = { msg -> runCatching { android.util.Log.d(BioLog.TAG, msg) } }
    }

    private suspend fun seed(profile: UserProfile = validProfile()): UserProfile {
        awaitLoaded()
        repo.save(profile, disclaimerAcceptedAtMs = 5)
        return profile
    }

    private suspend fun awaitLoaded() { withTimeout(5_000) { repo.state.first { it !is ProfileState.Loading } } }

    private fun ready(): UserProfile = (repo.state.value as ProfileState.Ready).profile

    private fun action() = SaveProfileAction(repo) { goalChangedCalls++ }

    /** To, co ekran Dieta liczy z profilu, który widzi (cele dnia przy 0 kroków). */
    private fun dieta() = DailyTargets.today(ready(), 0, null)

    @Test fun `zmiana celu i wagi w ekranie Profil jest zapisana i widoczna w Diecie`() = runBlocking {
        val before = seed()
        assertEquals(DailyTargets.today(before, 0, null), dieta())
        assertEquals(2703, dieta().kcal) // start: masa, 80 kg: BMR 1780 x 1,35 = 2403 + 300

        // użytkownik: chip „Redukcja”, waga 78,5, klik „Zapisz profil”
        val draft = ProfileDraft.fromProfile(before).withGoal(Goal.CUT).copy(weight = "78,5")
        val outcome = action().run(draft, previous = before)

        assertTrue("wynik: $outcome", outcome is SaveProfileAction.Outcome.Saved)
        assertEquals(1, goalChangedCalls)

        // baza (to, co przeżyje restart)
        assertEquals("CUT", store.profile!!.goal)
        assertEquals(78.5f, store.profile!!.weightKg)
        // ekran Profil po powrocie i ekran Dieta czytają to samo źródło
        assertEquals(Goal.CUT, ready().goal)
        assertEquals(78.5f, ready().weightKg)
        // BMR 1765, x1,35 = 2383, redukcja -400 = 1983 kcal; białko 2,2 g/kg = 173, tłuszcz 0,8 g/kg = 63
        assertEquals(DailyTargets.Today(kcal = 1983, proteinG = 173, fatG = 63, carbsG = dieta().carbsG), dieta())
        assertTrue(dieta().carbsG > 0)
    }

    @Test fun `logi diagnostyczne opisuja caly przebieg - draft, walidacja, zapis, odczyt`() = runBlocking {
        val before = seed()
        logs.clear()
        action().run(ProfileDraft.fromProfile(before).withGoal(Goal.CUT).copy(weight = "78,5"), previous = before)
        val all = synchronized(logs) { logs.toList() }.joinToString("\n")
        assertTrue(all, "Zapisz profil: draft cel=CUT waga='78,5'" in all)
        assertTrue(all, "Walidacja draftu: ok=true" in all)
        assertTrue(all, "Repo.save: zapisuję wiersz=goal=CUT waga=78.5" in all)
        assertTrue(all, "Wynik zapisu: Saved" in all)
        assertTrue(all, "Odczyt po zapisie: cel=CUT waga=78.5 zgodny=true" in all)
    }

    @Test fun `bledna walidacja nic nie zapisuje i zwraca liste bledow, a nie cichy return`() = runBlocking {
        val before = seed()
        val outcome = action().run(ProfileDraft.fromProfile(before).copy(age = "12"), previous = before)
        assertTrue(outcome is SaveProfileAction.Outcome.Invalid)
        assertEquals(listOf(ProfileField.AGE), (outcome as SaveProfileAction.Outcome.Invalid).errors.map { it.field })
        assertEquals(before, ready()) // baza bez zmian
        assertEquals(0, goalChangedCalls)
    }

    @Test fun `wyjatek bazy daje Failed z komunikatem, stan sie nie zmienia i kolejny zapis dziala`() = runBlocking {
        val before = seed()
        store.failOnUpsert = IllegalStateException("dysk pelny")
        val failed = action().run(ProfileDraft.fromProfile(before).withGoal(Goal.CUT), previous = before)
        assertTrue("wynik: $failed", failed is SaveProfileAction.Outcome.Failed)
        assertTrue((failed as SaveProfileAction.Outcome.Failed).message.contains("dysk pelny"))
        assertEquals(before, ready())

        store.failOnUpsert = null // blokada (mutex) nie została na stałe zajęta
        val ok = action().run(ProfileDraft.fromProfile(before).withGoal(Goal.CUT), previous = before)
        assertTrue(ok is SaveProfileAction.Outcome.Saved)
        assertEquals(Goal.CUT, ready().goal)
    }

    @Test fun `wyjscie z ekranu w trakcie zapisu nie cofa zapisu`() = runBlocking {
        val before = seed()
        store.writeDelayMs = 200 // wolny zapis na telefonie
        val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Default) // scope ekranu (rememberCoroutineScope)
        val click = screenScope.launch {
            action().run(ProfileDraft.fromProfile(before).withGoal(Goal.CUT).copy(weight = "78,5"), previous = before)
        }
        delay(50)             // zapis trwa...
        click.cancelAndJoin() // ...a użytkownik wychodzi z ekranu: korutyna ekranu jest anulowana

        // Bez NonCancellable transakcja zostałaby cofnięta i profil zostałby masą 80 kg.
        withTimeout(2_000) { repo.state.first { (it as? ProfileState.Ready)?.profile?.goal == Goal.CUT } }
        assertEquals("CUT", store.profile!!.goal)
        assertEquals(78.5f, store.profile!!.weightKg)
    }

    @Test fun `rownolegly zapis profilu i wagi z pomiarow nie rozjezdza stanu z baza`() = runBlocking {
        val before = seed()
        store.writeDelayMs = 30
        val jobs = listOf(
            async { action().run(ProfileDraft.fromProfile(before).withGoal(Goal.CUT), previous = before) },
            async { repo.updateWeight(79f) }
        )
        jobs.forEach { it.await() }
        assertEquals(store.profile!!.weightKg, ready().weightKg)
        assertEquals(store.profile!!.goal, ready().goal.name)
    }

    @Test fun `profil z bazy jest odczytany przy starcie i start niczego nie nadpisuje`() = runBlocking {
        val first = seed(validProfile().copy(goal = Goal.CUT, paceKgPerWeek = 0.5f, targetWeightKg = 70f))
        val writesBefore = store.profile
        val restarted = ProfileRepository(store, scope) // „restart aplikacji” na tej samej bazie
        withTimeout(5_000) { restarted.state.first { it !is ProfileState.Loading } }
        assertEquals(first, (restarted.state.value as ProfileState.Ready).profile)
        assertEquals(writesBefore, store.profile) // odczyt nie zmienił wiersza
    }

    @Test fun `brak profilu daje Missing, a zapis z onboardingu zachowuje czas disclaimera`() = runBlocking {
        awaitLoaded()
        assertEquals(ProfileState.Missing, repo.state.value)
        val outcome = action().run(ProfileDraft.fromProfile(validProfile()), previous = null, disclaimerAcceptedAtMs = 777)
        assertTrue(outcome is SaveProfileAction.Outcome.Saved)
        assertEquals(777L, store.profile!!.disclaimerAcceptedAtMs)
        assertEquals(0, goalChangedCalls) // pierwszy zapis to nie „zmiana celu”
        // późniejsza edycja nie zmienia czasu akceptacji ani daty utworzenia
        val created = store.profile!!.createdAtMs
        action().run(ProfileDraft.fromProfile(ready()).copy(weight = "81"), previous = ready(), disclaimerAcceptedAtMs = 999)
        assertEquals(777L, store.profile!!.disclaimerAcceptedAtMs)
        assertEquals(created, store.profile!!.createdAtMs)
        assertNotNull(store.profile)
    }

    @Test fun `wykluczenia zapisuja sie razem z profilem i znikaja po usunieciu z formularza`() = runBlocking {
        val before = seed()
        action().run(ProfileDraft.fromProfile(before).copy(allergies = "orzechy", wontEat = "ryby, wątróbka"), previous = before)
        assertEquals(setOf("orzechy", "ryby", "wątróbka"), ready().allExcludedTerms())
        action().run(ProfileDraft.fromProfile(ready()).copy(wontEat = ""), previous = ready())
        assertEquals(setOf("orzechy"), ready().allExcludedTerms())
    }
}
