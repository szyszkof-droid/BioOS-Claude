package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.data.db.BioDao
import com.bioos.data.db.HistoryExerciseVolume
import com.bioos.domain.strength.Exercise
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.MuscleRole
import java.time.LocalDate
import java.time.ZoneId

internal fun catalogMuscleRoles(exercise: Exercise): Map<String, MuscleRole> = buildMap {
    exercise.secondaryGroups.forEach { put(it.label, MuscleRole.ASSISTING) }
    put(exercise.group.label, MuscleRole.PRIMARY)
}

private val additionalMuscleLabels = mapOf(
    "forearms" to "Przedramiona", "neck" to "Szyja",
    "adductors" to "Przywodziciele", "abductors" to "Odwodziciele"
)

internal fun databaseMuscleRoles(entry: FreeDbExerciseEntry): Map<String, MuscleRole> = buildMap {
    fun label(raw: String): String {
        val key = raw.trim().lowercase()
        return atlasMuscleGroups[key]?.label ?: additionalMuscleLabels[key] ?: raw.trim()
    }
    entry.secondaryMuscles.filter { it.isNotBlank() }.forEach { put(label(it), MuscleRole.ASSISTING) }
    entry.primaryMuscles.split(',').filter { it.isNotBlank() }.forEach { put(label(it), MuscleRole.PRIMARY) }
}

internal fun exerciseMuscleRoles(ref: ExerciseRef, own: CustomExerciseDefinition?, entry: FreeDbExerciseEntry?): Map<String, MuscleRole> {
    if (own != null) return own.muscleRoles.mapKeys { it.key.label }
    ref.exercise?.let { return catalogMuscleRoles(it) }
    return entry?.takeIf { it.name.equals(ref.name, ignoreCase = true) }?.let(::databaseMuscleRoles).orEmpty()
}

internal fun MuscleRole.creditedSets(sets: Int) = sets * (percent / 100f)

internal data class ExerciseSetCount(val ref: ExerciseRef, val sets: Int)

internal fun exerciseSetCounts(history: List<HistoryExerciseVolume>): Map<String, ExerciseSetCount> =
    buildMap {
        for (row in history) {
            if (row.sets == 0) continue
            val ref = row.historyRef()
            put(ref.key, ExerciseSetCount(ref, (get(ref.key)?.sets ?: 0) + row.sets))
        }
    }

@Composable
internal fun finishedStrengthHistory(dao: BioDao, firstDay: LocalDate, untilDay: LocalDate, zone: ZoneId): List<HistoryExerciseVolume>? =
    key(dao, firstDay, untilDay, zone) {
        remember {
            dao.observeStrengthHistory(firstDay.atStartOfDay(zone).toInstant().toEpochMilli(),
                untilDay.atStartOfDay(zone).toInstant().toEpochMilli())
        }.collectAsState(initial = null).value
    }

@Composable
internal fun weeklyExerciseSets(dao: BioDao): Map<String, ExerciseSetCount>? {
    val today = LocalDate.parse(rememberDayKey())
    val rows = finishedStrengthHistory(dao, today.minusDays(6), today.plusDays(1), ZoneId.systemDefault())
    return remember(rows) { rows?.let(::exerciseSetCounts) }
}

@Composable
internal fun AtlasMuscleVolume(roles: Map<String, MuscleRole>, completedSets: Int?, editable: Boolean) {
    BioSectionLabel("Podział objętości")
    if (roles.isEmpty()) {
        Text(if (editable) "—  Partie można przypisać w edycji ćwiczenia." else "—  Brak przypisanych partii.",
            fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
        return
    }
    BioCard(container = BioTokens.SurfaceRaised) {
        Text("Serie z zakończonych treningów · 7 dni", fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
        Text("Serie ćwiczenia · ${completedSets ?: "—"}", modifier = Modifier.padding(vertical = 6.dp))
        BioSectionLabel("Serie przeliczeniowe")
        roles.entries.sortedBy { it.value.ordinal }.forEach { (group, role) ->
            val credited = completedSets?.let { setKg(role.creditedSets(it)) } ?: "—"
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = "$group · ${role.label} · ${role.percent}% · serie przeliczeniowe: $credited"
            }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(group)
                    Text("${role.label} · ${role.percent}%", color = BioTokens.TextSecondary, fontSize = BioTokens.Helper)
                }
                Text(credited, color = BioTokens.Accent)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MuscleRolePicker(roles: Map<MuscleGroup, MuscleRole>, toggle: (MuscleGroup, MuscleRole) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedRole by rememberSaveable { mutableStateOf(MuscleRole.PRIMARY) }
    BioButton(if (expanded) "Zwiń wybór partii" else "Przypisz partie mięśniowe", { expanded = !expanded },
        Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
    if (expanded) {
        BioSectionLabel("Rola partii")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MuscleRole.entries.forEach { role ->
                AtlasFilterChip("${role.label} · ${role.percent}%", role == selectedRole) { selectedRole = role }
            }
        }
        BioSectionLabel("Partie mięśniowe")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MuscleGroup.entries.forEach { group ->
                AtlasFilterChip(group.label, roles[group] == selectedRole) { toggle(group, selectedRole) }
            }
        }
    }
    if (roles.isNotEmpty()) {
        MuscleRole.entries.forEach { role ->
            val groups = roles.filterValues { it == role }.keys
            if (groups.isNotEmpty()) Text("${role.label} · ${groups.joinToString { it.label }}",
                fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
        }
    }
}
