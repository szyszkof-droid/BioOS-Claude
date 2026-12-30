package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.strength.reserve
import com.bioos.data.strength.role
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
internal fun StrengthSummaryRoute(dao: BioDao, sessionId: Long?, onHistory: () -> Unit, onPlan: (() -> Unit)? = null, definitions: List<CustomExerciseDefinition> = emptyList(), returnLabel: String = "Historia sesji", onSystemBack: () -> Unit = onHistory, onDeleted: () -> Unit = onHistory, onMissing: (() -> Unit)? = null) {
    key(sessionId) {
        val snapshot by remember(dao, sessionId) {
            if (sessionId == null) kotlinx.coroutines.flow.flowOf(null to emptyList<StrengthSetEntity>())
            else kotlinx.coroutines.flow.combine(
                dao.observeFinishedStrengthSession(sessionId), dao.observeSetsForSession(sessionId)
            ) { session, sets -> session to sets.asReversed() }
        }.collectAsState(initial = null)
        val loaded = snapshot
        val session = loaded?.first
        when {
            loaded == null -> Text("Wczytywanie podsumowania…", Modifier.padding(16.dp))
            session == null -> {
                if (onMissing != null) {
                    LaunchedEffect(sessionId) { onMissing() }
                } else {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Zakończona sesja jest niedostępna.")
                        BioButton(returnLabel, onHistory)
                    }
                }
            }
            else -> StrengthSessionSummary(session, loaded.second, definitions,
                onTechnique = { dao.reviseTechnique(it, it.techniqueIssue != true) },
                onSaveNotes = { previous, notes -> dao.updateStrengthNotes(session.id, previous, notes) == 1 },
                onUpdateSet = { set, kg, reps, rir ->
                    val ok = dao.reviseStrengthSet(set, true, kg, reps, rir)
                    if (ok) com.bioos.core.log.BioLog.i("Siła: zaktualizowano serię w historii")
                    ok
                },
                onDeleteSet = { set ->
                    val ok = dao.removeStrengthSet(set, true, false)
                    if (ok) com.bioos.core.log.BioLog.i("Siła: usunięto serię z historii")
                    ok
                },
                onDeleteSession = {
                    val ok = dao.deleteStrengthSession(session.id) > 0
                    if (ok) com.bioos.core.log.BioLog.i("Siła: usunięto sesję treningową")
                    ok
                },
                onHistory = onHistory, onBack = onPlan, returnLabel = returnLabel, onSystemBack = onSystemBack, onSessionDeleted = onDeleted)
        }
    }
}

@Composable
private fun StrengthSessionSummary(
    session: WorkoutSessionEntity, sets: List<StrengthSetEntity>, definitions: List<CustomExerciseDefinition>,
    onTechnique: suspend (StrengthSetEntity) -> Boolean,
    onSaveNotes: suspend (String, String) -> Boolean,
    onUpdateSet: suspend (StrengthSetEntity, Float, Int, Int) -> Boolean,
    onDeleteSet: suspend (StrengthSetEntity) -> Boolean,
    onDeleteSession: suspend () -> Boolean,
    onHistory: () -> Unit, onBack: (() -> Unit)?, returnLabel: String, onSystemBack: () -> Unit,
    onSessionDeleted: () -> Unit = onHistory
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
    var confirmDeleteSession by rememberSaveable { mutableStateOf(false) }
    var editingSet by remember { mutableStateOf<StrengthSetEntity?>(null) }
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
    editingSet?.let { targetSet ->
        EditLoggedSetDialog(
            set = targetSet,
            onDismiss = { editingSet = null },
            onTechnique = {
                editingSet = null
                if (!busy) {
                    busy = true
                    scope.launch {
                        try { if (!onTechnique(targetSet)) error = "Seria się zmieniła. Sprawdź ją ponownie." }
                        catch (_: android.database.SQLException) { error = "! Nie udało się zmienić oznaczenia." }
                        finally { busy = false }
                    }
                }
            },
            onSave = { kg, reps, rir ->
                editingSet = null
                if (!busy) {
                    busy = true
                    scope.launch {
                        try { if (!onUpdateSet(targetSet, kg, reps, rir)) error = "Seria się zmieniła. Sprawdź ją ponownie." }
                        catch (_: android.database.SQLException) { error = "! Nie udało się zaktualizować serii." }
                        finally { busy = false }
                    }
                }
            },
            onDelete = {
                editingSet = null
                if (!busy) {
                    busy = true
                    scope.launch {
                        try { if (!onDeleteSet(targetSet)) error = "Seria się zmieniła. Nie usunięto jej." }
                        catch (_: android.database.SQLException) { error = "! Nie udało się usunąć serii." }
                        finally { busy = false }
                    }
                }
            }
        )
    }
    if (confirmDeleteSession) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSession = false },
            containerColor = BioTokens.Surface,
            title = { Text("Usunąć sesję treningową?", color = BioTokens.Text) },
            text = { Text("Sesja i wszystkie jej serie zostaną trwale usunięte z historii. Tej operacji nie można cofnąć.", color = BioTokens.TextSecondary) },
            confirmButton = {
                BioButton("Usuń sesję", {
                    confirmDeleteSession = false
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                if (onDeleteSession()) onSessionDeleted()
                                else error = "! Nie udało się usunąć sesji."
                            } catch (_: android.database.SQLException) {
                                error = "! Nie udało się usunąć sesji."
                            } finally { busy = false }
                        }
                    }
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = { TextButton(onClick = { confirmDeleteSession = false }) { Text("Anuluj") } }
        )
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
                    val working = sets.filter { it.role.countsForVolume }
                if (working.size < sets.size) {
                    if (working.isEmpty()) {
                        Text("Tylko rozgrzewka. Bez zmiany podstawy progresji.")
                    } else {
                        val count = working.size
                        val word = when {
                            count == 1 -> "seria"
                            count % 10 in 2..4 && count % 100 !in 12..14 -> "serie"
                            else -> "serii"
                        }
                        val load = format.format(working.sumOf { it.weightKg.toDouble() * it.reps })
                        Text("Bez rozgrzewki · $count $word · $load kg")
                    }
                }
                Text("Średnie RPE · " + (sets.mapNotNull { it.reserve }.takeIf { it.isNotEmpty() }?.let { format.format(10.0 - it.average()) } ?: "—"))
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
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${index + 1}. ${setKg(set.weightKg)} kg × ${set.reps} · RIR ${set.reserve ?: "—"}")
                                Text(set.sessionLabel(), style = MaterialTheme.typography.bodySmall)
                            }
                                IconButton(
                                    onClick = { editingSet = set },
                                    enabled = !busy,
                                    modifier = Modifier.size(40.dp).testTag("summary_edit_set_${set.id}")
                                ) {
                                    Icon(Icons.Outlined.Edit, "Edytuj serię ${index + 1}", tint = BioTokens.TextSecondary)
                                }
                            }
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
            item {
                BioButton("Usuń sesję", { confirmDeleteSession = true }, Modifier.fillMaxWidth().testTag("delete_strength_session"),
                    enabled = !busy, kind = BioButtonKind.OUTLINED)
            }
            if (onBack != null) item { BioButton("Wróć do planu dnia", { requestExit(SummaryExit.PLAN) }, kind = BioButtonKind.GHOST) }
        }
        BioBottomActionBar(solid = true) {
            BioButton(returnLabel, { requestExit(SummaryExit.HISTORY) }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}
