package com.bioos.data.profile

import com.bioos.core.log.BioLog
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.CancellationException

/**
 * Akcja „Zapisz profil” wspólna dla onboardingu i Ustawień: draft → walidacja → repozytorium → kontrola odczytu.
 * Cała logika kliknięcia jest tutaj (a nie w Composable), więc da się ją przetestować na JVM.
 * Nic nie jest połykane po cichu: każdy wynik ([Outcome]) ma komunikat, który UI musi pokazać.
 *
 * [onGoalChanged] wywoływane po udanym zapisie, gdy zmienił się cel żywieniowy (reset ręcznej korekty kcal).
 */
class SaveProfileAction(
    private val repo: ProfileRepository,
    private val onGoalChanged: () -> Unit = {}
) {
    sealed interface Outcome {
        data class Saved(val profile: UserProfile, val goalChanged: Boolean) : Outcome
        data class Invalid(val errors: List<ValidationError>) : Outcome
        data class Failed(val message: String) : Outcome
    }

    suspend fun run(draft: ProfileDraft, previous: UserProfile?, disclaimerAcceptedAtMs: Long? = null): Outcome {
        BioLog.d(
            "Zapisz profil: draft cel=${draft.goal} waga='${draft.weight}' wagaDocelowa='${draft.targetWeight}' " +
                "tempo='${draft.pace}' dni=${draft.trainingDays} prio=${draft.priorityStrength}/${draft.priorityZone2}/${draft.priorityIntervals} " +
                "| poprzedni: cel=${previous?.goal} waga=${previous?.weightKg}"
        )
        val built = draft.build()
        BioLog.d("Walidacja draftu: ok=${built.isValid} bledy=${built.errors.map { "${it.field}: ${it.message}" }}")
        val profile = built.profile ?: return Outcome.Invalid(built.errors)

        val result = try {
            repo.save(profile, disclaimerAcceptedAtMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BioLog.d("Wynik zapisu: WYJATEK ${e::class.java.simpleName}: ${e.message}")
            return Outcome.Failed("Błąd zapisu profilu: ${e.message ?: e::class.java.simpleName}")
        }
        BioLog.d("Wynik zapisu: $result")
        if (result is ProfileRepository.SaveResult.Invalid) return Outcome.Invalid(result.errors)

        val readBack = (repo.state.value as? ProfileState.Ready)?.profile
        BioLog.d("Odczyt po zapisie: cel=${readBack?.goal} waga=${readBack?.weightKg} zgodny=${readBack == profile}")
        if (readBack != profile) {
            return Outcome.Failed("Zapisano, ale odczyt z bazy różni się od zapisanego profilu.")
        }

        val goalChanged = previous != null && previous.goal != profile.goal
        if (goalChanged) onGoalChanged()
        return Outcome.Saved(profile, goalChanged)
    }
}
