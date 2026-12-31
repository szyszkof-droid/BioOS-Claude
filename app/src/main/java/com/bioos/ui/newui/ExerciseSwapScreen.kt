package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.domain.strength.Exercise

@Composable
internal fun ExerciseSwapScreen(
    current: Exercise, options: List<Exercise>, day: String, available: Boolean,
    saving: Boolean, error: String?, onBack: () -> Unit,
    onSingle: (Exercise) -> Unit, onConfirm: (Exercise) -> Unit
) {
    var selectedId by rememberSaveable(current.id) { mutableStateOf(options.firstOrNull()?.id) }
    val selected = options.find { it.id == selectedId }
    Column(Modifier.fillMaxSize().background(BioTokens.Background)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, enabled = !saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Anuluj zamianę") }
            Text("Zamień ćwiczenie", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.weight(1f).selectableGroup().testTag("swap_options"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                BioSectionLabel(day)
                BioCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ComparisonColumn("W planie", current, Modifier.weight(1f))
                        ComparisonColumn("Zamiennik", selected, Modifier.weight(1f))
                    }
                }
            }
            item { BioSectionLabel("Dostępne zamienniki · ${options.size}") }
            if (!available || options.isEmpty()) item {
                Text(if (!available) "Pozycja planu jest już niedostępna."
                    else "Brak zamienników pasujących do sprzętu i ograniczeń w profilu.")
            }
            items(options, key = { it.id }) { exercise ->
                val chosen = selected?.id == exercise.id
                BioCard(Modifier.fillMaxWidth().testTag("swap_option_${exercise.id}").selectable(
                    selected = chosen, enabled = available && !saving, role = Role.RadioButton,
                    onClick = { selectedId = exercise.id }), tone = if (chosen) BioTone.OK else BioTone.NEUTRAL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(exercise.namePl, style = MaterialTheme.typography.titleMedium)
                            Text(exercise.tier.label, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        RadioButton(selected = chosen, onClick = null)
                    }
                }
            }
        }
        BioBottomActionBar(solid = true) {
            Text(error?.let { "! $it" } ?: "Jednorazowy wybór otwiera serię poza planem. Zmiana w planie dotyczy też kolejnych treningów. Wykonane serie zostają przy pierwotnym ruchu.",
                Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall,
                color = if (error == null) BioTokens.TextSecondary else BioTokens.Warn)
            BioButton("Wykonaj raz poza planem", { selected?.let(onSingle) }, Modifier.fillMaxWidth(),
                kind = BioButtonKind.OUTLINED, enabled = available && selected != null && !saving)
            BioButton("Zastosuj zamianę", { selected?.let(onConfirm) }, Modifier.fillMaxWidth(),
                enabled = available && selected != null && !saving)
        }
    }
}

@Composable
private fun ComparisonColumn(label: String, exercise: Exercise?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
        Text(exercise?.namePl ?: "—", style = MaterialTheme.typography.titleMedium)
        if (exercise != null) {
            Text(exercise.group.label, style = MaterialTheme.typography.bodyMedium)
            Text("${exercise.tier.label} · ${exercise.type.label}", style = MaterialTheme.typography.bodySmall)
            Text("${exercise.repRange} powt.", style = MaterialTheme.typography.bodySmall)
            Text("Przerwa ${exercise.restSeconds.first}–${exercise.restSeconds.last} s", style = MaterialTheme.typography.bodySmall)
        }
    }
}
