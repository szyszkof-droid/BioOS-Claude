package com.bioos.data.profile

import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.domain.profile.ProfileField
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Stan profilu: [Loading] do czasu pierwszego odczytu z bazy, żeby onboarding nie mignął istniejącemu użytkownikowi. */
sealed interface ProfileState {
    data object Loading : ProfileState
    data object Missing : ProfileState
    data class Ready(val profile: UserProfile) : ProfileState
}

/**
 * Jedyne źródło prawdy o profilu użytkownika (Room: `user_profile` + `food_exclusions`).
 * Odczyt i zapis profilu oraz wykluczeń odbywają się w jednej transakcji, a stan jest odświeżany
 * po każdym zapisie — wykluczenia (twarde filtry dla kroku 6) nigdy nie są niespójne z profilem.
 */
class ProfileRepository(private val db: BioDatabase, scope: CoroutineScope) {

    private val dao = db.bioDao()

    private val _state = MutableStateFlow<ProfileState>(ProfileState.Loading)
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { reload() }
    }

    sealed interface SaveResult {
        data object Saved : SaveResult
        data class Invalid(val errors: List<ValidationError>) : SaveResult
    }

    private suspend fun reload() {
        val loaded = db.withTransaction {
            val entity = dao.getProfile()
            if (entity == null) null else ProfileMapper.toDomain(entity, dao.getFoodExclusions())
        }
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

        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = dao.getProfile()
            val accepted = existing?.disclaimerAcceptedAtMs ?: disclaimerAcceptedAtMs ?: now
            val created = existing?.createdAtMs ?: now
            dao.upsertProfile(ProfileMapper.toEntity(profile, accepted, created, now))
            dao.clearFoodExclusions()
            dao.insertFoodExclusions(ProfileMapper.toExclusions(profile))
        }
        reload()
        return SaveResult.Saved
    }

    /** Aktualizacja samej wagi (np. po zapisie pomiarów ciała). Zwraca false, gdy brak profilu lub waga poza zakresem. */
    suspend fun updateWeight(weightKg: Float): Boolean {
        if (weightKg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX) return false
        if (dao.getProfile() == null) return false
        dao.updateProfileWeight(weightKg, System.currentTimeMillis())
        reload()
        return true
    }

    companion object {
        fun firstError(errors: List<ValidationError>, field: ProfileField): String? =
            errors.firstOrNull { it.field == field }?.message
    }
}
