package com.bioos.data.micro

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ScheduledSupplement(
    val id: String, val name: String, val portion: String, val timing: String, val takenOn: String = ""
)

internal class SupplementSchedule(private val prefs: SharedPreferences) {
    private val state = MutableStateFlow(read())
    val entries = state.asStateFlow()

    private fun read(): List<ScheduledSupplement> {
        val array = JSONArray(prefs.getString("schedule", "[]"))
        return List(array.length()) { index ->
            val row = array.getJSONObject(index)
            ScheduledSupplement(row.getString("id"), row.getString("name"), row.optString("portion"),
                row.optString("timing"), row.optString("takenOn"))
        }
    }

    @Synchronized
    fun save(id: String?, name: String, portion: String, timing: String) {
        if (name.isBlank()) return
        val rows = state.value
        val entry = ScheduledSupplement(id ?: UUID.randomUUID().toString(), name.trim(), portion.trim(), timing.trim())
        write(if (id == null) rows + entry else rows.map { if (it.id == id) entry.copy(takenOn = it.takenOn) else it })
    }

    @Synchronized
    fun mark(id: String, day: String, taken: Boolean) = write(state.value.map {
        if (it.id == id) it.copy(takenOn = if (taken) day else "") else it
    })

    @Synchronized
    fun remove(id: String) = write(state.value.filterNot { it.id == id })

    private fun write(rows: List<ScheduledSupplement>) {
        val array = JSONArray()
        for (row in rows) array.put(JSONObject().put("id", row.id).put("name", row.name).put("portion", row.portion)
            .put("timing", row.timing).put("takenOn", row.takenOn))
        prefs.edit().putString("schedule", array.toString()).apply()
        state.value = rows
    }
}
