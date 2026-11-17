package com.bioos.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.core.config.ConfigRepository
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.SaveProfileAction
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.launch

/** Zastrzeżenie dla ciąży i karmienia piersią — pokazywane z checkboxem „Rozumiem” (też w README). */
const val PREGNANCY_NOTICE =
    "Aplikacja nie jest przeznaczona dla osób w ciąży ani karmiących piersią. W takiej sytuacji cele kalorii, makro i trening wymagają " +
        "porady lekarza lub dietetyka — nie korzystaj z wyliczeń aplikacji bez niej."

const val DISCLAIMER_TEXT =
    "BioOS nie jest wyrobem medycznym i niczego nie diagnozuje. Liczby (kalorie, makro, obciążenia, strefy tętna) " +
        "to wyliczenia orientacyjne oparte na Twoich danych, a nie porada lekarska ani dietetyczna. " +
        "Przy bólu, urazie, chorobie lub wątpliwościach co do zdrowia skonsultuj się z lekarzem lub fizjoterapeutą " +
        "przed treningiem i zmianą diety."

/**
 * Wyświetlany TYLKO gdy profil nie istnieje. Krok 1: disclaimer (wymaga kliknięcia „Rozumiem”).
 * Krok 2: formularz z podpowiedziami z poprzedniej wersji (jeśli były zapisane) do potwierdzenia.
 */
@Composable
fun OnboardingScreen(profileRepo: ProfileRepository, configRepo: ConfigRepository) {
    var acceptedAtMs by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Witaj w BioOS", style = MaterialTheme.typography.headlineSmall)
        val accepted = acceptedAtMs
        if (accepted == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ważne", style = MaterialTheme.typography.titleMedium)
                    Text(DISCLAIMER_TEXT)
                }
            }
            Button(onClick = { acceptedAtMs = System.currentTimeMillis() }, modifier = Modifier.fillMaxWidth()) {
                Text("Rozumiem")
            }
        } else {
            ProfileStep(accepted, profileRepo, configRepo)
        }
    }
}

@Composable
private fun ProfileStep(acceptedAtMs: Long, profileRepo: ProfileRepository, configRepo: ConfigRepository) {
    val scope = rememberCoroutineScope()
    val hints = remember { configRepo.legacyProfileHints() }
    val hasHints = remember(hints) { hints != ProfileDraft() }
    var draft by rememberSaveable(stateSaver = ProfileDraftSaver) { mutableStateOf(hints) }
    var errors by remember { mutableStateOf<List<ValidationError>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val action = remember(profileRepo) { SaveProfileAction(profileRepo) }

    Text("Uzupełnij profil — na jego podstawie liczymy cele kalorii, makro i strefy tętna. Wszystko możesz później zmienić w Ustawieniach.")
    if (hasHints) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Wartości wpisane wstępnie pochodzą z poprzedniej wersji aplikacji. Sprawdź je i popraw, jeśli się zmieniły — " +
                    "zostaną zapisane dopiero po kliknięciu „Zapisz profil”.",
                modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall
            )
        }
    }

    ProfileForm(draft = draft, errors = errors, onChange = { draft = it })

    ErrorSummary(errors)
    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(
        onClick = {
            saving = true
            failure = null
            scope.launch {
                try {
                    when (val outcome = action.run(draft, previous = null, disclaimerAcceptedAtMs = acceptedAtMs)) {
                        is SaveProfileAction.Outcome.Saved -> configRepo.clearLegacyProfileKeys()
                        is SaveProfileAction.Outcome.Invalid -> errors = outcome.errors
                        is SaveProfileAction.Outcome.Failed -> failure = outcome.message
                    }
                } finally {
                    saving = false
                }
            }
        },
        enabled = !saving,
        modifier = Modifier.fillMaxWidth()
    ) { Text(if (saving) "Zapisuję..." else "Zapisz profil") }
}
