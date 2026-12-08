package com.bioos.ui.newui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.ValidationError
import com.bioos.ui.profile.ProfileFields
import com.bioos.ui.profile.ProfilePart
import com.bioos.ui.profile.ProfileSaveMessage
import com.bioos.ui.profile.part
import kotlinx.coroutines.launch

private fun ProfilePart.summary(draft: ProfileDraft): String = when (this) {
    ProfilePart.BODY -> listOfNotNull(draft.sex?.label, ProfileDraft.parseDecimal(draft.weight)?.let(PolishNumbers::kg)).joinToString(" · ")
    ProfilePart.GOAL -> listOfNotNull(draft.goal?.label, ProfileDraft.parseDecimal(draft.targetWeight)?.let(PolishNumbers::kg)).joinToString(" · ")
    ProfilePart.TRAINING -> listOfNotNull(draft.experience?.label, draft.trainingDays?.let { "Dni w tygodniu: $it" }).joinToString(" · ")
    ProfilePart.EQUIPMENT -> listOfNotNull(
        draft.equipment?.label,
        draft.injuries.trim().takeIf { it.isNotEmpty() }?.let { "Ograniczenia: $it" }
    ).joinToString(" · ")
    ProfilePart.HEART_RATE -> if (draft.hrMax.isBlank()) "! Wzór z wieku" else "${draft.hrMax} bpm · wpis własny"
    ProfilePart.DIET -> listOfNotNull(draft.diet?.label, "Bez laktozy".takeIf { draft.lactoseFree }).joinToString(" · ")
    ProfilePart.SAFETY -> if (draft.safetyAck) "Potwierdzono" else "Wymaga potwierdzenia"
}.ifBlank { "—" }

@Composable
internal fun NewProfileSettings(
    profile: UserProfile, draft: ProfileDraft, saveErrors: List<ValidationError>, saving: Boolean, message: ProfileSaveMessage?,
    initialPart: ProfilePart, onDraftChange: (ProfileDraft) -> Unit, onSave: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf<ProfilePart?>(initialPart) }
    val built = remember(draft) { draft.build() }
    val errors = built.errors.ifEmpty { saveErrors }
    val issue = errors.firstOrNull()
    val changed = built.profile != profile
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (initialPart == ProfilePart.BODY) 0 else 1 + initialPart.ordinal)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("profile_sections"), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "saved") {
                BioCard(tone = BioTone.OK) {
                    BioSectionLabel("Zapisany profil", tone = BioTone.OK)
                    Text(PolishNumbers.kg(profile.weightKg) + (profile.targetWeightKg?.let { " → ${PolishNumbers.kg(it)}" } ?: ""),
                        style = MaterialTheme.typography.headlineSmall)
                    Text("Cel: ${profile.goal.label} · ${profile.heightCm} cm", style = MaterialTheme.typography.bodyMedium)
                    Text(profile.equipment.label + " · dni treningowe: ${profile.trainingDays}", color = BioTokens.TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                    profile.injuries.trim().takeIf { it.isNotEmpty() }?.let { inj ->
                        Text("! Aktywne ograniczenia w generatorze planu: $inj", color = BioTokens.Warn,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(ProfilePart.entries, key = { it.name }) { part ->
                val open = part == expanded
                val hasError = errors.any { it.field.part() == part }
                BioCard(tone = if (hasError) BioTone.WARN else BioTone.NEUTRAL) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .semantics { stateDescription = if (open) "Rozwinięto" else "Zwinięto" }
                        .clickable(role = Role.Button) {
                            focus.clearFocus()
                            expanded = if (open) null else part
                        }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((if (hasError) "! " else "") + part.title,
                                style = MaterialTheme.typography.titleMedium, color = if (hasError) BioTokens.Warn else BioTokens.Text)
                            if (!open) Text(part.summary(draft), style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = BioTokens.TextSecondary)
                    }
                    if (open) ProfileFields(part, draft, errors, true) { if (!saving) onDraftChange(it) }
                }
            }
        }
        BioBottomActionBar(solid = true) {
            if (issue != null) {
                val part = issue.field.part()
                Text("! ${issue.message}", Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Przejdź do sekcji ${part.title}") {
                        focus.clearFocus()
                        expanded = part
                        scope.launch { list.scrollToItem(1 + part.ordinal) }
                    }.padding(vertical = 6.dp).testTag("profile_issue"),
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
            } else {
                val status = message?.text ?: if (!changed) "Brak zmian do zapisania." else null
                status?.let { Text(if (message?.isError == true) "! $it" else it, Modifier.padding(bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = if (message?.isError == true) BioTokens.Warn else BioTokens.TextSecondary) }
            }
            BioButton(if (saving) "Zapisywanie…" else "Zapisz profil", { focus.clearFocus(); onSave() },
                Modifier.fillMaxWidth().testTag("profile_save"), enabled = !saving && changed && errors.isEmpty())
        }
    }
}
