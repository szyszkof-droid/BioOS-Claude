package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.db.BioDao
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class WeekExercise(val key: String, val name: String, val muscle: String, val start: LocalDate) : Serializable

@Composable
internal fun WeekExerciseSetsScreen(
    dao: BioDao, exercise: WeekExercise, zone: ZoneId,
    definitions: List<CustomExerciseDefinition> = emptyList(), onBack: () -> Unit
) {
    var selectedSession by rememberSaveable(exercise) { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val history = finishedStrengthHistory(dao, exercise.start, exercise.start.plusWeeks(1), zone)
    val sessions = remember(history, exercise.key) {
        history?.filter { it.sets > 0 && it.historyRef().key == exercise.key }?.groupBy { it.sessionId }
    }
    val sessionId = selectedSession
    if (sessionId != null) {
        BackHandler { selectedSession = null }
        StrengthSummaryRoute(dao, sessionId, onHistory = { selectedSession = null }, definitions = definitions,
            returnLabel = "Wróć do serii ćwiczenia")
        return
    }
    val date = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    val sessionDate = remember(zone) { DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm").withZone(zone) }
    LazyColumn(state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć do punktu wykresu") }
                Text(exercise.name, style = MaterialTheme.typography.headlineSmall)
            }
            Text("${exercise.muscle} · ${exercise.start.format(date)}–${exercise.start.plusDays(6).format(date)}",
                color = BioTokens.TextSecondary)
        }
        if (sessions == null) item { Text("Wczytywanie serii…") }
        else {
            item { BioSectionLabel("Wykonane serie · ${sessions.values.sumOf { rows -> rows.sumOf { it.sets } }}") }
            if (sessions.isEmpty()) item { Text("Brak serii w tym tygodniu.") }
            items(sessions.values.toList(), key = { it.first().sessionId }) { session ->
                BioCard {
                    val first = session.first()
                    Row(Modifier.fillMaxWidth().heightIn(min = BioTokens.MinTouch)
                        .clickable(onClickLabel = "Otwórz podsumowanie treningu") { selectedSession = first.sessionId },
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sessionDate.format(Instant.ofEpochMilli(first.startedAtMs)), style = MaterialTheme.typography.titleMedium)
                            Text("Podsumowanie treningu", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = BioTokens.TextSecondary)
                    }
                    ExerciseHistorySets(dao, session)
                }
            }
        }
    }
}
