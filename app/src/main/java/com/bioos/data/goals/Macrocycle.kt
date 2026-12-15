package com.bioos.data.goals

import android.content.SharedPreferences
import com.bioos.domain.body.Site
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.Serializable
import java.time.LocalDate
import java.util.Locale

internal val goalSites = listOf(Site.WAIST, Site.CHEST, Site.BICEPS, Site.THIGH)
internal val Goal.cycleTitle get() = when (this) {
    Goal.MASS -> "Budowa czystej masy"
    Goal.CUT -> "Redukcja tkanki tłuszczowej"
    Goal.MAINTAIN -> "Rekompozycja i siła bazowa"
}

internal fun String.goalNumber() = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
internal fun goalDecimal(n: Number) = String.format(Locale.forLanguageTag("pl-PL"), "%.2f", n.toDouble())
    .trimEnd('0').trimEnd(',')

internal data class LiftGoal(
    val key: String, val historyName: String, val kg: String = "", val reps: String = "5", val max: Boolean = false
) : Serializable {
    val valid get() = kg.goalNumber()?.let { it > 0.0 && it <= MAX_WEIGHT_KG } == true && (max || reps.toIntOrNull() in 1..200)
    companion object {
        const val MAX_WEIGHT_KG = 500.0
    }
}

internal data class Macrocycle(
    val kind: Goal, val start: String, val target: String, val weeks: Int = 12,
    val lifts: List<LiftGoal> = emptyList(), val measures: Map<Site, String> = emptyMap(),
    val checkIn: Boolean = true, val since: String = "", val step: Int = 1
) : Serializable {
    val pace get() = ((target.goalNumber() ?: 0.0) - (start.goalNumber() ?: 0.0)) / weeks
    fun profileForCycle(p: UserProfile) = p.copy(goal = kind, targetWeightKg = target.goalNumber()?.toFloat(),
        paceKgPerWeek = kotlin.math.abs(pace).toFloat())
    val validWeight get(): Boolean {
        val a = start.goalNumber() ?: return false
        val b = target.goalNumber() ?: return false
        return a in 40.0..250.0 && b in 40.0..250.0 && when (kind) {
            Goal.MASS -> b > a
            Goal.CUT -> b < a
            Goal.MAINTAIN -> b == a
        }
    }
    val validMeasures get() = measures.all { (site, s) -> s.isBlank() || s.goalNumber()?.let { it in site.min..site.max } == true }
    val paceWarning: String? get() {
        if (!validWeight) return null
        return when {
            kind == Goal.MASS && pace > MAX_SAFE_MASS_PACE ->
                "Bardzo szybkie tempo przyrostu (+${goalDecimal(pace)} kg/tydz.). Zalecane tempo czystej masy to 0,15–0,5 kg/tydz. — szybszy przyrost zwiększa ryzyko nadmiernej tkanki tłuszczowej."
            kind == Goal.CUT && -pace > MAX_SAFE_CUT_PACE ->
                "Bardzo szybkie tempo redukcji (${goalDecimal(pace)} kg/tydz.). Zalecane tempo redukcji to 0,25–0,75 kg/tydz. — szybszy spadek zwiększa ryzyko utraty siły i masy mięśniowej."
            else -> null
        }
    }

    companion object {
        const val MAX_SAFE_MASS_PACE = 0.5
        const val MAX_SAFE_CUT_PACE = 0.75
        fun template(kind: Goal, base: Float): Macrocycle {
            val start = goalDecimal(base)
            val change = when (kind) { Goal.MASS -> 3.0; Goal.CUT -> -6.0; Goal.MAINTAIN -> 0.0 }
            return Macrocycle(kind, start, goalDecimal((base + change).coerceIn(40.0, 250.0)))
        }
    }
}

internal class MacrocycleStore(private val prefs: SharedPreferences) {
    private fun read(key: String): Macrocycle? {
        val data = prefs.getString(key, null)?.let(::JSONObject) ?: return null
        val list = data.getJSONArray("lifts")
        val sites = data.getJSONObject("measures")
        return Macrocycle(Goal.valueOf(data.getString("kind")), data.getString("start"), data.getString("target"),
            data.getInt("weeks"), List(list.length()) { i ->
                val item = list.getJSONObject(i)
                LiftGoal(item.getString("key"), item.getString("name"), item.getString("kg"), item.getString("reps"), item.getBoolean("max"))
            }, goalSites.associateWith { sites.optString(it.name) }, data.getBoolean("checkIn"), data.optString("since"), data.optInt("step", 1))
    }

    private fun encode(cycle: Macrocycle): String = JSONObject().apply {
        put("kind", cycle.kind.name)
        put("start", cycle.start)
        put("target", cycle.target)
        put("weeks", cycle.weeks)
        put("checkIn", cycle.checkIn)
        put("since", cycle.since)
        put("step", cycle.step)
        put("lifts", JSONArray().apply {
            cycle.lifts.forEach { put(JSONObject().put("key", it.key).put("name", it.historyName)
                .put("kg", it.kg).put("reps", it.reps).put("max", it.max)) }
        })
        put("measures", JSONObject().apply { cycle.measures.forEach { (site, value) -> put(site.name, value) } })
    }.toString()

    private val current = MutableStateFlow(read("active"))
    val active = current.asStateFlow()
    private val saved = MutableStateFlow(read("draft"))
    val draft = saved.asStateFlow()

    fun saveDraft(cycle: Macrocycle) {
        prefs.edit().putString("draft", encode(cycle)).apply()
        saved.value = cycle
        com.bioos.core.log.BioLog.i("Cele: zapisano szkic makrocyklu (${cycle.kind.name}, krok ${cycle.step})")
    }
    fun end() {
        prefs.edit().remove("active").remove("draft").apply()
        current.value = null
        saved.value = null
        com.bioos.core.log.BioLog.i("Cele: zakończono aktywny makrocykl")
    }
    fun activate(cycle: Macrocycle) {
        require(cycle.validWeight && cycle.lifts.size in 1..6 && cycle.lifts.all { it.valid } && cycle.validMeasures)
        val next = cycle.copy(since = cycle.since.ifEmpty { LocalDate.now().toString() }, step = 1)
        prefs.edit().putString("active", encode(next)).remove("draft").apply()
        current.value = next
        saved.value = null
        com.bioos.core.log.BioLog.i("Cele: aktywowano makrocykl (${next.kind.name}, ${next.start}->${next.target} kg, ${next.weeks} tyg.)")
    }
}
