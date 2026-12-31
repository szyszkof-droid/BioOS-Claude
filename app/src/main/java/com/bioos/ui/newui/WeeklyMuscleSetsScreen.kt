package com.bioos.ui.newui

import com.bioos.ui.rememberLoadedState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.atlas.ExerciseAtlasRepository
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.data.db.BioDao
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.MuscleRole
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ExerciseCredit(val exerciseKey: String, val name: String, val sets: Int, val role: MuscleRole) {
    val credited get() = role.creditedSets(sets)
}

internal data class WeeklyMuscleSummary(
    val performed: Int, val byGroup: Map<String, List<ExerciseCredit>>, val unassigned: Int
)

internal fun weeklyMuscleSummary(
    counts: Collection<ExerciseSetCount>, definitions: Map<String, CustomExerciseDefinition>, database: List<FreeDbExerciseEntry>
): WeeklyMuscleSummary {
    val groups = MuscleGroup.entries.associate { it.label to mutableListOf<ExerciseCredit>() }.toMutableMap()
    val entriesByName = database.associateBy { it.name.lowercase() }
    var unassigned = 0
    for ((ref, sets) in counts) {
        val own = definitions[ref.key]
        val roles = exerciseMuscleRoles(ref, own, entriesByName[ref.name.lowercase()])
        if (roles.isEmpty()) unassigned += sets
        roles.forEach { (group, role) ->
            groups.getOrPut(group) { mutableListOf() }.add(ExerciseCredit(ref.key, own?.name ?: ref.name, sets, role))
        }
    }
    return WeeklyMuscleSummary(counts.sumOf { it.sets }, groups, unassigned)
}

@Composable
internal fun WeeklyMuscleSetsScreen(dao: BioDao, definitions: Map<String, CustomExerciseDefinition>, onBack: () -> Unit) {
    val today = LocalDate.parse(rememberDayKey())
    val zone = ZoneId.systemDefault()
    val weekStarts = remember(today) { List(4) { today.minusDays(27).plusWeeks(it.toLong()) } }
    val firstDay = weekStarts.last()
    val previousFirst = firstDay.minusWeeks(1)
    val history = finishedStrengthHistory(dao, weekStarts.first(), today.plusDays(1), zone)
    val counts = remember(history, weekStarts, zone) {
        history?.let { rows ->
            val boundaries = (weekStarts + today.plusDays(1)).map { it.atStartOfDay(zone).toInstant().toEpochMilli() }
            boundaries.zipWithNext { start, end ->
                exerciseSetCounts(rows.filter { it.startedAtMs >= start && it.startedAtMs < end })
            }
        }
    }
    val context = LocalContext.current.applicationContext
    val needsDatabase = counts.orEmpty().any { week ->
        week.values.any { it.ref.isCustom && it.ref.key !in definitions }
    }
    val database = if (needsDatabase) {
        rememberLoadedState<List<FreeDbExerciseEntry>?>(null, context) {
            ExerciseAtlasRepository.get(context).loadDatabase()
        }.value
    } else emptyList()
    val summary = remember(counts, definitions, database) {
        if (database == null) null else counts?.map { weeklyMuscleSummary(it.values, definitions, database) }
    }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedWeek by rememberSaveable(today.toString()) { mutableStateOf<Int?>(null) }
    var detail by rememberSaveable { mutableStateOf<WeekExercise?>(null) }
    val chartScroll = rememberLazyListState()
    val exercise = detail
    BackHandler { if (exercise == null) onBack() else detail = null }
    if (exercise != null) {
        WeekExerciseSetsScreen(dao, exercise, zone, definitions.values.toList()) { detail = null }
        return
    }
    LazyColumn(state = chartScroll, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć do historii") }
                Text("Serie tygodniowe według partii", style = MaterialTheme.typography.headlineSmall)
            }
            val date = DateTimeFormatter.ofPattern("dd.MM")
            Text("Ostatnie 7 dni · ${firstDay.format(date)}–${today.format(date)}", color = BioTokens.TextSecondary)
            Text("Poprzednie 7 dni · ${previousFirst.format(date)}–${firstDay.minusDays(1).format(date)}", color = BioTokens.TextSecondary)
        }
        if (summary == null) {
            item { Text("Wczytywanie serii…") }
        } else {
            val current = summary.last()
            val previous = summary[summary.lastIndex - 1]
            item {
                BioCard {
                    BioSectionLabel("Wykonane serie · zakończone treningi")
                    Text(current.performed.toString(), style = MaterialTheme.typography.headlineMedium, color = BioTokens.Accent)
                    ComparisonLine(previous.performed.toFloat(), current.performed.toFloat())
                    if (current.unassigned > 0 || previous.unassigned > 0) {
                        Text("Bez przypisanej partii · ${current.unassigned}", color = BioTokens.TextSecondary)
                        ComparisonLine(previous.unassigned.toFloat(), current.unassigned.toFloat())
                    }
                }
            }
            item { BioSectionLabel("Serie przeliczeniowe") }
            val groups = summary.flatMap { it.byGroup.keys }.distinct()
            items(groups.sortedByDescending { current.byGroup[it].orEmpty().totalSets() }, key = { it }) { group ->
                val credits = current.byGroup[group].orEmpty()
                val oldCredits = previous.byGroup[group].orEmpty()
                val total = credits.totalSets()
                val open = expanded == group
                BioCard {
                    Row(Modifier.fillMaxWidth().heightIn(min = BioTokens.MinTouch).clickable {
                        selectedWeek = null
                        expanded = if (open) null else group
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(group)
                            ComparisonLine(oldCredits.totalSets(), total)
                        }
                        Text(setKg(total), Modifier.semantics { contentDescription = "$group · serie przeliczeniowe: ${setKg(total)}" }, color = BioTokens.Accent)
                        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            if (open) "Zwiń składniki sumy" else "Pokaż składniki sumy")
                    }
                    if (open) {
                        val totals = summary.map { it.byGroup[group].orEmpty().totalSets() }
                        WeeklySetsChart(group, weekStarts, totals, selectedWeek) { selectedWeek = it }
                        val index = selectedWeek
                        if (index == null) {
                            CreditDetails("Ostatnie 7 dni", credits)
                            CreditDetails("Poprzednie 7 dni", oldCredits)
                        } else {
                            val start = weekStarts[index]
                            val date = DateTimeFormatter.ofPattern("dd.MM.yyyy")
                            CreditDetails("${start.format(date)}–${start.plusDays(6).format(date)}", summary[index].byGroup[group].orEmpty()) { credit ->
                                detail = WeekExercise(credit.exerciseKey, credit.name, group, start)
                            }
                            Text("Suma serii przeliczeniowych · ${setKg(totals[index])}", color = BioTokens.Accent)
                            BioButton("Wróć do porównania", { selectedWeek = null }, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
                        }
                    }
                }
            }
        }
    }
}

private fun List<ExerciseCredit>.totalSets() = sumOf { it.credited.toDouble() }.toFloat()

@Composable
private fun ComparisonLine(previous: Float, current: Float) {
    val difference = current - previous
    val change = if (difference > 0) "+${setKg(difference)}" else setKg(difference)
    Text("Poprzednio ${setKg(previous)} · zmiana $change", color = BioTokens.TextSecondary, fontSize = BioTokens.Helper)
}

@Composable
private fun CreditDetails(period: String, credits: List<ExerciseCredit>, onExercise: ((ExerciseCredit) -> Unit)? = null) {
    BioSectionLabel(period, Modifier.padding(top = 6.dp))
    if (credits.isEmpty()) Text("Brak serii", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
    credits.sortedByDescending { it.credited }.forEach { credit ->
        val row = if (onExercise != null) Modifier.heightIn(min = BioTokens.MinTouch)
            .clickable(onClickLabel = "Pokaż serie z tygodnia") { onExercise(credit) } else Modifier
        Row(Modifier.fillMaxWidth().then(row), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
                Text(credit.name, style = MaterialTheme.typography.bodyMedium)
                Text("${credit.sets} × ${credit.role.percent}% = ${setKg(credit.credited)}",
                    fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
            }
            if (onExercise != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = BioTokens.TextSecondary)
        }
    }
}
