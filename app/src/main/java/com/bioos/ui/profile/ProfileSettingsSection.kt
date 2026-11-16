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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ValidationError

/** Wynik ostatniej próby zapisu profilu, pokazywany użytkownikowi (nic nie dzieje się po cichu). */
data class ProfileSaveMessage(val text: String, val isError: Boolean)

/**
 * Ekran „Profil” w ustawieniach: edycja wszystkich pól profilu. Komponent bezstanowy — draft, błędy i zapis
 * należą do ekranu Ustawień, dzięki czemu oba przyciski zapisu (ten i globalny na dole) działają na tym samym drafcie.
 */
@Composable
fun ProfileSettingsSection(
    draft: ProfileDraft,
    errors: List<ValidationError>,
    saving: Boolean,
    message: ProfileSaveMessage?,
    onDraftChange: (ProfileDraft) -> Unit,
    onSave: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Profil", style = MaterialTheme.typography.titleLarge)
            ProfileForm(draft = draft, errors = errors, onChange = onDraftChange)

            ErrorSummary(errors)
            Button(onClick = onSave, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                Text(if (saving) "Zapisuję..." else "Zapisz profil")
            }
            message?.let {
                Text(
                    it.text,
                    color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
