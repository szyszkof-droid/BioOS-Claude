package com.bioos.data.profile

import com.bioos.core.log.BioLog
import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.ProfileField
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Stan profilu: [Loading] do czasu pierwszego odczytu z bazy, żeby onboarding nie mignął istniejącemu użytkownikowi. */
sealed interface ProfileState {
    data object Loading : ProfileState
    data object Missing : ProfileState
    data class Ready(val profile: UserProfile) : ProfileState
}

/**
 * Jedyne źródło prawdy o profilu użytkownika (`user_profile` + `food_exclusions`).
 * Odczyt i zapis profilu oraz wykluczeń odbywają się w jednej transakcji, a stan jest odświeżany
 * po każdym zapisie. Zapisy są serializowane ([Mutex]) i NIEANULOWALNE: wyjście z ekranu w trakcie
 * zapisu nie może cofnąć transakcji (korutyna ekranu bywa anulowana, dane użytkownika nie powinny).
 */
class ProfileRepository(
    private val source: ProfileDataSource,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()

    private val _state = MutableStateFlow<ProfileState>(ProfileState.Loading)
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    /** Seria wagi (jeden wpis na dzień, rosnąco po dacie) — jedyne źródło wagi dla trendu i adaptacyjnego TDEE. */
    private val _weights = MutableStateFlow<List<WeightEntry>>(emptyList())
    val weights: StateFlow<List<WeightEntry>> = _weights.asStateFlow()

    // UWAGA: blok init MUSI stać po deklaracji wszystkich pól — wczytywanie rusza na innym wątku i od razu je zapisuje.
    // (Wcześniej stał przed `_weights`: wyścig kończył się NPE i profil zostawał w stanie „Wczytuję”.)
    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { reload("start") } }
    }

    internal suspend fun reloadAfterReset() = mutex.withLock { reload("trainer reset") }

    sealed interface SaveResult {
        data object Saved : SaveResult
        data class Invalid(val errors: List<ValidationError>) : SaveResult
    }

    /** Wywoływać tylko pod [mutex]. */
    private suspend fun reload(reason: String) {
        val (entity, exclusions, weightRows) = source.inTransaction { Triple(getProfile(), getFoodExclusions(), getWeights()) }
        val loaded = entity?.let { ProfileMapper.toDomain(it, exclusions) }
        if (entity != null && loaded == null) {
            BioLog.e("Repo.reload($reason): wiersz profilu jest w bazie, ale nie da się go zmapować (nieznana wartość enuma?)")
        }
        _weights.value = weightRows.map { WeightEntry(it.dayKey, it.weightKg) }
        _state.value = if (loaded == null) ProfileState.Missing else ProfileState.Ready(loaded)
    }

    /**
     * Zapisuje profil (walidacja ponownie po stronie repozytorium — nie ufamy UI).
     * [disclaimerAcceptedAtMs] podajemy tylko przy pierwszym zapisie (onboarding);
     * przy edycji zachowujemy pierwotny czas zaakceptowania i datę utworzenia.
     */
    suspend fun save(profile: UserProfile, disclaimerAcceptedAtMs: Long? = null): SaveResult {
        val errors = ProfileValidation.validate(profile)
        if (errors.isNotEmpty()) return SaveResult.Invalid(errors)
        return withContext(NonCancellable) {
            mutex.withLock {
                val now = clock()
                source.inTransaction {
                    val existing = getProfile()
                    val accepted = existing?.disclaimerAcceptedAtMs ?: disclaimerAcceptedAtMs ?: now
                    val created = existing?.createdAtMs ?: now
                    val entity = ProfileMapper.toEntity(profile, accepted, created, now)
                    upsertProfile(entity)
                    clearFoodExclusions()
                    insertFoodExclusions(ProfileMapper.toExclusions(profile))
                    // Waga z profilu (onboarding / edycja) trafia też do serii wagi — inaczej profil i seria rozjadą się.
                    if (existing == null || existing.weightKg != profile.weightKg) {
                        upsertWeight(WeightEntryEntity(DayKeys.of(now), profile.weightKg, now))
                    }
                }
                reload("po zapisie")
                SaveResult.Saved
            }
        }
    }

    /**
     * Zapis wagi z dziś (szybki wpis, pomiary ciała). Jedna transakcja: wpis dnia w serii wagi (nadpisuje dzisiejszy)
     * + waga w profilu = NAJNOWSZY wpis serii. Zwraca false, gdy brak profilu lub waga poza zakresem.
     */
    suspend fun recordWeight(weightKg: Float): Boolean {
        if (weightKg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX) return false
        return withContext(NonCancellable) {
            mutex.withLock {
                val now = clock()
                val recorded = source.inTransaction {
                    if (getProfile() == null) false else {
                        upsertWeight(WeightEntryEntity(DayKeys.of(now), weightKg, now))
                        getWeights().maxByOrNull { it.dayKey }?.let { updateProfileWeight(it.weightKg, now) }
                        true
                    }
                }
                if (recorded) {
                    BioLog.i("Poranek: zapisano wpis wagi")
                    reload("po zapisie wagi")
                }
                recorded
            }
        }
    }

    /** Usuwa wpis wagi z podanego dnia (domyślnie dziś) i przywraca wagę w profilu z najnowszego pozostałego wpisu. */
    suspend fun deleteWeightForDay(dayKey: String = DayKeys.of(clock())): Boolean {
        return withContext(NonCancellable) {
            mutex.withLock {
                val now = clock()
                val deleted = source.inTransaction {
                    val existed = getWeights().any { it.dayKey == dayKey }
                    if (!existed) false else {
                        deleteWeight(dayKey)
                        getWeights().maxByOrNull { it.dayKey }?.let { updateProfileWeight(it.weightKg, now) }
                        true
                    }
                }
                if (deleted) {
                    BioLog.i("Poranek: usunięto wpis wagi")
                    reload("po usunięciu wagi")
                }
                deleted
            }
        }
    }

    suspend fun recordMaxHeartRate(bpm: Int): Boolean {
        require(bpm in ProfileValidation.HR_MAX_RANGE)
        return withContext(NonCancellable) {
            mutex.withLock {
                val saved = source.inTransaction {
                    val profile = getProfile() ?: return@inTransaction false
                    upsertProfile(profile.copy(hrMaxBpm = bpm, updatedAtMs = clock()))
                    true
                }
                if (saved) reload("po zapisie HRmax")
                saved
            }
        }
    }

    companion object {
        fun firstError(errors: List<ValidationError>, field: ProfileField): String? =
            errors.firstOrNull { it.field == field }?.message
    }
}
