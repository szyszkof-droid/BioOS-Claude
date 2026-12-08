package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.domain.strength.MuscleRole
import com.bioos.domain.strength.AtlasList
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.domain.strength.Exercise
import com.bioos.domain.strength.MuscleGroup
import java.io.Serializable

internal enum class AtlasGear(val label: String, val dbValues: Set<String>, vararg val catalogIds: String) {
    BAR("Sztanga", setOf("barbell", "e-z curl bar"), "bench_bb", "row_bb", "ohp_bb", "squat_bb", "box_squat", "rdl_bb", "hip_thrust", "curl_db", "skullcrusher"),
    DUMBBELL("Hantle", setOf("dumbbell"), "bench_db", "incline_db", "row_db", "ohp_db", "lateral_raise", "goblet_squat", "rdl_db", "hip_thrust_db", "curl_db", "hammer_curl", "skullcrusher", "calf_raise_db"),
    CABLE("Wyciąg", setOf("cable"), "lat_pulldown", "cable_row", "face_pull", "triceps_pushdown", "cable_crunch"),
    MACHINE("Maszyna", setOf("machine"), "chest_fly_machine", "leg_press", "leg_curl", "hip_abduction"),
    BODY("Masa ciała", setOf("body only"), "pushup", "pike_pushup", "dips", "pullup", "bulgarian_split", "single_leg_rdl", "glute_bridge", "back_extension", "bench_dip", "calf_raise", "calf_raise_single", "crunch"),
    BENCH("Ławka", emptySet(), "bench_bb", "bench_db", "incline_db", "box_squat", "bulgarian_split", "hip_thrust_db", "hip_thrust", "bench_dip", "back_extension"),
    BACKPACK("Plecak", emptySet(), "row_backpack", "curl_backpack")
}

internal val atlasMuscleGroups = mapOf(
    "chest" to MuscleGroup.CHEST, "lats" to MuscleGroup.BACK, "middle back" to MuscleGroup.BACK,
    "lower back" to MuscleGroup.BACK, "traps" to MuscleGroup.BACK, "shoulders" to MuscleGroup.SHOULDERS,
    "quadriceps" to MuscleGroup.QUADS, "hamstrings" to MuscleGroup.HAMSTRINGS, "glutes" to MuscleGroup.GLUTES,
    "biceps" to MuscleGroup.BICEPS, "triceps" to MuscleGroup.TRICEPS, "calves" to MuscleGroup.CALVES, "abdominals" to MuscleGroup.ABS
)

internal data class AtlasFilters(val groups: Set<MuscleGroup> = emptySet(), val gear: Set<AtlasGear> = emptySet()) : Serializable {
    val size get() = groups.size + gear.size
    fun matches(e: CustomExerciseDefinition): Boolean {
        if (groups.isNotEmpty() && groups.none { e.muscleRoles[it] == MuscleRole.PRIMARY }) return false
        if (gear.isEmpty()) return true
        val equipment = " " + AtlasList.fold(e.equipment).replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        return gear.any { option -> (option.dbValues + AtlasList.fold(option.label)).any { " $it " in equipment } }
    }
    fun matches(e: Exercise) = (groups.isEmpty() || e.group in groups) && (gear.isEmpty() || gear.any { e.id in it.catalogIds })
    fun matches(e: FreeDbExerciseEntry) =
        (groups.isEmpty() || e.primaryMuscles.split(',').any { atlasMuscleGroups[it.trim().lowercase()] in groups }) &&
            (gear.isEmpty() || gear.any { e.equipment.trim().lowercase() in it.dbValues })
}

private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AtlasFilterSheet(draft: AtlasFilters, count: Int, change: (AtlasFilters) -> Unit, apply: () -> Unit, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = BioTokens.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Filtry Atlasu", style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                BioSectionLabel("Główna partia mięśniowa")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MuscleGroup.entries.forEach { g ->
                        AtlasFilterChip(g.label, g in draft.groups) { change(draft.copy(groups = draft.groups.toggle(g))) }
                    }
                }
                BioSectionLabel("Sprzęt", Modifier.padding(top = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AtlasGear.entries.forEach { g ->
                        AtlasFilterChip(g.label, g in draft.gear) { change(draft.copy(gear = draft.gear.toggle(g))) }
                    }
                }
                TextButton(enabled = draft.size > 0, onClick = { change(AtlasFilters()) }) { Text("Wyczyść filtry") }
            }
            BioButton("Zastosuj · wyniki: $count", apply, Modifier.fillMaxWidth().testTag("atlas_apply"))
            BioButton("Anuluj", dismiss, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
        }
    }
}

@Composable
internal fun AtlasFilterChip(label: String, selected: Boolean, toggle: () -> Unit) {
    FilterChip(selected, toggle, label = { Text(label) }, colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = BioTokens.AccentContainer, selectedLabelColor = BioTokens.Accent
    ))
}
