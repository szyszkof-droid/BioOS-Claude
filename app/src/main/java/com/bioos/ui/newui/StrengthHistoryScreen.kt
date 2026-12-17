package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.db.HistoryExerciseVolume
import com.bioos.domain.strength.ExerciseRef
import java.text.NumberFormat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class HeartFilter(val label: String) { ALL("Wszystkie"), WITH("Z tętnem"), WITHOUT("Bez tętna") }

@Composable
internal fun StrengthHistoryScreen(dao: BioDao, favorites: Set<String>, library: com.bioos.core.config.CustomExerciseLibrary? = null) {
    val definitions = library?.definitions?.collectAsState()?.value.orEmpty()
    val byKey = remember(definitions) { definitions.associateBy { it.ref.key } }
    val zone = ZoneId.systemDefault()
    val current = YearMonth.now(zone)
    var monthKey by rememberSaveable { mutableStateOf(current.toString()) }
    var allTime by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(HeartFilter.ALL) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickerFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var exerciseKey by rememberSaveable { mutableStateOf<String?>(null) }
    var exerciseName by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var manageCustomOpen by rememberSaveable { mutableStateOf(false) }
    var editingCustomKey by rememberSaveable { mutableStateOf<String?>(null) }
    val custom = byKey[exerciseKey]
    val editTarget = byKey[editingCustomKey] ?: if (editing) custom else null
    if (editTarget != null && library != null) {
        EditCustomExercise(
            dao = dao,
            library = library,
            existing = editTarget,
            onDeleted = {
                if (exerciseKey == editTarget.ref.key) {
                    exerciseKey = null
                    exerciseName = ""
                }
                editingCustomKey = null
                editing = false
            }
        ) {
            editingCustomKey = null
            editing = false
        }
        return
    }
    if (manageCustomOpen) {
        BackHandler { manageCustomOpen = false }
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("history_custom_manage"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Własne ćwiczenia (${definitions.size})", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Wybierz ćwiczenie, aby zobaczyć historię serii, albo edytuj/usuń jego definicję.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BioTokens.TextSecondary
                )
            }
            if (definitions.isEmpty()) {
                item { BioCard { Text("Brak własnych ćwiczeń. Możesz je dodać w Atlasie lub podczas treningu.", color = BioTokens.TextSecondary) } }
            } else {
                items(definitions, key = { it.ref.key }) { def ->
                    BioCard {
                        Text(def.name, style = MaterialTheme.typography.titleMedium)
                        val meta = listOfNotNull(
                            def.equipment.takeIf { it.isNotBlank() },
                            def.movement.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BioButton("Historia", {
                                exerciseKey = def.ref.key
                                exerciseName = def.name
                                manageCustomOpen = false
                            }, Modifier.weight(1f), kind = BioButtonKind.OUTLINED)
                            if (library != null) {
                                BioButton("Edytuj / usuń", {
                                    editingCustomKey = def.ref.key
                                }, Modifier.weight(1f), kind = BioButtonKind.GHOST)
                            }
                        }
                    }
                }
            }
            item {
                BioButton("Wróć do historii", { manageCustomOpen = false }, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
            }
        }
        return
    }
    val isCustom = exerciseKey?.let { ExerciseRef.fromKey(it).isCustom } == true
    var weeklyOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    if (weeklyOpen) {
        WeeklyMuscleSetsScreen(dao, byKey) { weeklyOpen = false }
        return
    }
    val month = YearMonth.parse(monthKey)
    val start = if (allTime) Long.MIN_VALUE else month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = if (allTime) Long.MAX_VALUE else month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val pl = remember { Locale.forLanguageTag("pl-PL") }
    val kg = remember { NumberFormat.getNumberInstance(pl).apply { maximumFractionDigits = 1 } }
    val date = remember(zone) { DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm", pl).withZone(zone) }
    val monthFormat = remember { DateTimeFormatter.ofPattern("LLLL yyyy", pl) }
    val rows = key(start, end) {
        remember(dao) { dao.observeStrengthHistory(start, end) }.collectAsState(initial = null).value
    }
    val sid = selected
    val initialFilter = pickerFilter
    if (initialFilter != null) {
        BackHandler { pickerFilter = null }
        val allRows by remember(dao) { dao.observeStrengthHistory(Long.MIN_VALUE, Long.MAX_VALUE) }.collectAsState(initial = emptyList())
        val recent = remember(allRows) { allRows.filter { it.sets > 0 }.map { it.historyRef() }.distinctBy { it.key } }
        ExercisePicker("Wybierz ćwiczenie", "Wróć do historii", favorites, recent, { pickerFilter = null }, { ref ->
            exerciseKey = ref.key
            exerciseName = ref.name
            pickerFilter = null
        }, initialFilter = initialFilter, definitions = definitions)
        return
    }
    if (sid != null) {
        BackHandler { selected = null }
        StrengthSummaryRoute(dao, sid, onHistory = { selected = null }, definitions = definitions)
        return
    }
    val sessions = remember(rows, filter, exerciseKey) {
        rows.orEmpty().groupBy { it.sessionId }.values.filter { session ->
            val hr = session.any { it.peakBpm != null }
            filter == HeartFilter.ALL || hr == (filter == HeartFilter.WITH)
        }.map { session ->
            if (exerciseKey == null) session else session.filter { it.sets > 0 && it.historyRef().key == exerciseKey }
        }.filter { it.isNotEmpty() }
    }
    val volumes = remember(sessions) {
        val byGroup = mutableMapOf<String, Double>()
        sessions.forEach { session ->
            session.filter { it.volumeKg > 0 }.forEach { row ->
                val label = ExerciseRef.fromStored(row.exerciseId, row.exerciseName.orEmpty()).exercise?.group?.label ?: "Bez przypisanej grupy"
                byGroup[label] = byGroup.getOrDefault(label, 0.0) + row.volumeKg
            }
        }
        byGroup.entries.sortedByDescending { it.value }
    }
    val totalKg = volumes.sumOf { it.value }
    val chipColors = FilterChipDefaults.filterChipColors(selectedContainerColor = BioTokens.AccentContainer,
        selectedLabelColor = BioTokens.Accent, labelColor = BioTokens.TextSecondary)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("progress_history"),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(if (isCustom) "Historia własnego ćwiczenia" else "Historia treningów", style = MaterialTheme.typography.headlineMedium)
            BioButton("Serie tygodniowe według partii", { weeklyOpen = true },
                Modifier.fillMaxWidth().padding(vertical = 6.dp), kind = BioButtonKind.OUTLINED)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ monthKey = month.minusMonths(1).toString() }, enabled = !allTime) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Poprzedni miesiąc")
                }
                Text(if (allTime) "Cała historia" else month.format(monthFormat), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                IconButton({ monthKey = month.plusMonths(1).toString() }, enabled = !allTime && month < current) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Następny miesiąc")
                }
                FilterChip(selected = allTime, onClick = { allTime = !allTime }, label = { Text("Cały okres") }, colors = chipColors)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeartFilter.entries.forEach { item ->
                    FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.label) }, colors = chipColors)
                }
            }
            BioButton(if (exerciseKey == null) "Wybierz ćwiczenie" else custom?.name ?: exerciseName,
                { pickerFilter = if (isCustom) "Własne" else "Wszystkie" }, Modifier.fillMaxWidth().testTag("history_pick_exercise"), kind = BioButtonKind.OUTLINED)
            if (exerciseKey == null) BioButton("Własne ćwiczenia", {
                if (library != null) manageCustomOpen = true else pickerFilter = "Własne"
            }, Modifier.fillMaxWidth().testTag("history_pick_custom"), kind = BioButtonKind.GHOST)
            if (custom != null) BioButton("Edytuj ćwiczenie", { editing = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            if (exerciseKey != null) BioButton("Wyczyść filtr ćwiczenia", { exerciseKey = null; exerciseName = "" },
                Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
        }
        if (rows == null) item { Text("Wczytywanie historii…") }
        else if (sessions.isEmpty()) item { BioCard { Text("Brak zakończonych sesji dla wybranych filtrów.") } }
        else {
            item {
                BioCard {
                    BioSectionLabel("Łączny tonaż")
                    Text("${kg.format(totalKg)} kg", style = MaterialTheme.typography.headlineMedium, color = BioTokens.Accent)
                    Text("Sesje siłowe · ${sessions.size}     Serie · ${sessions.sumOf { session -> session.sumOf { it.sets } }}")
                }
            }
            if (exerciseKey == null) item {
                BioCard {
                    BioSectionLabel("Tonaż według grup mięśniowych")
                    if (volumes.isEmpty()) Text("Brak zapisanego obciążenia.")
                    volumes.forEach { (label, value) ->
                        Text("$label · ${kg.format(value)} kg", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { (value / totalKg).toFloat() }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            color = BioTokens.Accent, trackColor = BioTokens.Outline)
                    }
                }
            }
            item { BioSectionLabel(if (exerciseKey == null) "Zakończone sesje" else "Serie z kolejnych treningów") }
            items(sessions, key = { it.first().sessionId }) { session ->
                val first = session.first()
                BioCard(Modifier.testTag("progress_session_${first.sessionId}").clickable(onClickLabel = "Otwórz podsumowanie") { selected = first.sessionId }) {
                    Text(date.format(Instant.ofEpochMilli(first.startedAtMs)), style = MaterialTheme.typography.titleMedium)
                    val duration = ((first.endedAtMs - first.startedAtMs) / 60000).coerceAtLeast(0)
                    Text("${if (duration == 0L) "<1" else duration} min · Serie: ${session.sumOf { it.sets }} · ${kg.format(session.sumOf { it.volumeKg })} kg")
                    if (exerciseKey == null) {
                        Text(session.mapNotNull { byKey[it.historyRef().key]?.name ?: it.exerciseName }.distinct().joinToString().ifEmpty { "Brak zapisanych serii." },
                            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    } else {
                        ExerciseHistorySets(dao, session)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExerciseHistorySets(dao: BioDao, session: List<HistoryExerciseVolume>) {
    val sessionId = session.first().sessionId
    val sets by remember(dao, sessionId) { dao.observeSetsForSession(sessionId) }.collectAsState(initial = null)
    val matches = remember(sets, session) {
        val identities = session.map { it.exerciseId to it.exerciseName }.toSet()
        sets?.filter { (it.exerciseId to it.exerciseName) in identities }
            ?.sortedWith(compareBy({ it.timestampMs }, { it.id }))
    }
    // Keep each session card at its expected height while Room loads the individual sets.
    val count = matches?.size ?: session.sumOf { it.sets }
    repeat(count) { index ->
        val set = matches?.get(index)
        val line = when {
            set != null -> "Seria ${index + 1} · ${setKg(set.weightKg)} kg × ${set.reps} powt."
            index == 0 -> "Wczytywanie serii…"
            else -> ""
        }
        Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    }
}

internal fun HistoryExerciseVolume.historyRef(): ExerciseRef =
    historyExerciseRef(exerciseId, exerciseName.orEmpty())

internal fun historyExerciseRef(id: String?, name: String): ExerciseRef =
    if (id == null) ExerciseRef.fromName(name) else ExerciseRef.fromStored(id, name)
