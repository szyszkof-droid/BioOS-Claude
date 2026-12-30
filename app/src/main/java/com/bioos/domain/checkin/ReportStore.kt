package com.bioos.domain.checkin

import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.domain.nutrition.CalorieTargetUpdate
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup
import org.json.JSONArray
import org.json.JSONObject

enum class DecisionStatus { PENDING, ACCEPTED, REJECTED }

/**
 * Decyzja użytkownika o jednej proponowanej zmianie ([note] = wynik wykonania albo powód błędu).
 * [decidedOnDayKey] = dzień akceptacji (od niego liczy się zasada „kcal najwyżej raz na 7 dni”); null w decyzjach zapisanych przed tym polem.
 */
data class ChangeDecision(
    val status: DecisionStatus = DecisionStatus.PENDING,
    val note: String? = null,
    val decidedOnDayKey: String? = null,
    // Pending cross-store operation. Old reports have no receipt.
    val operationId: String? = null,
    val previousOffset: Int? = null,
    val pendingTarget: CalorieTargetUpdate? = null
)

/** Raport zapisany w bazie: jeden na tydzień (klucz = poniedziałek tygodnia). */
data class StoredReport(
    val id: Long,
    val weekKey: String,
    val dayKey: String,
    val createdAtMs: Long,
    val sleepHours: Double?,
    val report: CorrectionReport,
    val decisions: List<ChangeDecision>
) {
    val nextReportDay: String get() = DayKeys.plusDays(WeekKeys.of(dayKey), 7)
    val nextReportHint: String get() = "Zachowano wcześniejsze decyzje. Następny raport od $nextReportDay."

    fun outdatedMessage(reason: String): String = if (anyDecided)
        "$reason Ta propozycja wygasła. $nextReportHint"
    else "$reason Przelicz raport przed przyjęciem zmiany."

    val anyDecided: Boolean get() = decisions.any { it.status != DecisionStatus.PENDING || it.operationId != null }
}

object WeekKeys {
    /** Poniedziałek tygodnia, do którego należy [dayKey] (ISO). */
    fun of(dayKey: String): String {
        val d = DayKeys.parse(dayKey)
        return d.minusDays((d.dayOfWeek.value - 1).toLong()).toString()
    }
}

/** Serializacja raportu i decyzji do JSON (kolumny tekstowe w Room). Czysty Kotlin + org.json. */
object ReportCodec {

    fun encodeReport(r: CorrectionReport): String = JSONObject().apply {
        put("signalsVersion", r.signalsVersion)
        r.intakeWarning?.let { put("intakeWarning", it) }
        r.intakeFingerprint?.let { put("intakeFingerprint", it) }
        r.proteinWindowEnd?.let { put("proteinWindowEnd", it) }
        r.estimatedProteinDays?.let { put("estimatedProteinDays", JSONArray(it)) }
        r.proteinWindow?.let { window ->
            put("proteinWindow", JSONArray().apply { window.forEach { put(it ?: JSONObject.NULL) } })
        }
        r.offsetAtGeneration?.let { put("manualOffset", it.manualKcal ?: JSONObject.NULL) }
        put("goal", r.goal.name)
        put("kind", r.verdictKind.name)
        put("verdict", r.verdict)
        put("changes", JSONArray().also { arr -> r.changes.forEach { arr.put(encodeChange(it)) } })
        put("deferred", JSONArray().also { arr -> r.deferred.forEach { arr.put(JSONObject().put("text", it.text).put("reason", it.reason)) } })
        put("unchanged", JSONArray(r.unchanged))
        put("advice", JSONArray(r.advice))
        put("trends", JSONArray(r.trends))
        put("matched", JSONArray(r.matchedRules))
    }.toString()

    fun decodeReport(json: String): CorrectionReport {
        val o = JSONObject(json)
        fun strings(key: String) = o.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
        return CorrectionReport(
            signalsVersion = o.optInt("signalsVersion", 0),
            intakeWarning = o.optString("intakeWarning").takeIf { it.isNotBlank() },
            intakeFingerprint = o.optString("intakeFingerprint").takeIf { it.isNotBlank() },
            proteinWindowEnd = o.optString("proteinWindowEnd").takeIf { it.isNotBlank() },
            estimatedProteinDays = if (o.has("estimatedProteinDays")) strings("estimatedProteinDays") else null,
            proteinWindow = o.optJSONArray("proteinWindow")?.let { arr ->
                (0 until arr.length()).map { if (arr.isNull(it)) null else arr.getInt(it) }
            },
            offsetAtGeneration = if (o.has("manualOffset"))
                OffsetSnapshot(if (o.isNull("manualOffset")) null else o.getInt("manualOffset")) else null,
            goal = Goal.valueOf(o.getString("goal")),
            verdictKind = VerdictKind.valueOf(o.getString("kind")),
            verdict = o.getString("verdict"),
            changes = o.getJSONArray("changes").let { a -> (0 until a.length()).map { decodeChange(a.getJSONObject(it)) } },
            deferred = o.getJSONArray("deferred").let { a -> (0 until a.length()).map { Deferred(a.getJSONObject(it).getString("text"), a.getJSONObject(it).getString("reason")) } },
            unchanged = strings("unchanged"),
            advice = strings("advice"),
            trends = strings("trends"),
            matchedRules = o.getJSONArray("matched").let { a -> (0 until a.length()).map { a.getInt(it) } }
        )
    }

    private fun encodeChange(c: Change): JSONObject = JSONObject().apply {
        put("rule", c.rule); put("text", c.text)
        when (c) {
            is Change.KcalOffset -> { put("type", "kcal"); put("newOffset", c.newOffsetKcal); put("delta", c.deltaKcal) }
            is Change.Volume -> { put("type", "volume"); put("group", c.group.name); put("extra", c.extraSets); put("moveFirst", c.moveFirst); put("lagging", c.lagging) }
            is Change.Deload -> put("type", "deload")
            is Change.StepsAdvice -> { put("type", "steps"); put("extraSteps", c.extraSteps) }
        }
    }

    private fun decodeChange(o: JSONObject): Change {
        val rule = o.getInt("rule"); val text = o.getString("text")
        return when (val type = o.getString("type")) {
            "kcal" -> Change.KcalOffset(rule, o.getInt("newOffset"), o.getInt("delta"), text)
            "volume" -> Change.Volume(rule, MuscleGroup.valueOf(o.getString("group")), o.getInt("extra"), o.getBoolean("moveFirst"), text, o.optBoolean("lagging", false))
            "deload" -> Change.Deload(rule, text)
            "steps" -> Change.StepsAdvice(rule, o.getInt("extraSteps"), text)
            else -> throw IllegalArgumentException("Nieznany typ zmiany w raporcie: $type")
        }
    }

    private fun encodeTarget(state: CalorieTargetState) = JSONObject()
        .put("kcal", state.targetKcal).put("day", state.changedOnDayKey)
        .put("goal", state.goal.name).put("previous", state.previousKcal)

    private fun decodeTarget(obj: JSONObject) = CalorieTargetState(
        obj.getInt("kcal"), obj.getString("day"), Goal.valueOf(obj.getString("goal")), obj.getInt("previous")
    )

    fun encodeDecisions(list: List<ChangeDecision>): String = JSONArray().also { arr ->
        list.forEach { d ->
            arr.put(JSONObject().put("status", d.status.name).put("note", d.note ?: JSONObject.NULL).also { o ->
                d.operationId?.let { o.put("operationId", it) }
                d.previousOffset?.let { o.put("previousOffset", it) }
                d.pendingTarget?.let { plan ->
                    plan.before?.let { o.put("previousTarget", encodeTarget(it)) }
                    o.put("pendingTarget", encodeTarget(plan.after))
                }
                d.decidedOnDayKey?.let { o.put("decidedOnDayKey", it) } // pole opcjonalne: brak = decyzja sprzed jego wprowadzenia
            })
        }
    }.toString()

    fun decodeDecisions(json: String): List<ChangeDecision> = JSONArray(json).let { a ->
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            ChangeDecision(
                DecisionStatus.valueOf(o.getString("status")),
                if (o.isNull("note")) null else o.getString("note"),
                if (!o.has("decidedOnDayKey") || o.isNull("decidedOnDayKey")) null else o.getString("decidedOnDayKey"),
                if (o.isNull("operationId")) null else o.getString("operationId"),
                if (o.isNull("previousOffset")) null else o.getInt("previousOffset"),
                o.optJSONObject("pendingTarget")?.let { next ->
                    CalorieTargetUpdate(o.optJSONObject("previousTarget")?.let(::decodeTarget), decodeTarget(next))
                }
            )
        }
    }
}
