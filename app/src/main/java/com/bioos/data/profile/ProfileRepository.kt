package com.bioos.data.profile

import com.bioos.core.log.BioLog
import com.bioos.data.db.UserProfileEntity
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

    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { reload("start") } }
    }

    sealed interface SaveResult {
        data object Saved : SaveResult
        data class Invalid(val errors: List<ValidationError>) : SaveResult
    }

    /** Wywoływać tylko pod [mutex]. */
    private suspend fun reload(reason: String) {
        val (entity, exclusions) = source.inTransaction { getProfile() to getFoodExclusions() }
        val loaded = entity?.let { ProfileMapper.toDomain(it, exclusions) }
        BioLog.d("Repo.reload($reason): wiersz=${entity?.describe() ?: "BRAK"} wykluczenia=${exclusions.size} zmapowany=${loaded != null}")
        _state.value = if (loaded == null) ProfileState.Missing else ProfileState.Ready(loaded)
    }

    /**
     * Zapisuje profil (walidacja ponownie po stronie repozytorium — nie ufamy UI).
     * [disclaimerAcceptedAtMs] podajemy tylko przy pierwszym zapisie (onboarding);
     * przy edycji zachowujemy pierwotny czas zaakceptowania i datę utworzenia.
     */
    suspend fun save(profile: UserProfile, disclaimerAcceptedAtMs: Long? = null): SaveResult {
        val errors = ProfileValidation.validate(profile)
        if (errors.isNotEmpty()) {
            BioLog.d("Repo.save: odrzucono walidacją repozytorium: ${errors.map { it.field }}")
            return SaveResult.Invalid(errors)
        }
        return withContext(NonCancellable) {
            mutex.withLock {
                val now = clock()
                source.inTransaction {
                    val existing = getProfile()
                    val accepted = existing?.disclaimerAcceptedAtMs ?: disclaimerAcceptedAtMs ?: now
                    val created = existing?.createdAtMs ?: now
                    val entity = ProfileMapper.toEntity(profile, accepted, created, now)
                    BioLog.d("Repo.save: zapisuję wiersz=${entity.describe()} (istniejący=${existing?.describe() ?: "BRAK"})")
                    upsertProfile(entity)
                    clearFoodExclusions()
                    insertFoodExclusions(ProfileMapper.toExclusions(profile))
                }
                reload("po zapisie")
                SaveResult.Saved
            }
        }
    }

    /** Aktualizacja samej wagi (np. po zapisie pomiarów ciała). Zwraca false, gdy brak profilu lub waga poza zakresem. */
    suspend fun updateWeight(weightKg: Float): Boolean {
        if (weightKg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX) return false
        return withContext(NonCancellable) {
            mutex.withLock {
                val updated = source.inTransaction {
                    if (getProfile() == null) false else { updateProfileWeight(weightKg, clock()); true }
                }
                if (updated) reload("po updateWeight")
                updated
            }
        }
    }

    private fun UserProfileEntity.describe() =
        "goal=$goal waga=$weightKg cel=$targetWeightKg tempo=$paceKgPerWeek dni=$trainingDays prio=$priorityStrength/$priorityZone2/$priorityIntervals"

    companion object {
        fun firstError(errors: List<ValidationError>, field: ProfileField): String? =
            errors.firstOrNull { it.field == field }?.message
    }
}
