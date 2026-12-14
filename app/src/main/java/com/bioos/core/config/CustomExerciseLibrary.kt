package com.bioos.core.config

import android.content.SharedPreferences
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.MuscleRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class CustomExerciseDefinition(
    val name: String,
    val equipment: String,
    val movement: String,
    val startKg: Float?,
    val startReps: Int?,
    // Older sets and favorites identify a custom exercise by its original name.
    val historyName: String = name,
    val englishName: String = "",
    val techniqueNotes: String = "",
    val muscleRoles: Map<MuscleGroup, MuscleRole> = emptyMap(),
    val movementTempo: String = "",
    val workingSets: Int? = null,
    val restSeconds: Int? = null,
    val pairedLoad: Boolean = false,
    val exerciseType: com.bioos.domain.strength.ExerciseType? = null,
    val techniqueChecks: String = "",
    val substitutes: List<String> = emptyList()
) {
    val ref get() = ExerciseRef(null, historyName)
    fun matchesName(key: String) = key == ref.key || key == ExerciseRef(null, name).key
}

private val tempoPattern = Regex("""(?:[0-9]{1,2}|[Xx])(?:\s*[-–]\s*(?:[0-9]{1,2}|[Xx])){3}""")
internal fun validMovementTempo(value: String) = value.isBlank() || tempoPattern.matches(value.trim())

class CustomExerciseLibrary(private val prefs: SharedPreferences) {
    private val storageKey = "custom_exercise_definitions_v1"
    private val saved = MutableStateFlow(load())
    val definitions = saved.asStateFlow()

    private fun load(): List<CustomExerciseDefinition> {
        val entries = JSONArray(prefs.getString(storageKey, "[]"))
        return List(entries.length()) { i ->
            val item = entries.getJSONObject(i)
            CustomExerciseDefinition(item.getString("name"), item.optString("equipment"), item.optString("movement"),
                if (item.has("kg")) item.getDouble("kg").toFloat() else null,
                if (item.has("reps")) item.getInt("reps") else null,
                item.optString("historyName", item.getString("name")),
                item.optString("englishName"), item.optString("techniqueNotes"),
                buildMap {
                    val roles = item.optJSONObject("muscleRoles")
                    for (group in MuscleGroup.entries) {
                        MuscleRole.entries.find { it.name == roles?.optString(group.name) }?.let { put(group, it) }
                    }
                }, item.optString("movementTempo"),
                workingSets = item.optInt("workingSets").takeIf { it > 0 },
                restSeconds = item.optInt("restSeconds").takeIf { it > 0 }, pairedLoad = item.optBoolean("pairedLoad"),
                exerciseType = com.bioos.domain.strength.ExerciseType.entries.find { it.name == item.optString("exerciseType") },
                techniqueChecks = item.optString("techniqueChecks"),
                substitutes = item.optJSONArray("substitutes")?.let { keys -> List(keys.length()) { keys.getString(it) } }.orEmpty())
        }
    }

    @Synchronized
    fun add(definition: CustomExerciseDefinition) = save(null, definition)

    @Synchronized
    fun save(originalKey: String?, definition: CustomExerciseDefinition): Boolean {
        val existing = saved.value.firstOrNull { it.ref.key == originalKey }
        if (originalKey != null && existing == null) return false
        val name = definition.name.trim()
        val item = definition.copy(name = name, historyName = existing?.historyName ?: name)
        if (item.workingSets?.let { it !in 1..99 } == true || item.restSeconds?.let { it !in 1..3600 } == true ||
            item.ref.key in item.substitutes || item.substitutes.distinct().size != item.substitutes.size) return false
        if (!validMovementTempo(item.movementTempo) || item.name.isEmpty() || !ExerciseRef.fromName(item.name).isCustom ||
            saved.value.any { it.ref.key != originalKey && it.matchesName(ExerciseRef(null, name).key) } ||
            item.startKg?.let { !it.isFinite() || it < 0 } == true ||
            item.startReps?.let { it !in 1..200 } == true) return false
        val updated = if (existing == null) saved.value + item else saved.value.map { if (it == existing) item else it }
        persist(updated)
        return true
    }

    @Synchronized
    fun delete(key: String): Boolean {
        if (saved.value.none { it.ref.key == key }) return false
        val updated = saved.value
            .filterNot { it.ref.key == key }
            .map { def -> if (key in def.substitutes) def.copy(substitutes = def.substitutes.filterNot { it == key }) else def }
        persist(updated)
        com.bioos.core.log.BioLog.i("Atlas: usunięto własne ćwiczenie")
        return true
    }

    private fun persist(updated: List<CustomExerciseDefinition>) {
        val entries = JSONArray()
        updated.forEach { exercise ->
            entries.put(JSONObject().put("name", exercise.name).put("historyName", exercise.historyName).put("equipment", exercise.equipment)
                .put("workingSets", exercise.workingSets).put("restSeconds", exercise.restSeconds)
                .put("pairedLoad", exercise.pairedLoad).put("exerciseType", exercise.exerciseType?.name)
                .put("techniqueChecks", exercise.techniqueChecks).put("substitutes", JSONArray(exercise.substitutes))
                .put("movementTempo", exercise.movementTempo).put("englishName", exercise.englishName).put("techniqueNotes", exercise.techniqueNotes)
                .put("muscleRoles", JSONObject().apply {
                    exercise.muscleRoles.forEach { (group, role) -> put(group.name, role.name) }
                })
                .put("movement", exercise.movement).put("kg", exercise.startKg?.toDouble()).put("reps", exercise.startReps))
        }
        prefs.edit().putString(storageKey, entries.toString()).apply()
        saved.value = updated
    }
}
