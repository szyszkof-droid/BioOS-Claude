package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.domain.strength.AtlasList
import com.bioos.domain.strength.DoubleProgression
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.ProgressionSpec

internal const val OWN_REST_SECONDS = 90

data class AtlasLink(val ref: ExerciseRef, val name: String)

internal fun atlasLink(key: String, definitions: List<CustomExerciseDefinition>): AtlasLink? {
    val own = definitions.firstOrNull { it.ref.key == key }
    if (own != null) return AtlasLink(own.ref, own.name)
    return ExerciseCatalog.get(key)?.let { AtlasLink(ExerciseRef.of(it), it.namePl) }
}

@Composable
internal fun OwnSubstitutePicker(key: String, definitions: List<CustomExerciseDefinition>,
                                selected: List<String>, update: (List<String>) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    BioSectionLabel("Zamienniki motoryczne")
    selected.forEach { id ->
        val label = atlasLink(id, definitions)?.name ?: id
        Row {
            Text(label, Modifier.weight(1f).padding(vertical = 12.dp))
            TextButton({ update(selected - id) }) { Text("Usuń") }
        }
    }
    BioButton("Wybierz zamiennik z Atlasu", { query = ""; open = true }, Modifier.fillMaxWidth(), BioButtonKind.OUTLINED)
    if (open) {
        val choices = remember(definitions, query, key, selected) {
            val search = AtlasList.fold(query.trim())
            val own = definitions.filter { AtlasList.fold(it.name + " " + it.englishName).contains(search) }.map { AtlasLink(it.ref, it.name) }
            val catalog = AtlasList.catalog(null, query).map { AtlasLink(ExerciseRef.of(it), it.namePl) }
            (own + catalog).filter { it.ref.key != key && it.ref.key !in selected }
        }
        AlertDialog(onDismissRequest = { open = false }, title = { Text("Wybierz zamiennik") }, containerColor = BioTokens.Surface,
            text = { Column {
                OutlinedTextField(query, { query = it }, label = { Text("Szukaj zamiennika") }, singleLine = true)
                if (choices.isEmpty()) Text("Brak pasujących ćwiczeń")
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(choices, key = { it.ref.key }) { link ->
                        TextButton({ update(selected + link.ref.key); open = false }, Modifier.fillMaxWidth()) { Text(link.name) }
                    }
                }
            } }, confirmButton = { TextButton({ open = false }) { Text("Zamknij") } })
    }
}

@Composable
internal fun OwnAtlasParameters(own: CustomExerciseDefinition, lastSet: String?, lastKg: Float?) {
    BioCard(container = BioTokens.SurfaceRaised) {
        BioSectionLabel("Parametry ćwiczenia")
        Text("Sprzęt · ${own.equipment.ifBlank { "—" }}")
        Text("Wzorzec ruchu · ${own.movement.ifBlank { "—" }}")
        Text("Serie robocze · ${own.workingSets ?: "—"}")
        Text("Zakres powtórzeń · ${ProgressionSpec.CUSTOM.repRange}")
        Text("Próg progresji · RPE ≤ ${DoubleProgression.MAX_RPE_FOR_PROGRESS}", color = BioTokens.TextSecondary)
        Text("Przerwa między seriami · ${own.restSeconds ?: OWN_REST_SECONDS} s")
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = BioTokens.Outline)
        Text("Ciężar początkowy · ${own.startKg?.let { "${setKg(it)} kg" } ?: "—"}")
        Text("Powtórzenia na początek · ${own.startReps ?: "—"}")
        Text("Ostatnia zapisana seria · ${lastSet ?: "—"}")
        if (own.pairedLoad) {
            Text(lastKg?.let { "${setKg(it)} kg na hantlę · łącznie ${setKg(it * 2)} kg" } ?: "Ciężar na jedną hantlę",
                color = BioTokens.TextSecondary)
        }
    }
}

@Composable
internal fun AuthorNotes(own: CustomExerciseDefinition, onSpeak: ((String) -> Unit)?, speaking: Boolean, stop: () -> Unit) {
    val checks = own.techniqueChecks.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()
    val narration = (listOf(own.techniqueNotes.trim()) + checks).filter { it.isNotEmpty() }.joinToString(". ")
    BioCard {
        BioSectionLabel("Wskazówki autora ćwiczenia")
        Text(own.techniqueNotes.ifBlank { "—" })
        checks.forEach { cue ->
            key(own.ref.key, cue) {
                var marked by rememberSaveable { mutableStateOf(false) }
                GoalToggle(cue, marked) { marked = it }
            }
        }
        if (narration.isNotEmpty()) {
            BioButton(if (speaking) "Zatrzymaj czytanie" else "Czytaj na głos", {
                if (speaking) stop() else onSpeak?.invoke(narration)
            }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = speaking || onSpeak != null)
            if (onSpeak == null) Text("Polski głos urządzenia jest niedostępny.", color = BioTokens.TextSecondary)
        }
    }
}
