package com.bioos.ui.newui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.domain.strength.AtlasList
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.core.config.CustomExerciseLibrary

@Composable
internal fun ExtraExercisePicker(
    favorites: Set<String>, recentNames: List<String>, alertBpm: Int?,
    library: CustomExerciseLibrary, dao: com.bioos.data.db.BioDao, onChoose: (String) -> Unit, onAtlas: () -> Unit, onBack: () -> Unit
) {
    val definitions by library.definitions.collectAsState()
    var form by rememberSaveable { mutableStateOf<String?>(null) }
    var initialFilter by rememberSaveable { mutableStateOf("Wszystkie") }
    var editKey by rememberSaveable { mutableStateOf<String?>(null) }
    definitions.firstOrNull { it.ref.key == editKey }?.let { existing ->
        EditCustomExercise(dao, library, existing) { editKey = null }
        return
    }
    val initialName = form
    if (initialName != null) {
        CustomExerciseForm(initialName, library, { form = null }) { name, use ->
            form = null
            initialFilter = "Własne"
            if (use) onChoose(name)
        }
        return
    }
    val recent = remember(recentNames) { recentNames.filter { it.isNotBlank() }.map(ExerciseRef::fromName).distinctBy { it.key } }
    ExercisePicker("Dodaj ćwiczenie spoza planu", "Wróć do planu", favorites, recent, onBack, { onChoose(it.name) },
        alertBpm = alertBpm, initialFilter = initialFilter, definitions = definitions, onEdit = { editKey = it.ref.key }, footer = { query ->
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BioButton("Własne ćwiczenie", { form = query.trim() }, Modifier.weight(1f), kind = BioButtonKind.OUTLINED)
                BioButton("Atlas ćwiczeń", onAtlas, Modifier.weight(1f), kind = BioButtonKind.GHOST)
            }
        })
}

@Composable
internal fun ExercisePicker(
    title: String, backLabel: String, favorites: Set<String>, recent: List<ExerciseRef>,
    onBack: () -> Unit, onChoose: (ExerciseRef) -> Unit,
    alertBpm: Int? = null, initialFilter: String = "Wszystkie", definitions: List<CustomExerciseDefinition> = emptyList(),
    onEdit: ((CustomExerciseDefinition) -> Unit)? = null,
    footer: (@Composable (String) -> Unit)? = null
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(initialFilter) { mutableStateOf(initialFilter) }
    val groups = remember { MuscleGroup.entries.associateBy { it.label } }
    val filters = remember { listOf("Wszystkie", "Ulubione", "Ostatnie", "Własne") + groups.keys }
    val byKey = remember(definitions) { definitions.associateBy { it.ref.key } }
    val catalog = remember(favorites, recent, definitions) {
        (ExerciseCatalog.all.map(ExerciseRef::of) + definitions.map { it.ref } + recent + favorites.map(ExerciseRef::fromKey))
            .distinctBy { it.key }.sortedBy { AtlasList.fold(byKey[it.key]?.name ?: it.name) }
    }
    val results = remember(query, filter, catalog, recent, favorites, definitions) {
        val candidates = when (filter) {
            "Wszystkie" -> catalog
            "Ulubione" -> catalog.filter { it.key in favorites }
            "Ostatnie" -> recent
            "Własne" -> catalog.filter { it.isCustom }
            else -> catalog.filter { it.exercise?.group == groups[filter] }
        }
        val text = AtlasList.fold(query.trim())
        candidates.filter { ref ->
            AtlasList.fold(byKey[ref.key]?.name ?: ref.name).contains(text) ||
                byKey[ref.key]?.let { AtlasList.fold(it.englishName).contains(text) } == true ||
                ref.exercise?.let { e -> (e.aliases + e.freeDbNames).any { AtlasList.fold(it).contains(text) } } == true
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(query, filter) { listState.scrollToItem(0) }

    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, backLabel) }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        if (alertBpm != null) Text("! Alert tętna: $alertBpm BPM", color = BioTokens.Danger)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("Szukaj ćwiczenia") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Wyczyść wyszukiwanie") } },
            modifier = Modifier.fillMaxWidth().testTag("extra_exercise_search")
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { name ->
                FilterChip(
                    selected = name == filter, onClick = { filter = name }, label = { Text(name) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BioTokens.AccentContainer, selectedLabelColor = BioTokens.Accent
                    )
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 12.dp)) {
            if (results.isEmpty()) item {
                Text(when {
                    query.isNotBlank() -> "Brak pasujących ćwiczeń."
                    filter == "Ulubione" -> "Brak ulubionych ćwiczeń."
                    filter == "Własne" -> "Brak własnych ćwiczeń do wyboru."
                    else -> "Brak ćwiczeń w tej kategorii."
                }, Modifier.padding(vertical = 16.dp), color = BioTokens.TextSecondary)
            }
            items(results, key = { it.key }) { ref ->
                val custom = byKey[ref.key]
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(ref) }
                        .heightIn(min = BioTokens.ActionHeight).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(custom?.name ?: ref.name, style = MaterialTheme.typography.titleSmall)
                        Text(ref.exercise?.let(AtlasList::subtitle) ?: listOf("Ćwiczenie własne", custom?.equipment.orEmpty(),
                            custom?.movement.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    }
                    if (custom != null && onEdit != null) IconButton({ onEdit(custom) }) {
                        Icon(Icons.Default.Edit, "Edytuj ćwiczenie ${custom.name}")
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = BioTokens.TextSecondary)
                }
                HorizontalDivider(color = BioTokens.Outline)
            }
        }
        footer?.invoke(query)
    }
}
