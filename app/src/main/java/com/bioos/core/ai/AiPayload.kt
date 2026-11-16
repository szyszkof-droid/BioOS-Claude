package com.bioos.core.ai

import com.bioos.core.bus.SensorStatus
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Zbiera dane wysyłane do dostawcy AI (JSON do podglądu i zatwierdzenia przez użytkownika). */
object AiPayloadBuilder {
    /** [dailyTargetKcal] pochodzi z [com.bioos.domain.nutrition.DailyTargets.forToday] — ten sam cel, który widać na ekranie Dieta. */
    suspend fun buildSanitizedJson(
        dao: BioDao, config: UserProfileConfig, profile: UserProfile, dailyTargetKcal: Int, stepsToday: Int, rhythmJumps: Int,
        measurements: List<BodyMeasurement> = emptyList(), weights: List<WeightEntry> = emptyList(),
        morning: List<com.bioos.domain.readiness.MorningRecord> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        try {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val recentSessions = runCatching { dao.getRecentSessions(limit = 5) }.getOrDefault(emptyList())
            val todayMeals = runCatching { dao.getNutritionForDay(todayKey) }.getOrDefault(emptyList())

            val root = JSONObject()
            root.put("profile", JSONObject().apply {
                put("heightCm", profile.heightCm); put("ageYears", profile.ageYears)
                put("currentWeightKg", profile.weightKg.toDouble())
                profile.targetWeightKg?.let { put("targetWeightKg", it.toDouble()) }
                put("goal", profile.goal.name)
                put("restingBpm", config.restingBpm)
                // norma HRV tylko z porannych pomiarów (średnia 7 dni, min. 3 dni) — to samo źródło co ekran Dziś i Check-in
                com.bioos.domain.readiness.ReadinessMath.baseline(morning, todayKey)?.let { put("baselineRmssdMs", (it.meanMs * 10).roundToInt() / 10.0) }
                put("zone2TargetBpm", "${config.zone2MinBpm}-${config.zone2MaxBpm}")
                put("stepsToday", stepsToday); put("rhythmJumpsDetectedToday", rhythmJumps)
                put("dailyTargetKcal", dailyTargetKcal)
            })

            // Pomiary obwodów (średnie z 2 odczytów) i seria wagi — jedyne źródła: body_measurements i weight_log.
            val bodyArr = JSONArray()
            measurements.takeLast(5).forEach { m ->
                bodyArr.put(JSONObject().apply {
                    put("date", m.dayKey)
                    Site.entries.forEach { s -> m.avg(s)?.let { put("${s.name.lowercase()}Cm", (it * 10).roundToInt() / 10.0) } }
                })
            }
            root.put("bodyMeasurements", bodyArr)
            val weightArr = JSONArray()
            weights.takeLast(7).forEach { w -> weightArr.put(JSONObject().apply { put("date", w.dayKey); put("weightKg", w.weightKg.toDouble()) }) }
            root.put("recentWeights", weightArr)
            val morningArr = JSONArray()
            morning.takeLast(7).forEach { m ->
                morningArr.put(JSONObject().apply {
                    put("date", m.dayKey)
                    m.rmssdMs?.let { put("rmssdMs", (it * 10).roundToInt() / 10.0) }
                    m.restingBpm?.let { put("restingBpm", it) }
                    m.sleepHours?.let { put("sleepHours", it) }
                    m.readiness?.let { put("readiness1to10", it) }
                })
            }
            root.put("morningReadiness", morningArr)

            root.put("nutritionToday", JSONObject().apply {
                put("eatenKcal", todayMeals.sumOf { it.calories }); put("eatenProteinG", todayMeals.sumOf { it.proteinG })
                put("eatenCarbsG", todayMeals.sumOf { it.carbsG }); put("eatenFatG", todayMeals.sumOf { it.fatG })
                put("eatenPotassiumMg", todayMeals.sumOf { it.potassiumMg }); put("eatenMagnesiumMg", todayMeals.sumOf { it.magnesiumMg })
                put("eatenZincMg", (todayMeals.sumOf { it.zincMg.toDouble() } * 10.0).roundToInt() / 10.0)
                put("eatenSeleniumMcg", todayMeals.sumOf { it.seleniumMcg })
            })

            val sessionsArray = JSONArray()
            for (ses in recentSessions) {
                val sObj = JSONObject().apply {
                    put("sessionId", ses.id); put("type", ses.type.name); put("startedAt", dateFmt.format(Date(ses.startedAtMs)))
                }
                when (ses.type) {
                    SessionType.STRENGTH -> {
                        val setsArr = JSONArray()
                        runCatching { dao.getSetsForSession(ses.id) }.getOrDefault(emptyList()).forEach { st ->
                            setsArr.put(JSONObject().apply {
                                put("exercise", st.exerciseName); put("weightKg", st.weightKg.toDouble()); put("reps", st.reps)
                                put("rir", st.rir); put("restSec", st.restSecondsBeforeSet); put("peakBpm", st.peakBpm ?: JSONObject.NULL)
                                put("hrr60DropBpm", st.hrr60DropBpm ?: JSONObject.NULL)
                            })
                        }
                        sObj.put("sets", setsArr)
                    }
                    SessionType.CARDIO_GPS -> {
                        val bpms = runCatching { dao.getTelemetryForSession(ses.id) }.getOrDefault(emptyList()).mapNotNull { it.bpm }
                        sObj.put("distanceKm", ((ses.totalDistanceMeters / 10.0).roundToInt()) / 100.0)
                        sObj.put("avgBpm", if (bpms.isNotEmpty()) bpms.average().toInt() else JSONObject.NULL)
                    }
                    SessionType.EVALUATION -> {
                        val pts = runCatching { dao.getTelemetryForSession(ses.id) }.getOrDefault(emptyList())
                        val bpms = pts.mapNotNull { it.bpm }
                        sObj.put("lowestBpm", bpms.minOrNull() ?: JSONObject.NULL)
                        sObj.put("hrSignalGaps", pts.count { it.hrStatus != SensorStatus.LIVE.name })
                    }
                }
                sessionsArray.put(sObj)
            }
            root.put("recentSessions", sessionsArray)
            root.toString(2)
        } catch (t: Throwable) {
            JSONObject().put("error_type", t.javaClass.simpleName).put("error_detail", t.message ?: "unknown").toString(2)
        }
    }
}
