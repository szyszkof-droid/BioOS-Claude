package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.db.BioDao
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.nav.LocalRouteState
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Zachowujemy dotychczasowe notatki tekstowe. Nagłówek oceny jest zapisywany tylko po wybraniu oceny.
private val ratingHeader = Regex("""\ABioOS/1 energia=([1-5])\n""")

private enum class SummaryExit { BACK, HISTORY, PLAN, ROUTE }

@Composable
internal fun StrengthSummaryRoute(dao: BioDao, sessionId: Long?, onHistory: () -> Unit, onPlan: (() -> Unit)? = null, definitions: List<CustomExerciseDefinition> = emptyList(), returnLabel: String = "Historia sesji", onSystemBack: () -> Unit = onHistory) {
    key(sessionId) {
        val snapshot by produceState<Pair<WorkoutSessionEntity?, List<StrengthSetEntity>>?>(null, dao, sessionId) {
            if (sessionId == null) value = null to emptyList()
            else kotlinx.coroutines.flow.combine(dao.observeFinishedStrengthSession(sessionId), dao.observeSetsForSession(sessionId)) {
                session, sets -> session to sets.asReversed()
            }.collect { value = it }
        }
        val loaded = snapshot
        val session = loaded?.first
        when {
            loaded == null -> Text("Wczytywanie podsumowania…", Modifier.padding(16.dp))
            session == null -> Column(Modifier.padding(16.dp)) {
                Text("Zakończona sesja jest niedostępna.")
                BioButton(returnLabel, onHistory)
            }
            else -> StrengthSessionSummary(session, loaded.second, definitions,
                onSaveNotes = { previous, notes -> dao.updateStrengthNotes(session.id, previous, notes) == 1 },
                onHistory = onHistory, onBack = onPlan, returnLabel = returnLabel, onSystemBack = onSystemBack)
        }
    }
}

@Composable
private fun StrengthSessionSummary(
    session: WorkoutSessionEntity, sets: List<StrengthSetEntity>, definitions: List<CustomExerciseDefinition>,
    onSaveNotes: suspend (String, String) -> Boolean, onHistory: () -> Unit, onBack: (() -> Unit)?, returnLabel: String, onSystemBack: () -> Unit
) {
    val pl = remember { Locale.forLanguageTag("pl-PL") }
    val format = remember { NumberFormat.getNumberInstance(pl).apply { maximumFractionDigits = 1 } }
    val time = remember(session.startedAtMs) { SimpleDateFormat("dd.MM.yyyy · HH:mm", pl).format(Date(session.startedAtMs)) }
    val elapsed = ((session.endedAtMs!! - session.startedAtMs) / 1000).coerceAtLeast(0)
    val groups = remember(sets) { sets.groupBy { historyExerciseRef(it.exerciseId, it.exerciseName).key } }
    val rating = ratingHeader.find(session.notes)
    val note = session.notes.removePrefix(rating?.value.orEmpty())
    var editing by rememberSaveable { mutableStateOf(false) }
    var initial by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf("") }
    var energy by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val notes = if (energy == 0) draft else "BioOS/1 energia=$energy\n$draft"
    val dirty = editing && notes != initial
    val nav = LocalRouteState.current
    var pendingExit by rememberSaveable { mutableStateOf<SummaryExit?>(null) }
    var pendingRoute by rememberSaveable { mutableStateOf<AppRoute?>(null) }
    fun leave(exit: SummaryExit) {
        editing = false
        pendingExit = null
        when (exit) {
            SummaryExit.BACK -> onSystemBack()
            SummaryExit.HISTORY -> onHistory()
            SummaryExit.PLAN -> onBack?.invoke()
            SummaryExit.ROUTE -> pendingRoute?.let { nav?.go(it) }
        }
        pendingRoute = null
    }
    fun requestExit(exit: SummaryExit) {
        if (!busy) {
            if (dirty) pendingExit = exit else leave(exit)
        }
    }
    BackHandler(enabled = dirty || busy) { requestExit(SummaryExit.BACK) }
    if (nav != null && (dirty || busy)) {
        DisposableEffect(nav) {
            nav.deferNavigation = { route ->
                if (editing && !busy) {
                    pendingRoute = route
                    pendingExit = SummaryExit.ROUTE
                }
                editing
            }
            onDispose { nav.deferNavigation = null }
        }
    }
    pendingExit?.let { exit ->
        fun resumeEditing() {
            pendingExit = null
            pendingRoute = null
        }
        AlertDialog(onDismissRequest = ::resumeEditing, containerColor = BioTokens.Surface,
            title = { Text("Odrzucić niezapisane zmiany?") },
            text = { Text("Zmiany w notatce i ocenie treningu zostaną utracone.") },
            confirmButton = {
                BioButton("Odrzuć zmiany", { leave(exit) }, kind = BioButtonKind.DANGER)
            },
            dismissButton = { TextButton(onClick = ::resumeEditing) { Text("Wróć do edycji") } })
    }
    fun saveReview() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (onSaveNotes(initial, notes)) editing = false
                else error = "! Sesja uległa zmianie. Otwórz edycję ponownie."
            } catch (e: android.database.SQLException) {
                error = "! Nie udało się zapisać. Spróbuj ponownie."
            } finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().imePadding().testTag("strength_summary")) {
        LazyColumn(Modifier.weight(1f).testTag("summary_content"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BioSectionLabel("Sesja zakończona")
                Text("Podsumowanie treningu", style = MaterialTheme.typography.headlineMedium)
                Text("$time · ${elapsed / 60} min ${elapsed % 60} s", color = BioTokens.TextSecondary)
            }
            item {
                BioCard {
                    BioSectionLabel("Łączny tonaż")
                    Text("${format.format(sets.sumOf { it.weightKg.toDouble() * it.reps })} kg",
                        style = MaterialTheme.typography.headlineMedium, color = BioTokens.Accent)
                    Text("Ukończone serie · ${sets.size}    Powtórzenia · ${sets.sumOf { it.reps }}")
                    Text("Średnie RPE · " + if (sets.isEmpty()) "—" else format.format(sets.map { 10 - it.rir }.average()))
                    Text("Szczyt tętna · " + (sets.mapNotNull { it.peakBpm }.maxOrNull()?.let { "$it BPM" } ?: "—"))
                }
            }
            item { BioSectionLabel("Wykonane ćwiczenia · ${groups.size}") }
            if (groups.isEmpty()) item { Text("Brak zapisanych serii.") }
            groups.forEach { (key, series) ->
                item(key = key) {
                    BioCard {
                        Text(definitions.firstOrNull { it.ref.key == key }?.name ?: series.first().exerciseName, style = MaterialTheme.typography.titleMedium)
                        series.forEachIndexed { index, set ->
                            Text("${index + 1}. ${setKg(set.weightKg)} kg × ${set.reps} · RIR ${set.rir}")
                        }
                    }
                }
            }
            item {
                BioCard {
                    BioSectionLabel("Ocena sesji i notatka")
                    if (editing) {
                        Text("Poziom energii · " + if (energy == 0) "—" else "$energy/5")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            for (value in 1..5) FilterChip(selected = energy == value, enabled = !busy,
                                onClick = { energy = if (energy == value) 0 else value }, label = { Text("$value") })
                        }
                        OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth().testTag("summary_note"),
                            label = { Text("Notatka") }, enabled = !busy, maxLines = 4)
                        error?.let { Text(it, color = BioTokens.Warn) }
                        Row {
                            TextButton(enabled = !busy, onClick = ::saveReview) { Text("Zapisz") }
                            TextButton(enabled = !busy, onClick = { editing = false }) { Text("Anuluj") }
                        }
                    } else {
                        Text("Energia · " + (rating?.groupValues?.get(1)?.let { "$it/5" } ?: "—"))
                        if (note.isNotBlank()) Text(note)
                        BioButton("Edytuj ocenę i notatkę", {
                            initial = session.notes
                            draft = note
                            energy = rating?.groupValues?.get(1)?.toInt() ?: 0
                            error = null
                            editing = true
                        }, kind = BioButtonKind.GHOST)
                    }
                }
            }
            if (onBack != null) item { BioButton("Wróć do planu dnia", { requestExit(SummaryExit.PLAN) }, kind = BioButtonKind.GHOST) }
        }
        BioBottomActionBar(solid = true) {
            BioButton(returnLabel, { requestExit(SummaryExit.HISTORY) }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}
