package com.bioos.data.strength

import com.bioos.data.db.BioDao
import com.bioos.data.db.StrengthPreference
import com.bioos.data.db.StrengthSetEntity
import com.bioos.domain.strength.*
import org.json.JSONArray
import org.json.JSONObject

/** All stations are keyed by the movement, stable station name and convention (total/per hand). */
internal data class StationSettings(
    val stations: List<LoadOptions> = emptyList(),
    val selected: String? = null,
    val revision: Long = 0
) {
    val current get() = stations.firstOrNull { it.identity == selected }

    fun select(value: LoadOptions?): StationSettings {
        // W bazie przechowujemy posortowane poziomy. Inna kolejność tej samej listy
        // nie wyznacza nowej drabinki ani nie zmienia kolejności zapisanych stanowisk.
        val normalized = value?.copy(weights = value.levels)
        if (normalized == current && selected == normalized?.identity) return this
        return copy(
            stations = if (normalized == null) stations
                else stations.filterNot { it.identity == normalized.identity } + normalized,
            selected = normalized?.identity
        )
    }

    fun encode(): String = JSONObject().apply {
        put("selected", selected)
        put("stations", JSONArray().also { rows ->
            for (s in stations) rows.put(JSONObject().apply {
                put("key", s.key)
                put("unit", s.unit.name)
                put("step", s.stepKg)
                put("levels", JSONArray(s.levels))
            })
        })
    }.toString()

    companion object {
        const val READINESS = "@return"
        fun from(row: StrengthPreference?): StationSettings {
            if (row == null) return StationSettings()
            val json = JSONObject(row.payload)
            val a = json.getJSONArray("stations")
            val stations = List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val levels = o.getJSONArray("levels")
                LoadOptions(o.getString("key"), LoadUnit.valueOf(o.getString("unit")),
                    List(levels.length()) { levels.getDouble(it).toFloat() },
                    if (o.has("step")) o.getDouble("step").toFloat() else null)
            }
            val key = json.optString("selected").takeIf { it.isNotBlank() }
            require(key == null || stations.count { it.identity == key } == 1)
            return StationSettings(stations, key, row.revision)
        }

        fun readiness(row: StrengthPreference?) =
            if (row == null) ReturnState.NORMAL else ReturnState.entries.firstOrNull { it.name == row.payload } ?: ReturnState.STOP
    }
}

internal suspend fun BioDao.trainingContext(ref: ExerciseRef): TrainingContext {
    val settings = StationSettings.from(strengthPreference(ref.key))
    val safety = strengthPreference(StationSettings.READINESS)
    return TrainingContext(settings.current, StationSettings.readiness(safety), settings.revision, safety?.revision ?: 0L)
}

internal val StrengthSetEntity.movementKey get() = ExerciseRef.fromStored(exerciseId, exerciseName).key
internal val StrengthSetEntity.role get() = SetRole.entries.firstOrNull { it.name == setRole } ?: SetRole.UNKNOWN
internal val StrengthSetEntity.reserve get() = rir.takeIf { it in 0..10 }
internal fun StrengthSetEntity.toRecord() =
    SetRecord(movementKey, sessionId, timestampMs, weightKg, reps, reserve, role, loadIdentity, techniqueIssue == true, stopped == true)

/** No cross-movement or cross-equipment borrowing of reserve or pulse recovery. */
internal fun StrengthSetEntity.matchesLive(session: Long?, key: String, station: String?) =
    sessionId == session && movementKey == key && loadIdentity == station && role.isBase &&
        techniqueIssue != true && stopped != true
