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
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.launch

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

    if (errors.isNotEmpty()) {
        Text("Popraw zaznaczone pola.", color = MaterialTheme.colorScheme.error)
    }
    Button(
        onClick = {
            val result = draft.build()
            errors = result.errors
            val profile = result.profile ?: return@Button
            saving = true
            scope.launch {
                when (val r = profileRepo.save(profile, acceptedAtMs)) {
                    is ProfileRepository.SaveResult.Saved -> configRepo.clearLegacyProfileKeys()
                    is ProfileRepository.SaveResult.Invalid -> errors = r.errors
                }
                saving = false
            }
        },
        enabled = !saving,
        modifier = Modifier.fillMaxWidth()
    ) { Text(if (saving) "Zapisuję..." else "Zapisz profil") }
}
