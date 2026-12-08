@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.ui.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.launch

/**
 * „Uzupełnij profil” dla profili sprzed pola płci: wybór płci (bez wartości domyślnej) i zastrzeżenie „Rozumiem”. Do czasu zapisu reszta aplikacji jest zablokowana.
 * Zapisuje istniejący profil z dwiema nowymi wartościami — reszta danych bez zmian.
 */
@Composable
fun CompleteProfileScreen(profile: UserProfile, repo: ProfileRepository) {
    val scope = rememberCoroutineScope()
    var sexName by rememberSaveable { mutableStateOf(profile.sex?.name ?: "") }
    var ack by rememberSaveable { mutableStateOf(profile.safetyAcknowledged) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val sex = Sex.entries.firstOrNull { it.name == sexName }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Uzupełnij profil", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Do poprawnych wyliczeń potrzebna jest płeć do obliczeń (BMR, tętno maksymalne, normy żywienia). " +
                "Do czasu wyboru cele kalorii są liczone ostrożnie, z informacją."
        )
        Text("Płeć do obliczeń (BMR, tętno maksymalne, normy żywienia)", style = MaterialTheme.typography.titleMedium)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Sex.entries.forEach { s -> FilterChip(selected = sex == s, onClick = { sexName = s.name }, label = { Text(s.label) }, modifier = Modifier.heightIn(min = 48.dp)) }
        }
        SafetyAck(ack, null) { ack = it }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                saving = true; message = null
                scope.launch {
                    try {
                        val r = repo.save(profile.copy(sex = sex, safetyAcknowledged = ack))
                        if (r is ProfileRepository.SaveResult.Invalid) message = "Nie zapisano: " + r.errors.joinToString { it.message }
                    } catch (e: Exception) {
                        message = "Nie zapisano: ${e.message ?: e::class.java.simpleName}"
                    } finally { saving = false }
                }
            },
            enabled = !saving && sex != null && ack,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(if (saving) "Zapisywanie..." else "Zapisz") }
        if (sex == null || !ack) Text("Wybierz płeć i zaznacz „Rozumiem”, żeby przejść dalej.", style = MaterialTheme.typography.bodySmall)
    }
}
