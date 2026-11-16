package com.bioos.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.ValidationError
import kotlinx.coroutines.launch

/** Ekran „Profil” w ustawieniach: edycja wszystkich pól profilu (ta sama walidacja co w onboardingu). */
@Composable
fun ProfileSettingsSection(profile: UserProfile, profileRepo: ProfileRepository, configRepo: ConfigRepository) {
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable(stateSaver = ProfileDraftSaver) { mutableStateOf(ProfileDraft.fromProfile(profile)) }
    var errors by remember { mutableStateOf<List<ValidationError>>(emptyList()) }
    var saved by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Profil", style = MaterialTheme.typography.titleLarge)
            ProfileForm(draft = draft, errors = errors, onChange = { draft = it; saved = false })

            if (errors.isNotEmpty()) Text("Popraw zaznaczone pola.", color = MaterialTheme.colorScheme.error)
            Button(
                onClick = {
                    val result = draft.build()
                    errors = result.errors
                    val updated = result.profile ?: return@Button
                    saving = true
                    scope.launch {
                        when (val r = profileRepo.save(updated)) {
                            is ProfileRepository.SaveResult.Saved -> {
                                // Zmiana celu = nowe domyślne kalorie dla tego celu (ręczne nadpisanie dotyczyło poprzedniego).
                                if (updated.goal != profile.goal) {
                                    configRepo.updateConfig(configRepo.config.value.copy(calorieAdjustmentKcal = null))
                                }
                                saved = true
                            }
                            is ProfileRepository.SaveResult.Invalid -> errors = r.errors
                        }
                        saving = false
                    }
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (saving) "Zapisuję..." else "Zapisz profil") }

            if (saved) Text("Profil zapisany, cele przeliczone.", color = MaterialTheme.colorScheme.primary)
        }
    }
}
