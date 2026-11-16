package com.bioos.core.ai

import android.graphics.Bitmap
import android.util.Base64
import com.bioos.core.bus.SensorStatus
import com.bioos.core.config.AiProvider
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.db.SessionType
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class GeneratedDayMeal(
    val slot: String,
    val title: String,
    val ingredients: String,
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val potassiumMg: Int,
    val magnesiumMg: Int,
    val zincMg: Float,
    val seleniumMcg: Int
)

data class GeneratedFullDayMenu(
    val isVegetarian: Boolean,
    val meals: List<GeneratedDayMeal>,
    val shoppingList: String
)

data class KitchenExtractionResult(
    val suggestedDishName: String,
    val cleanedIngredients: String,
    val totalWeightGrams: Int,
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val fiberG: Int,
    val potassiumMg: Int,
    val magnesiumMg: Int,
    val sodiumMg: Int,
    val zincMg: Float,
    val seleniumMcg: Int,
    val vitaminDIu: Int,
    val omega3Mg: Int
)

data class KitchenTurnOutcome(
    val spokenReply: String,
    val updatedPotIngredients: List<String>,
    val updatedRecipeSteps: List<String>,
    val updatedStepIndex: Int
)

private data class FoodPer100g(
    val keywords: List<String>, val defaultGrams: Double,
    val kcal: Int, val prot: Int, val fat: Int, val carbs: Int, val fiber: Int,
    val potMg: Int, val magMg: Int, val sodMg: Int, val zincMg: Float, val selMcg: Int, val vitDIu: Int, val omega3Mg: Int
)

object AiPayloadBuilder {
    private val polishFoodCatalog = listOf(
        FoodPer100g(listOf("piwo", "piwa", "browar", "lager", "ipa", "porter", "bock", "super bock", "lech", "żywiec", "zywiec", "tyskie", "perła", "perla", "heineken", "carlsberg"), 500.0, 44, 1, 0, 4, 0, 40, 8, 4, 0.1f, 1, 0, 0),
        FoodPer100g(listOf("wino", "wina"), 150.0, 83, 0, 0, 3, 0, 110, 10, 5, 0.1f, 0, 0, 0),
        FoodPer100g(listOf("wódk", "wodk", "whisky", "rum", "gin"), 50.0, 231, 0, 0, 0, 0, 1, 0, 1, 0f, 0, 0, 0),
        FoodPer100g(listOf("cola", "pepsi", "napój", "napoj", "sok", "energetyk"), 250.0, 42, 0, 0, 10, 0, 10, 2, 10, 0f, 0, 0, 0),
        FoodPer100g(listOf("miód", "miod", "miodu", "dżem", "dzem", "syrop"), 25.0, 304, 0, 0, 82, 0, 52, 2, 4, 0.2f, 1, 0, 0),
        FoodPer100g(listOf("mąk", "mak", "mąka", "mąki", "maki"), 40.0, 345, 11, 2, 71, 4, 140, 35, 2, 1.0f, 15, 0, 0),
        FoodPer100g(listOf("frytk", "frytek", "frytki"), 150.0, 290, 3, 14, 36, 3, 580, 33, 210, 0.5f, 1, 0, 0),
        FoodPer100g(listOf("ziemniak", "kartof", "pyry"), 250.0, 77, 2, 0, 17, 2, 420, 23, 10, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("batat"), 200.0, 86, 2, 0, 20, 3, 337, 25, 55, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("lody", "lodów", "lodow", "gałk", "galk"), 100.0, 207, 4, 11, 24, 1, 190, 14, 80, 0.6f, 3, 10, 0),
        FoodPer100g(listOf("jaj"), 55.0, 143, 13, 10, 1, 0, 138, 12, 142, 1.3f, 30, 82, 75),
        FoodPer100g(listOf("tofu", "soj", "soczewic", "ciecierzyc", "hummus", "fasol"), 180.0, 125, 12, 6, 6, 4, 320, 55, 20, 1.5f, 12, 0, 0),
        FoodPer100g(listOf("skyr"), 150.0, 64, 12, 0, 4, 0, 150, 12, 45, 0.6f, 3, 0, 0),
        FoodPer100g(listOf("twaróg", "twarog", "biały ser", "bialy ser", "serka biał", "serka bial"), 150.0, 98, 18, 2, 3, 0, 140, 15, 45, 0.9f, 6, 5, 0),
        FoodPer100g(listOf("wiejski"), 200.0, 97, 11, 5, 2, 0, 105, 10, 330, 0.6f, 8, 5, 0),
        FoodPer100g(listOf("ser żółty", "ser zolty", "gouda", "edam", "cheddar", "mozzarell", "halloumi"), 40.0, 330, 25, 25, 1, 0, 85, 28, 650, 3.2f, 15, 20, 0),
        FoodPer100g(listOf("wpc", "odżywk", "odzywk", "izolat", "białko", "bialko", "shake"), 30.0, 385, 78, 6, 6, 0, 450, 65, 180, 1.5f, 15, 0, 0),
        FoodPer100g(listOf("kurczak", "indy", "pierś", "piers", "filet z kur"), 180.0, 110, 22, 2, 0, 0, 310, 32, 65, 1.0f, 22, 0, 25),
        FoodPer100g(listOf("woł", "wolow", "stek", "tatar"), 180.0, 185, 22, 11, 0, 0, 340, 24, 70, 4.8f, 20, 10, 40),
        FoodPer100g(listOf("schab", "wieprz", "szynk", "polędwic", "poledwic"), 150.0, 145, 21, 7, 0, 0, 350, 24, 450, 2.2f, 25, 10, 15),
        FoodPer100g(listOf("kiełbas", "kielbas", "kabanos", "parówk", "parowk", "boczek"), 100.0, 285, 15, 24, 1, 0, 240, 16, 950, 2.0f, 18, 15, 0),
        FoodPer100g(listOf("łosoś", "losos", "makrel", "śledź", "sledz"), 130.0, 208, 20, 13, 0, 0, 360, 30, 90, 0.8f, 36, 520, 1800),
        FoodPer100g(listOf("tuńczyk", "tunczyk", "dorsz", "ryb", "mintaj"), 130.0, 110, 24, 1, 0, 0, 300, 32, 320, 0.9f, 65, 80, 250),
        FoodPer100g(listOf("płatki", "platki", "owsian", "musli", "granola"), 70.0, 370, 13, 7, 62, 10, 380, 135, 10, 3.2f, 26, 0, 0),
        FoodPer100g(listOf("ryż", "ryz", "kasz", "makaron", "kuskus", "pęczak"), 100.0, 350, 9, 2, 74, 4, 180, 65, 10, 1.6f, 12, 0, 0),
        FoodPer100g(listOf("chleb", "kromk", "bułk", "bulk", "kajzerk", "graham", "tost", "bagietk", "tortill"), 70.0, 250, 8, 2, 49, 6, 210, 52, 450, 1.6f, 15, 0, 0),
        FoodPer100g(listOf("banan"), 120.0, 89, 1, 0, 23, 3, 358, 27, 1, 0.2f, 1, 0, 0),
        FoodPer100g(listOf("jabłk", "jablk", "gruszk", "pomarańcz", "mandaryn", "owoc", "truskawk", "borówk", "jagod", "malin"), 150.0, 52, 1, 0, 13, 3, 140, 10, 2, 0.1f, 0, 0, 0),
        FoodPer100g(listOf("awokado"), 100.0, 160, 2, 15, 8, 7, 485, 29, 7, 0.6f, 0, 0, 110),
        FoodPer100g(listOf("pestk", "dyni", "słonecznik", "slonecznik"), 25.0, 560, 29, 46, 12, 6, 800, 550, 15, 7.8f, 9, 0, 100),
        FoodPer100g(listOf("brazylij"), 15.0, 656, 14, 66, 12, 8, 659, 376, 3, 4.1f, 1900, 0, 20),
        FoodPer100g(listOf("orzech", "migdał", "migdal", "nerkowc", "masło orzech", "maslo orzech"), 30.0, 600, 20, 52, 16, 8, 650, 240, 10, 3.1f, 8, 0, 500),
        FoodPer100g(listOf("oliw", "olej"), 10.0, 884, 0, 100, 0, 0, 1, 0, 2, 0f, 0, 0, 700),
        FoodPer100g(listOf("masł", "maslo", "masle"), 12.0, 717, 1, 81, 1, 0, 24, 2, 11, 0.1f, 1, 60, 300),
        FoodPer100g(listOf("kakao", "czekolad"), 20.0, 520, 12, 32, 42, 12, 1100, 320, 20, 4.5f, 10, 0, 0),
        FoodPer100g(listOf("mleko", "kefir", "maślank", "maslank", "jogurt"), 200.0, 52, 3, 2, 5, 0, 150, 12, 45, 0.4f, 3, 5, 0),
        FoodPer100g(listOf("pomidor", "ogórek", "ogorek", "papryk", "broku", "szpinak", "warzyw", "sałat", "salat", "kapust", "kalafior"), 180.0, 26, 2, 0, 5, 2, 260, 18, 15, 0.3f, 1, 0, 0),
        FoodPer100g(listOf("pizz", "kebab", "burger", "zapiekank", "tacos"), 320.0, 255, 11, 11, 28, 2, 220, 28, 620, 1.6f, 14, 5, 0),
        FoodPer100g(listOf("pierog", "naleśnik", "nalesnik", "kopytk", "kluski"), 250.0, 210, 7, 6, 32, 2, 160, 22, 380, 0.9f, 10, 5, 0),
        FoodPer100g(listOf("kotlet", "schabowy", "mielony"), 150.0, 240, 18, 15, 9, 1, 310, 24, 420, 2.1f, 20, 10, 0),
        FoodPer100g(listOf("zup", "rosół", "rosol", "pomidorow", "żurek", "zurek", "barszcz"), 350.0, 55, 3, 2, 6, 1, 140, 12, 350, 0.4f, 4, 0, 0)
    )

    fun createPortionLogFromSavedDish(dayKey: String, dish: SavedDishEntity, eatenGrams: Int): NutritionLogEntity {
        val safeTotal = dish.totalWeightGrams.coerceAtLeast(1)
        val ratio = (eatenGrams.toDouble() / safeTotal.toDouble()).coerceIn(0.01, 10.0)
        return NutritionLogEntity(
            dayKey = dayKey,
            timestampMs = System.currentTimeMillis(),
            mealDescription = "${dish.dishName} (porcja ${eatenGrams}g z ${safeTotal}g)",
            calories = (dish.totalCalories * ratio).roundToInt(),
            proteinG = (dish.totalProteinG * ratio).roundToInt(),
            fatG = (dish.totalFatG * ratio).roundToInt(),
            carbsG = (dish.totalCarbsG * ratio).roundToInt(),
            fiberG = (dish.totalFiberG * ratio).roundToInt(),
            potassiumMg = (dish.totalPotassiumMg * ratio).roundToInt(),
            magnesiumMg = (dish.totalMagnesiumMg * ratio).roundToInt(),
            sodiumMg = (300 * ratio).roundToInt(),
            zincMg = (dish.totalZincMg * ratio).toFloat(),
            seleniumMcg = (dish.totalSeleniumMcg * ratio).roundToInt(),
            vitaminDIu = 0,
            omega3Mg = 0,
            needsAiSync = false
        )
    }

    fun splitRecipeTextIntoStepsOffline(rawRecipe: String): List<String> {
        val lines = rawRecipe.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bulletLines = lines.filter { it.startsWith("•") || it.startsWith("-") || it.startsWith("*") || Regex("^\\d+\\s*(g|gr|ml|szklank|łyż|szt|jaj)").containsMatchIn(it.lowercase()) }
        val numberedSteps = lines.filter { Regex("^\\d+\\.").containsMatchIn(it) || it.lowercase().startsWith("krok") }

        val result = mutableListOf<String>()
        if (bulletLines.isNotEmpty()) {
            val allIng = bulletLines.joinToString(", ") { it.trimStart('•', '-', '*', ' ') }
            result.add("Przygotuj wszystkie składniki: $allIng.")
        }
        if (numberedSteps.isNotEmpty()) {
            numberedSteps.forEach { st ->
                result.add(st.replace(Regex("^\\d+\\.\\s*"), ""))
            }
        } else {
            lines.filter { it !in bulletLines && !it.lowercase().startsWith("składniki") && !it.lowercase().startsWith("przygotowanie") && !it.lowercase().startsWith("oto ") }
                .forEach { result.add(it) }
        }
        return result.ifEmpty { listOf(rawRecipe.trim()) }
    }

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

    fun parseMealOfflineFallback(dayKey: String, text: String): NutritionLogEntity {
        val (entry, _) = parseMealAndWeightOffline(dayKey, text)
        return entry
    }

    fun parseMealAndWeightOffline(dayKey: String, text: String): Pair<NutritionLogEntity, Int> {
        val segments = text.lowercase(Locale("pl", "PL"))
            .split(Regex("[,;\\n+]+|\\s+oraz\\s+|\\s+i\\s+"))
            .map { it.trim() }.filter { it.isNotEmpty() }

        var kcal = 0; var p = 0; var f = 0; var c = 0; var fib = 0
        var pot = 0; var mag = 0; var sod = 0; var zn = 0f; var se = 0; var vitD = 0; var om3 = 0
        var totalEstimatedGrams = 0

        val gramsRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:g|gr|gram|gramow|gramów|ml)\\b")
        val kgRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:kg|l)\\b")
        val countRegex = Regex("^(\\d+(?:[.,]\\d+)?)|\\b(\\d+(?:[.,]\\d+)?)\\s*(?:szt|kromk|jaj|banan|bułk|bulk|łyżecz|lyzecz|łyżk|lyzk|kost|gałk|galk|miark|opak)")

        val seenSegments = mutableSetOf<String>()
        for (seg in segments) {
            if (listOf("poczekaj", "odpowiem", "gotuję", "gotuje", "za chwilę", "za chwile", "zaraz").any { it in seg } &&
                polishFoodCatalog.none { food -> food.keywords.any { kw -> kw in seg } }) {
                continue
            }

            val matchedFood = polishFoodCatalog.firstOrNull { food -> food.keywords.any { kw -> kw in seg } }
            val explicitGrams: Double? = gramsRegex.find(seg)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
                ?: kgRegex.find(seg)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()?.let { it * 1000.0 }
            val explicitCount: Double? = if (explicitGrams == null) {
                val m = countRegex.find(seg)
                val rawNum = m?.groupValues?.get(1)?.ifEmpty { m.groupValues.getOrNull(2).orEmpty() }
                rawNum?.replace(",", ".")?.toDoubleOrNull()
            } else null

            val customUnitGrams: Double? = when {
                "łyżecz" in seg || "lyzecz" in seg -> 10.0
                "łyżk" in seg || "lyzk" in seg -> 18.0
                "kostk" in seg -> 12.0
                "kromk" in seg -> 35.0
                "gałk" in seg || "galk" in seg -> 50.0
                else -> null
            }

            if (matchedFood != null) {
                val totalGrams = when {
                    explicitGrams != null -> explicitGrams
                    customUnitGrams != null -> (explicitCount ?: 1.0) * customUnitGrams
                    explicitCount != null -> explicitCount * matchedFood.defaultGrams
                    else -> matchedFood.defaultGrams
                }
                val dedupKey = "${matchedFood.keywords.first()}_${totalGrams.roundToInt()}"
                if (!seenSegments.add(dedupKey)) continue

                totalEstimatedGrams += totalGrams.roundToInt()
                val ratio = (totalGrams / 100.0).coerceIn(0.02, 30.0)
                kcal += (matchedFood.kcal * ratio).roundToInt(); p += (matchedFood.prot * ratio).roundToInt()
                f += (matchedFood.fat * ratio).roundToInt(); c += (matchedFood.carbs * ratio).roundToInt()
                fib += (matchedFood.fiber * ratio).roundToInt(); pot += (matchedFood.potMg * ratio).roundToInt()
                mag += (matchedFood.magMg * ratio).roundToInt(); sod += (matchedFood.sodMg * ratio).roundToInt()
                zn += (matchedFood.zincMg * ratio).toFloat(); se += (matchedFood.selMcg * ratio).roundToInt()
                vitD += (matchedFood.vitDIu * ratio).roundToInt(); om3 += (matchedFood.omega3Mg * ratio).roundToInt()
            } else {
                val fallbackGrams = explicitGrams ?: ((explicitCount ?: 1.0) * (customUnitGrams ?: 120.0))
                totalEstimatedGrams += fallbackGrams.roundToInt()
                val ratio = (fallbackGrams / 100.0).coerceIn(0.05, 15.0)
                kcal += (180 * ratio).roundToInt(); p += (10 * ratio).roundToInt()
                f += (7 * ratio).roundToInt(); c += (19 * ratio).roundToInt()
                fib += (2 * ratio).roundToInt(); pot += (220 * ratio).roundToInt()
                mag += (25 * ratio).roundToInt(); sod += (150 * ratio).roundToInt()
                zn += (1.0 * ratio).toFloat(); se += (8 * ratio).roundToInt()
            }
        }

        val entry = NutritionLogEntity(
            dayKey = dayKey, timestampMs = System.currentTimeMillis(), mealDescription = text.trim(),
            calories = kcal, proteinG = p, fatG = f, carbsG = c, fiberG = fib,
            potassiumMg = pot, magnesiumMg = mag, sodiumMg = sod, zincMg = zn,
            seleniumMcg = se, vitaminDIu = vitD, omega3Mg = om3, needsAiSync = true
        )
        return entry to totalEstimatedGrams.coerceAtLeast(100)
    }

    fun suggestPolishStoreMealOffline(
        remKcal: Int, remProt: Int, remCarbs: Int, remPotMg: Int, remMagMg: Int, remZincMg: Float, remSeleniumMcg: Int
    ): String {
        return when {
            remZincMg >= 5f || remProt >= 35 ->
                "OPCJA 1 (Obiad wytrawny — Cynk, Selen, Potas i Bialko):\n" +
                    "• 180g chudej wolowiny lub piersi z indyka/kurczaka (usmazone na 5g oliwy)\n" +
                    "• 250g pieczonych lub gotowanych ziemniakow + 150g brokulow / ogorka kiszonego\n" +
                    "-> ~540 kcal | 44g B | 48g W | 14g T | ~1450mg Potasu | ~6.5mg Cynku | ~35ug Selenu.\n\n" +
                    "OPCJA 2 (Posilek na slodko — Magnez, Bialko i Selen):\n" +
                    "• 150g skyru naturalnego + 100g twarogu + 70g platkow owsianych\n" +
                    "• 1 banan + 20g pestek dyni + 2 orzechy brazylijskie + lyzeczka kakao\n" +
                    "-> ~640 kcal | 44g B | 78g W | 16g T | ~1150mg Potasu | ~260mg Magnezu | ~65ug Selenu."
            else ->
                "OPCJA 1 (Szybka kolacja — Jajka i Pieczywo Zytnie):\n" +
                    "• Jajecznica z 3 jajek na masle ze szczypiorkiem + 2 kromki chleba zytniego razowego + 200g pomidorow\n" +
                    "-> ~460 kcal | 26g B | 38g W | 21g T | ~680mg Potasu | ~3.2mg Cynku | ~55ug Selenu.\n\n" +
                    "OPCJA 2 (Szybki serek wiejski z dodatkami):\n" +
                    "• 200g serka wiejskiego + 1 kromka chleba zytniego + 20g pestek dyni + pomidor\n" +
                    "-> ~410 kcal | 30g B | 24g W | 20g T | ~550mg Potasu | ~160mg Magnezu | ~3.5mg Cynku."
        }
    }

    fun buildOfflineFullDayMenu(targetKcal: Int, isVegetarian: Boolean): GeneratedFullDayMenu {
        val scale = (targetKcal / 2650.0).coerceIn(0.75, 1.45)
        fun sc(v: Int) = (v * scale).roundToInt()

        return if (!isVegetarian) {
            GeneratedFullDayMenu(
                isVegetarian = false,
                meals = listOf(
                    GeneratedDayMeal("Sniadanie", "Jajecznica krolewska na masle z chlebem zytnim i pomidorami", "4 jajka, 10g masla, 2 kromki chleba zytniego (70g), 200g pomidorow malinowych", sc(580), sc(31), sc(28), sc(42), sc(750), sc(65), 4.2f, 65),
                    GeneratedDayMeal("Obiad", "Piers z kurczaka z pieczonymi ziemniakami i brokulami", "200g piersi z kurczaka, 350g ziemniakow, 150g brokulow, 10g oliwy z oliwek", sc(720), sc(54), sc(15), sc(85), sc(2100), sc(145), 3.2f, 45),
                    GeneratedDayMeal("Posilek potreningowy", "Owsianka bialkowa ze skyrem, bananem i pestkami dyni", "80g platkow owsianych, 150g skyru naturalnego, 1 banan (120g), 25g pestek dyni, 10g kakao", sc(740), sc(42), sc(18), sc(98), sc(1150), sc(290), 5.2f, 25),
                    GeneratedDayMeal("Kolacja", "Twarog poltlusty z wedzonym lososiem i pieczywem zytnim", "150g twarogu, 100g lososia wedzonego, 2 kromki chleba zytniego, ogorek kiszony", sc(610), sc(51), sc(18), sc(52), sc(720), sc(85), 3.1f, 45)
                ),
                shoppingList = "4 jajka, 200g piersi z kurczaka, 100g lososia, 150g skyru, 150g twarogu, 350g ziemniakow, 80g platkow owsianych, bochenek chleba zytniego, banan, pomidory, brokul, 25g pestek dyni."
            )
        } else {
            GeneratedFullDayMenu(
                isVegetarian = true,
                meals = listOf(
                    GeneratedDayMeal("Sniadanie (Wege)", "Owsianka mocy ze skyrem, orzechami brazylijskimi i bananem", "80g platkow owsianych, 150g skyru, 1 banan, 25g pestek dyni, 2 orzechy brazylijskie, 10g kakao", sc(760), sc(40), sc(24), sc(95), sc(1200), sc(310), 5.5f, 80),
                    GeneratedDayMeal("Obiad (Wege)", "Makaron pelnoziarnisty z tofu, ciecierzyca i sosem pomidorowym", "100g makaronu pelnoziarnistego, 180g wedzonego tofu, 100g ciecierzycy, 200g passaty pomidorowej, 10g oliwy", sc(780), sc(44), sc(21), sc(98), sc(1100), sc(165), 4.2f, 25),
                    GeneratedDayMeal("Podwieczorek (Wege)", "Twarog ze szczypiorkiem, awokado i pieczywem zytnim", "200g chudego twarogu, pol awokado (70g), 2 kromki chleba zytniego (70g), pomidor", sc(560), sc(45), sc(14), sc(58), sc(920), sc(95), 3.4f, 20),
                    GeneratedDayMeal("Kolacja (Wege)", "Omlet z 3 jajek z mozzarella, szpinakiem i ziemniakami", "3 jajka, 40g sera mozzarella, 100g szpinaku, 200g gotowanych ziemniakow", sc(550), sc(34), sc(23), sc(46), sc(1150), sc(85), 3.8f, 55)
                ),
                shoppingList = "3 jajka, 180g tofu wedzonego, 100g ciecierzycy, 150g skyru, 200g twarogu, 40g mozzarelli, 100g makaronu, 80g platkow owsianych, 200g ziemniakow, chleb zytni, awokado, banan, szpinak, passata, pestki dyni, 2 orzechy brazylijskie."
            )
        }
    }
}

/** Cel dnia przekazywany do promptu czatu — liczby wylicza kod (DailyTargets), nie model. */
data class ChatGoalContext(val goalLabel: String, val targetKcal: Int, val targetProteinG: Int)

class AiBridge {
    /**
     * Prowadzi rozmowe w TYM SAMYM watku czatu (pamieta wszystkie wczesniejsze wiadomosci nawet po godzinach przerwy!).
     */
    suspend fun continuePersistentVoiceChat(
        chatHistory: List<com.bioos.sensors.PersistentChatMessage>,
        newUserMessage: String,
        goal: ChatGoalContext,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): String = withContext(Dispatchers.IO) {
        val sys = "Jestes osobistym, glosowym asystentem dietetyczno-treningowym w aplikacji BIOGem PRO. " +
            "Kontynuujesz TEN SAM watek rozmowy z uzytkownikiem w ciagu dnia. " +
            "Cel uzytkownika (${goal.goalLabel}): ${goal.targetKcal} kcal, ${goal.targetProteinG}g bialka. Liczby sa z aplikacji — nie licz kalorii ani makro samodzielnie. " +
            "Odpowiadaj konkretnie, naturalnie i zwiezle po polsku (1-3 zdania, poniewaz Twoja odpowiedz jest czytana na glos przez syntezator mowy). " +
            "Pamietaj wszystkie produkty i posilki, o ktorych uzytkownik wspominal we wczesniejszych wiadomosciach tego czatu."

        val historyText = chatHistory.takeLast(16).joinToString("\n") { msg ->
            val who = if (msg.role == "user") "Użytkownik" else "Asystent"
            "$who: ${msg.content}"
        }
        val fullPrompt = if (historyText.isNotBlank()) {
            "DOTYCHCZASOWA HISTORIA TEGO SAMEGO CZATU:\n$historyText\n\nNOWA WYPOWIEDZ UZYTKOWNIKA:\n$newUserMessage"
        } else {
            newUserMessage
        }

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, fullPrompt, forceJson = false)
        return@withContext res.getOrElse { "Przepraszam, wystąpił chwilowy błąd połączenia z AI." }
    }

    /**
     * Wyciaga z calego watku czatu WSZYSTKIE posilki i przekaski, o ktorych uzytkownik mowil w ciagu dnia,
     * i zwraca liste gotowych wpisow NutritionLogEntity do hurtowego zapisania w dzienniku!
     */
    suspend fun extractAllDayMealsFromChatHistory(
        dayKey: String,
        chatHistory: List<com.bioos.sensors.PersistentChatMessage>,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): List<NutritionLogEntity> = withContext(Dispatchers.IO) {
        val userTranscript = chatHistory.filter { it.role == "user" }.joinToString("\n") { it.content }
        if (userTranscript.isBlank()) return@withContext emptyList()

        val sys = "$kitchenFilterRule\n" +
            "Przeanalizuj cala historie dzisiejszego czatu uzytkownika i wyciagnij WSZYSTKIE posilki, dania, przekaski i napoje, ktore uzytkownik zjadl lub przygotowal w ciagu calego dnia. " +
            "Rozdziel je na logiczne osobne posilki (np. Sniadanie, Obiad, Przekaska, Kolacja) w tablicy JSON 'meals'. " +
            "Zwroc WYLACZNIE obiekt JSON: {\"meals\": [{\"mealName\": \"...\", \"calories\": 500, \"proteinG\": 30, \"fatG\": 15, \"carbsG\": 50, \"fiberG\": 5, \"potassiumMg\": 600, \"magnesiumMg\": 80, \"sodiumMg\": 300, \"zincMg\": 2.5, \"seleniumMcg\": 20, \"vitaminDIu\": 20, \"omega3Mg\": 50}]}"

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Historia wypowiedzi z calego dnia:\n$userTranscript", forceJson = true)
        val raw = res.getOrNull()

        if (raw != null) {
            val list = runCatching {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                val j = JSONObject(raw.substring(start, end + 1))
                val arr = j.getJSONArray("meals")
                val out = mutableListOf<NutritionLogEntity>()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    out.add(
                        NutritionLogEntity(
                            dayKey = dayKey,
                            timestampMs = System.currentTimeMillis() + i,
                            mealDescription = m.optString("mealName", "Posiłek z czatu #${i + 1}"),
                            calories = extractNum(m, "calories", 400.0).roundToInt(),
                            proteinG = extractNum(m, "proteinG", 25.0).roundToInt(),
                            fatG = extractNum(m, "fatG", 12.0).roundToInt(),
                            carbsG = extractNum(m, "carbsG", 40.0).roundToInt(),
                            fiberG = extractNum(m, "fiberG", 4.0).roundToInt(),
                            potassiumMg = extractNum(m, "potassiumMg", 500.0).roundToInt(),
                            magnesiumMg = extractNum(m, "magnesiumMg", 60.0).roundToInt(),
                            sodiumMg = extractNum(m, "sodiumMg", 250.0).roundToInt(),
                            zincMg = extractNum(m, "zincMg", 2.0).toFloat(),
                            seleniumMcg = extractNum(m, "seleniumMcg", 15.0).roundToInt(),
                            vitaminDIu = extractNum(m, "vitaminDIu", 10.0).roundToInt(),
                            omega3Mg = extractNum(m, "omega3Mg", 50.0).roundToInt(),
                            needsAiSync = false
                        )
                    )
                }
                out
            }.getOrNull()

            if (!list.isNullOrEmpty()) return@withContext list
        }

        return@withContext listOf(AiPayloadBuilder.parseMealOfflineFallback(dayKey, userTranscript))
    }
    /**
     * Analizuje caly zapis rozmowy z kuchni po slowach "to wszystko":
     * Wycina wszystko niezwiązane z gotowaniem, usuwa powtorzenia po wtraceniach i wylicza makro, mikro oraz wage.
     */
    suspend fun extractCookingSessionWithAi(
        rawTranscript: String,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): KitchenExtractionResult = withContext(Dispatchers.IO) {
        val sys = "$kitchenFilterRule\n" +
            "Przeanalizuj caly surowy zapis rozmowy z kuchni. " +
            "1. Wytnij wszystkie zdania, wtracenia i rozmowy poboczne niezwiązane z jedzeniem i gotowaniem. " +
            "2. Usun duplikaty skladnikow powtorzone po przerwie w rozmowie i uwzglednij ewentualne poprawki uzytkownika. " +
            "3. Wylicz laczna wage uzytych skladnikow w gramach (totalWeightGrams) oraz pelne makro i mikroelementy. " +
            "Zwroc WYLACZNIE pojedynczy obiekt JSON z polami: suggestedDishName (krotka nazwa potrawy po polsku), cleanedIngredients (czysta lista wyluskanych skladnikow z gramatura po przecinku), totalWeightGrams (int), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Surowy zapis rozmowy z kuchni:\n\"$rawTranscript\"", forceJson = true)
        val raw = res.getOrNull()

        if (raw != null) {
            val parsed = runCatching {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                val j = JSONObject(raw.substring(start, end + 1))
                val cleanIng = j.optString("cleanedIngredients", j.optString("mealName", rawTranscript)).trim()
                val dishTitle = j.optString("suggestedDishName", "Danie z kuchni").trim().ifEmpty { "Danie z kuchni" }
                val totG = extractNum(j, "totalWeightGrams", 350.0).roundToInt().coerceAtLeast(30)
                KitchenExtractionResult(
                    suggestedDishName = dishTitle,
                    cleanedIngredients = cleanIng,
                    totalWeightGrams = totG,
                    calories = extractNum(j, "calories", 400.0).roundToInt(),
                    proteinG = extractNum(j, "proteinG", 25.0).roundToInt(),
                    fatG = extractNum(j, "fatG", 12.0).roundToInt(),
                    carbsG = extractNum(j, "carbsG", 40.0).roundToInt(),
                    fiberG = extractNum(j, "fiberG", 4.0).roundToInt(),
                    potassiumMg = extractNum(j, "potassiumMg", 500.0).roundToInt(),
                    magnesiumMg = extractNum(j, "magnesiumMg", 60.0).roundToInt(),
                    sodiumMg = extractNum(j, "sodiumMg", 250.0).roundToInt(),
                    zincMg = extractNum(j, "zincMg", 2.0).toFloat(),
                    seleniumMcg = extractNum(j, "seleniumMcg", 18.0).roundToInt(),
                    vitaminDIu = extractNum(j, "vitaminDIu", 20.0).roundToInt(),
                    omega3Mg = extractNum(j, "omega3Mg", 80.0).roundToInt()
                )
            }.getOrNull()

            if (parsed != null) return@withContext parsed
        }

        val (fallbackLog, estGrams) = AiPayloadBuilder.parseMealAndWeightOffline("kitchen", rawTranscript)
        return@withContext KitchenExtractionResult(
            suggestedDishName = "Danie z kuchni",
            cleanedIngredients = fallbackLog.mealDescription,
            totalWeightGrams = estGrams,
            calories = fallbackLog.calories,
            proteinG = fallbackLog.proteinG,
            fatG = fallbackLog.fatG,
            carbsG = fallbackLog.carbsG,
            fiberG = fallbackLog.fiberG,
            potassiumMg = fallbackLog.potassiumMg,
            magnesiumMg = fallbackLog.magnesiumMg,
            sodiumMg = fallbackLog.sodiumMg,
            zincMg = fallbackLog.zincMg,
            seleniumMcg = fallbackLog.seleniumMcg,
            vitaminDIu = fallbackLog.vitaminDIu,
            omega3Mg = fallbackLog.omega3Mg
        )
    }
    /**
     * Przetwarza wklejony przepis przez AI:
     * Krok 1 to ZAWSZE jeden zbiorczy krok wymienienia wszystkich potrzebnych skladnikow naraz (bez wstepow z blogow!),
     * a kolejne kroki to logiczne etapy przygotowania.
     */
    suspend fun prepareRecipeStepsWithAi(
        rawRecipe: String,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): List<String> = withContext(Dispatchers.IO) {
        val sys = "Jestes polskim asystentem kuchennym czytajacym przepisy na glos. " +
            "Przeanalizuj wklejony przepis i przeksztalc go w tablice JSON 'steps' (lista stringow po polsku do przeczytania przez lektora):\n" +
            "1. POMIN calkowicie tytuly i wstepy blogowe (np. 'Oto prosty przepis z portalu Kwestia Smaku...').\n" +
            "2. PIERWSZY ELEMENT TABLICY (Krok 1) MUSI ZAWSZE zawierac WSZYSTKIE SKLADNIKI polaczone w jedno plynne zdanie (np. 'Przygotuj wszystkie składniki: jedną szklankę mąki pszennej, jedną szklankę mleka, trzy czwarte szklanki wody gazowanej, dwa duże jajka, szczyptę soli oraz trzy łyżki oleju lub masła'). Nigdy nie rozbijaj pojedynczych skladnikow na osobne kroki!\n" +
            "3. Kolejne elementy tablicy (Krok 2, Krok 3...) to kolejne czynnosci z sekcji Przygotowanie, sformulowane zwiezle i naturalnie po polsku.\n" +
            "Zwroc WYLACZNIE obiekt JSON: {\"steps\": [\"Przygotuj wszystkie składniki: ...\", \"Wymieszaj składniki...\", ...]}"

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Przepis do przetworzenia:\n$rawRecipe", forceJson = true)
        val raw = res.getOrNull() ?: return@withContext AiPayloadBuilder.splitRecipeTextIntoStepsOffline(rawRecipe)

        return@withContext runCatching {
            val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
            val j = JSONObject(raw.substring(start, end + 1))
            val arr = j.getJSONArray("steps")
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) list.add(s)
            }
            list.ifEmpty { AiPayloadBuilder.splitRecipeTextIntoStepsOffline(rawRecipe) }
        }.getOrElse { AiPayloadBuilder.splitRecipeTextIntoStepsOffline(rawRecipe) }
    }
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val kitchenFilterRule = "FILTR KUCHENNY: Uzytkownik dyktuje podczas gotowania. " +
        "1. CALKOWICIE ODFILTRUJ wtracenia do innych osob i zdania niezwiązane z jedzeniem (np. 'poczekaj chwile bo gotuje', 'odpowiem ci za chwile'). " +
        "2. WYKRYWAJ POWTORZENIA PO PRZERWIE: Jesli uzytkownik wymienia skladnik przed wtraceniem i powtarza ten sam skladnik z ta sama gramatura po wtraceniu (np. 'dodaje 20g maki do 200g serka - poczekaj chwile - do tego daje 20g maki'), policz te 20g maki TYLKO JEDEN RAZ! " +
        "3. W polu 'mealName' wpisz wylacznie wyczyszczona liste faktycznych produktow i gramatur."

    suspend fun testConnection(provider: AiProvider, model: String, apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return@withContext Result.failure(IllegalStateException("Wklej najpierw klucz API dla ${provider.displayName}."))
        val t0 = System.currentTimeMillis()
        val res = callProviderText(provider, model.trim(), cleanKey, "Odpowiedz krotko po polsku.", "Test BIOGem PRO — potwierdz odbior.", forceJson = false)
        val elapsedMs = System.currentTimeMillis() - t0
        return@withContext res.map { "Polaczenie OK (${elapsedMs} ms, ${provider.displayName} / $model): ${it.trim()}" }
    }

    suspend fun sendApprovedPayload(
        provider: AiProvider, model: String, apiKey: String, userQuestion: String, approvedJsonPreview: String, backupGroqKey: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val instructions = "Jestes glownym trenerem i fizjologiem w systemie BIOGem PRO. " +
            "Priorytety: 1. Zdrowie ukladu krazenia (RHR, R-R, Strefa 2, HRR60), " +
            "2. Ochrona stawow kolanowych (zakaz glebokich przysiadow ze sztanga, hack-przysiadow i wykrokow; preferuj RDL, Hip Thrust, uginanie nog lezac), " +
            "3. Czysta masa miesniowa bez zalewania tluszczem (waga vs pas, klatka, biceps), " +
            "4. Praktyczna dieta z kontrola potasu, magnezu, cynku i selenu. Podawaj konkretne liczby."
        val prompt = "ZATWIERDZONE DANE (JSON):\n$approvedJsonPreview\n\nZADANIE:\n$userQuestion"
        return@withContext callWithGroqBackup(provider, model, apiKey, backupGroqKey, instructions, prompt, forceJson = false)
    }

    /**
     * Dwukierunkowy Asystent Kuchenny Live (Wolne Rece):
     * Obsluguje czytanie przepisow krok po kroku ("co dalej", "powtorz"),
     * dodawanie skladnikow do garnka ("gotuje danie, dodaje..."), zapisywanie dania pod nazwa ("zapisz danie jako...")
     * oraz jedzenie kombinacji ("zjadlem jajko z twarogiem i 500g mojego dania X").
     */
    suspend fun handleKitchenAssistantTurn(
        dayKey: String,
        userSpeech: String,
        currentPotIngredients: List<String>,
        currentRecipeSteps: List<String>,
        currentStepIdx: Int,
        existingLogs: List<NutritionLogEntity>,
        savedDishes: List<SavedDishEntity>,
        dao: BioDao,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): KitchenTurnOutcome = withContext(Dispatchers.IO) {
        val lower = userSpeech.lowercase(Locale("pl", "PL")).trim()

        // 1. Szybka nawigacja glosowa po aktywnym przepisie + komenda zamkniecia przepisu
        if (currentRecipeSteps.isNotEmpty()) {
            if (listOf("zamknij przepis", "koniec przepisu", "wyczyść przepis", "wyczysc przepis", "anuluj przepis").any { it in lower }) {
                return@withContext KitchenTurnOutcome("Zamknąłem przepis. Wracam do zwykłego nasłuchu w kuchni.", currentPotIngredients, emptyList(), 0)
            }
            if (listOf("co dalej", "dalej", "następny krok", "nastepny krok", "przygotowałem", "przygotowalem", "gotowe", "zrobiłem", "zrobilem", "kolejny krok").any { it in lower }) {
                val nextIdx = currentStepIdx + 1
                return@withContext if (nextIdx < currentRecipeSteps.size) {
                    val stepText = currentRecipeSteps[nextIdx]
                    KitchenTurnOutcome("Krok ${nextIdx + 1}: $stepText", currentPotIngredients, currentRecipeSteps, nextIdx)
                } else {
                    KitchenTurnOutcome("To był już ostatni krok przepisu! Zamykam przepis i wracam do normalnego trybu kuchennego.", currentPotIngredients, emptyList(), 0)
                }
            }
            if (listOf("powtórz", "powtorz", "jeszcze raz", "jaki krok").any { it in lower }) {
                val idx = currentStepIdx.coerceIn(0, currentRecipeSteps.size - 1)
                return@withContext KitchenTurnOutcome("Powtarzam krok ${idx + 1}: ${currentRecipeSteps[idx]}", currentPotIngredients, currentRecipeSteps, idx)
            }
            if (listOf("poprzedni krok", "cofnij", "wróć", "wroc").any { it in lower }) {
                val prevIdx = (currentStepIdx - 1).coerceAtLeast(0)
                return@withContext KitchenTurnOutcome("Krok ${prevIdx + 1}: ${currentRecipeSteps[prevIdx]}", currentPotIngredients, currentRecipeSteps, prevIdx)
            }
        }

        // 2. Pelna analiza intencji kuchennej przez AI
        val existingJson = JSONArray()
        existingLogs.forEach { existingJson.put(JSONObject().put("id", it.id).put("name", it.mealDescription).put("kcal", it.calories)) }

        val dishesJson = JSONArray()
        savedDishes.forEach { dishesJson.put(JSONObject().put("id", it.id).put("name", it.dishName).put("totalGrams", it.totalWeightGrams).put("kcal", it.totalCalories)) }

        val sys = "$kitchenFilterRule\n" +
            "Jestes glosowym Asystentem Kuchennym Hands-Free. Przeanalizuj wypowiedz uzytkownika (userSpeech) w kontekscie:\n" +
            "- Zawartosc aktualnego garnka (potIngredients): ${currentPotIngredients.joinToString(", ").ifBlank { "pusty" }}\n" +
            "- Zapisane wlasne dania (savedDishes): $dishesJson\n" +
            "- Dzisiejsze zjedzone posilki (existingLogs): $existingJson\n\n" +
            "Wybierz 'intent' sposrod:\n" +
            "1. 'ADD_TO_POT': Uzytkownik mowi ze gotuje/robi danie i dorzuca skladniki do garnka (bez podawania jeszcze nazwy do zapisu). W 'newPotItems' zwroc pelna zaktualizowana liste skladnikow w garnku.\n" +
            "2. 'SAVE_POT_AS_DISH': Uzytkownik mowi 'zapisz danie jako [Nazwa]' (lub od razu podaje nazwe i skladniki nowego dania). Zsumuj wszystkie skladniki z garnka (potIngredients) + nowe z wypowiedzi, podaj 'dishName', 'totalWeightGrams' oraz laczne wartosci odzywcze calego dania!\n" +
            "3. 'EAT_COMBINED': Uzytkownik mowi co zjadl — moze to byc zarowno porcja zapisanego dania z 'savedDishes' ORAZ dodatkowe produkty naraz (np. 'zjadlem jajko z twarogiem i 500 gram mojego dania Kurczak'!). Wylicz dokladny ulamek zjedzonej porcji z 'savedDishes' (wg jego totalGrams i kcal) + dolicz pozostale wymienione produkty i podaj laczna sume w polach odzywczych!\n" +
            "4. 'UPDATE_EXISTING': Uzytkownik mowi ze dodal cos do juz zjedzonego dzis posilku z 'existingLogs' (np. 'do serka wiejskiego dodalem 2 lyzki miodu'). Podaj 'targetLogId' oraz nowa laczna sume.\n" +
            "5. 'START_RECIPE': Uzytkownik prosi o przepis krok po kroku. W 'recipeSteps' zwroc tablice 3-5 krotkich krokow przepisu (pierwszy krok to przygotowanie skladnikow z gramatura), a w 'spokenReply' przeczytaj Krok 1.\n\n" +
            "Zwroc WYLACZNIE pojedynczy obiekt JSON z polami: intent ('ADD_TO_POT', 'SAVE_POT_AS_DISH', 'EAT_COMBINED', 'UPDATE_EXISTING', 'START_RECIPE'), spokenReply (krotka odpowiedz po polsku dla lektora TTS), dishName (string), totalWeightGrams (int), targetLogId (long), newPotItems (tablica stringow), recipeSteps (tablica stringow), mealName (opis posilku/skladnikow), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Wypowiedz w kuchni: \"$userSpeech\"", forceJson = true)
        val raw = res.getOrNull()

        if (raw != null) {
            val outcome = runCatching {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                val j = JSONObject(raw.substring(start, end + 1))
                val intent = j.optString("intent", "EAT_COMBINED").uppercase(Locale.US)
                val spoken = j.optString("spokenReply", "Zapisano.")

                when (intent) {
                    "ADD_TO_POT" -> {
                        val arr = j.optJSONArray("newPotItems")
                        val updatedPot = mutableListOf<String>()
                        if (arr != null) {
                            for (i in 0 until arr.length()) updatedPot.add(arr.optString(i))
                        } else {
                            updatedPot.addAll(currentPotIngredients)
                            updatedPot.add(j.optString("mealName", userSpeech))
                        }
                        KitchenTurnOutcome(spoken, updatedPot, currentRecipeSteps, currentStepIdx)
                    }
                    "SAVE_POT_AS_DISH" -> {
                        val dName = j.optString("dishName", "Moje Danie").ifBlank { "Moje Danie" }
                        val totG = extractNum(j, "totalWeightGrams", 500.0).roundToInt().coerceAtLeast(50)
                        val parsed = parseNutritionJsonOrNull(dayKey, dName, raw) ?: error("Brak pol")
                        dao.insertSavedDish(
                            SavedDishEntity(
                                dishName = dName,
                                ingredientsSummary = parsed.mealDescription,
                                totalWeightGrams = totG,
                                totalCalories = parsed.calories,
                                totalProteinG = parsed.proteinG,
                                totalFatG = parsed.fatG,
                                totalCarbsG = parsed.carbsG,
                                totalFiberG = parsed.fiberG,
                                totalPotassiumMg = parsed.potassiumMg,
                                totalMagnesiumMg = parsed.magnesiumMg,
                                totalZincMg = parsed.zincMg,
                                totalSeleniumMcg = parsed.seleniumMcg
                            )
                        )
                        KitchenTurnOutcome(
                            spoken.ifBlank { "Zapisano danie $dName. Całość waży $totG gramów i ma ${parsed.calories} kilokalorii." },
                            emptyList(),
                            currentRecipeSteps,
                            currentStepIdx
                        )
                    }
                    "START_RECIPE" -> {
                        val rArr = j.optJSONArray("recipeSteps")
                        val steps = mutableListOf<String>()
                        if (rArr != null) {
                            for (i in 0 until rArr.length()) steps.add(rArr.optString(i))
                        }
                        val firstStepSpeech = if (steps.isNotEmpty()) "Krok pierwszy: ${steps[0]}" else spoken
                        KitchenTurnOutcome(firstStepSpeech, currentPotIngredients, steps, 0)
                    }
                    "UPDATE_EXISTING" -> {
                        val targetId = j.optLong("targetLogId", -1L)
                        val parsed = parseNutritionJsonOrNull(dayKey, userSpeech, raw) ?: error("Brak pol")
                        val old = existingLogs.firstOrNull { it.id == targetId }
                        if (old != null) {
                            dao.updateNutritionLog(parsed.copy(id = old.id, dayKey = old.dayKey, timestampMs = old.timestampMs, needsAiSync = false))
                        } else {
                            dao.insertNutritionLog(parsed)
                        }
                        KitchenTurnOutcome(spoken, currentPotIngredients, currentRecipeSteps, currentStepIdx)
                    }
                    else -> {
                        val parsed = parseNutritionJsonOrNull(dayKey, userSpeech, raw) ?: error("Brak pol")
                        dao.insertNutritionLog(parsed)
                        KitchenTurnOutcome(
                            spoken.ifBlank { "Dodano ${parsed.mealDescription}: ${parsed.calories} kilokalorii." },
                            currentPotIngredients,
                            currentRecipeSteps,
                            currentStepIdx
                        )
                    }
                }
            }.getOrNull()

            if (outcome != null) return@withContext outcome
        }

        // Tryb awaryjny offline dla sesji kuchennej
        val fallbackLog = AiPayloadBuilder.parseMealOfflineFallback(dayKey, userSpeech)
        dao.insertNutritionLog(fallbackLog)
        return@withContext KitchenTurnOutcome(
            "Dodano: ${fallbackLog.mealDescription}, ${fallbackLog.calories} kilokalorii.",
            currentPotIngredients,
            currentRecipeSteps,
            currentStepIdx
        )
    }

    suspend fun createSavedDishWithAiOrFallback(
        dishName: String,
        ingredientsText: String,
        explicitTotalGrams: Int?,
        dao: BioDao,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): SavedDishEntity = withContext(Dispatchers.IO) {
        val sys = "$kitchenFilterRule\n" +
            "Zsumuj wartosci odzywcze oraz LACZNA WAGE W GRAMACH (totalWeightGrams) wszystkich skladnikow tworzonego dania. " +
            "Zwroc WYLACZNIE pojedynczy obiekt JSON z polami: cleanIngredients (string), totalWeightGrams (int), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), zincMg (float), seleniumMcg (int)."

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Danie '$dishName', skladniki: $ingredientsText", forceJson = true)
        val raw = res.getOrNull()

        if (raw != null) {
            val parsedDish = runCatching {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                val j = JSONObject(raw.substring(start, end + 1))
                val aiGrams = extractNum(j, "totalWeightGrams", 400.0).roundToInt().coerceAtLeast(50)
                val finalGrams = explicitTotalGrams?.takeIf { it > 0 } ?: aiGrams
                SavedDishEntity(
                    dishName = dishName.trim().ifEmpty { "Moje Danie" },
                    ingredientsSummary = j.optString("cleanIngredients", ingredientsText.trim()),
                    totalWeightGrams = finalGrams,
                    totalCalories = extractNum(j, "calories", 500.0).roundToInt(),
                    totalProteinG = extractNum(j, "proteinG", 30.0).roundToInt(),
                    totalFatG = extractNum(j, "fatG", 15.0).roundToInt(),
                    totalCarbsG = extractNum(j, "carbsG", 50.0).roundToInt(),
                    totalFiberG = extractNum(j, "fiberG", 5.0).roundToInt(),
                    totalPotassiumMg = extractNum(j, "potassiumMg", 600.0).roundToInt(),
                    totalMagnesiumMg = extractNum(j, "magnesiumMg", 80.0).roundToInt(),
                    totalZincMg = extractNum(j, "zincMg", 2.5).toFloat(),
                    totalSeleniumMcg = extractNum(j, "seleniumMcg", 20.0).roundToInt()
                )
            }.getOrNull()

            if (parsedDish != null) {
                val id = dao.insertSavedDish(parsedDish)
                return@withContext parsedDish.copy(id = id)
            }
        }

        val (fallbackLog, estGrams) = AiPayloadBuilder.parseMealAndWeightOffline("dish", ingredientsText)
        val finalGrams = explicitTotalGrams?.takeIf { it > 0 } ?: estGrams
        val fallbackDish = SavedDishEntity(
            dishName = dishName.trim().ifEmpty { "Moje Danie" },
            ingredientsSummary = fallbackLog.mealDescription,
            totalWeightGrams = finalGrams,
            totalCalories = fallbackLog.calories,
            totalProteinG = fallbackLog.proteinG,
            totalFatG = fallbackLog.fatG,
            totalCarbsG = fallbackLog.carbsG,
            totalFiberG = fallbackLog.fiberG,
            totalPotassiumMg = fallbackLog.potassiumMg,
            totalMagnesiumMg = fallbackLog.magnesiumMg,
            totalZincMg = fallbackLog.zincMg,
            totalSeleniumMcg = fallbackLog.seleniumMcg
        )
        val id = dao.insertSavedDish(fallbackDish)
        return@withContext fallbackDish.copy(id = id)
    }

    suspend fun suggestSmartMealWithAi(
        remKcal: Int, remProt: Int, remCarbs: Int, remFat: Int,
        remPotMg: Int, remMagMg: Int, remZincMg: Float, remSelMcg: Int,
        eatenTodayList: List<String>,
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String
    ): String = withContext(Dispatchers.IO) {
        val sys = "Jestes polskim szefem kuchni i dietetykiem sportowym. " +
            "Uloz 2 proste, normalne, smaczne kulinarnie propozycje posilkow (Opcja 1: na slono/cieplo, Opcja 2: szybka przekaska/kolacja) z ogolnodostepnych w Polsce produktow. " +
            "NIGDY nie lacz dziwnych skladnikow (np. nie mieszaj miesa z platkami owsianymi!). Podaj dokladne gramatury i podsumowanie kcal, B, W, T oraz potasu, magnezu, cynku i selenu."
        val prompt = "Dzisiaj zjedzono juz: ${eatenTodayList.joinToString(", ").ifBlank { "nic" }}.\n" +
            "Brakuje dzisiaj do celu: ok. $remKcal kcal, ${remProt}g bialka, ${remCarbs}g weglowodanow, ${remFat}g tluszczu, ${remPotMg}mg potasu, ${remMagMg}mg magnezu, ${"%.1f".format(Locale.US, remZincMg)}mg cynku, ${remSelMcg}ug selenu.\n" +
            "Zaproponuj 2 smaczne posilki uzupelniajace te braki."

        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, prompt, forceJson = false)
        return@withContext res.getOrElse {
            AiPayloadBuilder.suggestPolishStoreMealOffline(remKcal, remProt, remCarbs, remPotMg, remMagMg, remZincMg, remSelMcg)
        }
    }

    suspend fun generateFullDayMenuWithAi(
        targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int,
        isVegetarian: Boolean,
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String
    ): GeneratedFullDayMenu = withContext(Dispatchers.IO) {
        val modeLabel = if (isVegetarian) "WEGETARIANSKI (bez miesa i ryb; dozwolone jajka, nabial, straczkowe, tofu, orzechy)" else "MIESNY / TRADYCYJNY (drób, wolowina, ryby, jajka, nabial)"
        val sys = "Jestes polskim dietetykiem sportowym. Wygeneruj kompletny jadlospis na caly dzien (4 posilki: Sniadanie, Obiad, Posilek potreningowy, Kolacja) w trybie: $modeLabel. " +
            "Posilki musza byc normalne, smaczne kulinarnie (nie mieszaj miesa z owsianka!), proste do zrobienia w 10-15 minut i bogate w potas (3500mg), magnez (420mg), cynk (15mg) oraz selen (55ug). " +
            "Zwroc WYLACZNIE czysty obiekt JSON z polami: " +
            "'shoppingList' (string z krotka lista zakupow na caly dzien) oraz 'meals' (tablica 4 obiektow, kazdy ma pola: slot, title, ingredients, calories, proteinG, fatG, carbsG, potassiumMg, magnesiumMg, zincMg, seleniumMcg)."

        val prompt = "Uloz jadlospis na caly dzien ($modeLabel) o sumie ok. $targetKcal kcal, ${targetProt}g bialka, ${targetCarbs}g weglowodanow i ${targetFat}g tluszczu. Zwroc JSON."
        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, prompt, forceJson = true)
        val raw = res.getOrNull() ?: return@withContext AiPayloadBuilder.buildOfflineFullDayMenu(targetKcal, isVegetarian)

        return@withContext runCatching {
            val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
            val j = JSONObject(raw.substring(start, end + 1))
            val arr = j.getJSONArray("meals")
            val list = mutableListOf<GeneratedDayMeal>()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                list.add(
                    GeneratedDayMeal(
                        slot = m.optString("slot", "Posilek ${i + 1}"),
                        title = m.optString("title", "Posilek"),
                        ingredients = m.optString("ingredients", ""),
                        calories = extractNum(m, "calories", 600.0).roundToInt(),
                        proteinG = extractNum(m, "proteinG", 35.0).roundToInt(),
                        fatG = extractNum(m, "fatG", 18.0).roundToInt(),
                        carbsG = extractNum(m, "carbsG", 65.0).roundToInt(),
                        potassiumMg = extractNum(m, "potassiumMg", 800.0).roundToInt(),
                        magnesiumMg = extractNum(m, "magnesiumMg", 100.0).roundToInt(),
                        zincMg = extractNum(m, "zincMg", 3.5).toFloat(),
                        seleniumMcg = extractNum(m, "seleniumMcg", 20.0).roundToInt()
                    )
                )
            }
            if (list.isEmpty()) error("Pusta lista posilkow")
            GeneratedFullDayMenu(
                isVegetarian = isVegetarian,
                meals = list,
                shoppingList = j.optString("shoppingList", "")
            )
        }.getOrElse { AiPayloadBuilder.buildOfflineFullDayMenu(targetKcal, isVegetarian) }
    }

    suspend fun analyzeMealTextWithAiOrFallback(
        dayKey: String, mealText: String, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): NutritionLogEntity = withContext(Dispatchers.IO) {
        val sys = "$kitchenFilterRule\n" +
            "Zsumuj WSZYSTKIE wyłuskane skladniki posilku/napoju i zwroc WYLACZNIE pojedynczy obiekt JSON z polami: mealName (wyczyszczona lista produktow po polsku, bez wtracen z rozmowy), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."
        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Oblicz JSON dla: $mealText", forceJson = true)
        val raw = res.getOrNull() ?: return@withContext AiPayloadBuilder.parseMealOfflineFallback(dayKey, mealText)
        return@withContext parseNutritionJsonOrNull(dayKey, mealText, raw) ?: AiPayloadBuilder.parseMealOfflineFallback(dayKey, mealText)
    }

    suspend fun recalculateExistingMealWithAi(
        existing: NutritionLogEntity, provider: AiProvider, model: String, apiKey: String, dao: BioDao, backupGroqKey: String = ""
    ): Result<NutritionLogEntity> = withContext(Dispatchers.IO) {
        val sys = "$kitchenFilterRule\n" +
            "Zsumuj WSZYSTKIE wyłuskane skladniki posilku/napoju i zwroc WYLACZNIE pojedynczy obiekt JSON z polami: mealName (string), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."
        val res = callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, "Oblicz JSON dla: ${existing.mealDescription}", forceJson = true)
        return@withContext res.mapCatching { raw ->
            val parsed = parseNutritionJsonOrNull(existing.dayKey, existing.mealDescription, raw)
                ?: error("Nierozpoznany format JSON: ${raw.take(70)}")
            val updated = parsed.copy(id = existing.id, dayKey = existing.dayKey, timestampMs = existing.timestampMs, needsAiSync = false)
            dao.updateNutritionLog(updated)
            updated
        }
    }

    suspend fun syncPendingMealsWithAi(dao: BioDao, config: UserProfileConfig, apiKey: String, backupGroqKey: String = ""): Int = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() && backupGroqKey.isBlank()) return@withContext 0
        val pending = dao.getPendingAiSyncMeals()
        var synced = 0
        for (item in pending) {
            if (recalculateExistingMealWithAi(item, config.aiProvider, config.activeModelName(), apiKey, dao, backupGroqKey).isSuccess) synced++
        }
        return@withContext synced
    }

    suspend fun analyzeMealPhotoWithAi(
        dayKey: String, bitmap: Bitmap, hintText: String, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): Result<NutritionLogEntity> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanBackup = backupGroqKey.trim()
        val portionHint = hintText.trim()

        if (cleanKey.isEmpty() && cleanBackup.isEmpty()) {
            if (portionHint.isNotEmpty()) return@withContext Result.success(AiPayloadBuilder.parseMealOfflineFallback(dayKey, portionHint))
            return@withContext Result.failure(IllegalStateException("Brak klucza API w Opcjach."))
        }

        val scaled = scaleBitmap(bitmap, 1024)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val prompt = "1. Rozpoznaj ze zdjecia DOKLADNA nazwe produktu, marke i typ (np. 'Piwo jasne Super Bock', 'Jogurt Skyr', 'Obiad'). " +
            "2. Jesli na zdjeciu widac tabele wartosci odzywczych, uzyj danych z tabeli. Jesli na zdjeciu widac TYLKO PRZOD OPAKOWANIA / LOGO MARKI (bez tabeli kcal) lub talerz z jedzeniem, UZYJ SWOJEJ WIEDZY O TYM PRODUKCIE/MARCE (np. piwo Super Bock / lager ma ok. 44 kcal w 100 ml, czyli ~110 kcal w 250 ml!). " +
            "3. ZJEDZONA/WYPITA ILOSC PODANA PRZEZ UZYTKOWNIKA: '${portionHint.ifEmpty { "cala porcja widoczna na zdjeciu" }}'. Przelicz wszystko proporcjonalnie dla tej ilosci. " +
            "4. Zwroc pojedynczy obiekt JSON z polami: mealName (rozpoznana marka/produkt + ilosc po polsku), calories (int > 0), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

        val primaryRes = if (cleanKey.isNotEmpty()) {
            when (provider) {
                AiProvider.GEMINI -> callGeminiVision(model, cleanKey, prompt, b64)
                AiProvider.GROQ -> callGroqVision("meta-llama/llama-4-scout-17b-16e-instruct", cleanKey, prompt, b64)
                AiProvider.OPENAI -> callOpenAiVision(model, cleanKey, prompt, b64)
            }
        } else Result.failure(IllegalStateException("Brak klucza"))

        val finalRes = if (primaryRes.isSuccess) primaryRes else if (cleanBackup.isNotEmpty()) {
            callGroqVision("meta-llama/llama-4-scout-17b-16e-instruct", cleanBackup, prompt, b64)
        } else primaryRes

        return@withContext finalRes.fold(
            onSuccess = { raw ->
                val parsed = parseNutritionJsonOrNull(dayKey, portionHint, raw)
                if (parsed != null && parsed.calories > 0) {
                    Result.success(parsed)
                } else if (parsed != null && parsed.calories == 0 && parsed.mealDescription.isNotBlank()) {
                    val recalc = analyzeMealTextWithAiOrFallback(dayKey, parsed.mealDescription, provider, model, cleanKey, cleanBackup)
                    Result.success(recalc)
                } else if (portionHint.isNotEmpty()) {
                    Result.success(AiPayloadBuilder.parseMealOfflineFallback(dayKey, portionHint))
                } else {
                    Result.failure(IllegalStateException("Nierozpoznany JSON ze zdjecia: ${raw.take(70)}"))
                }
            },
            onFailure = { err ->
                if (portionHint.isNotEmpty()) Result.success(AiPayloadBuilder.parseMealOfflineFallback(dayKey, portionHint))
                else Result.failure(err)
            }
        )
    }

    private fun callWithGroqBackup(
        provider: AiProvider, model: String, primaryKey: String, backupGroqKey: String, instructions: String, prompt: String, forceJson: Boolean
    ): Result<String> {
        if (primaryKey.isNotBlank()) {
            val res = callProviderText(provider, model, primaryKey.trim(), instructions, prompt, forceJson)
            if (res.isSuccess) return res
        }
        if (backupGroqKey.isNotBlank()) {
            return callGroq("meta-llama/llama-4-scout-17b-16e-instruct", backupGroqKey.trim(), instructions, prompt, forceJson)
        }
        return Result.failure(IllegalStateException("Brak aktywnego klucza lub limit wyczerpany."))
    }

    private fun callProviderText(provider: AiProvider, model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean): Result<String> = when (provider) {
        AiProvider.GEMINI -> callGemini(model, apiKey, instructions, prompt, forceJson)
        AiProvider.GROQ -> callGroq(model, apiKey, instructions, prompt, forceJson)
        AiProvider.OPENAI -> callOpenAiResponses(model, apiKey, instructions, prompt)
    }

    private fun executePost(url: String, headerName: String, headerVal: String, payload: JSONObject): Result<String> = runCatching {
        val req = Request.Builder().url(url).addHeader(headerName, headerVal)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            body
        }
    }

    private fun callGroq(model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean): Result<String> {
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content", instructions))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("model", model.ifBlank { "meta-llama/llama-4-scout-17b-16e-instruct" })
            .put("messages", msgs)
            .put("temperature", 0.1)
        if (forceJson) {
            payload.put("response_format", JSONObject().put("type", "json_object"))
        }
        return executePost("https://api.groq.com/openai/v1/chat/completions", "Authorization", "Bearer $apiKey", payload).map { body ->
            JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }

    private fun callGroqVision(model: String, apiKey: String, prompt: String, base64Jpeg: String): Result<String> {
        val contentArr = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg")))
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", contentArr))
        val payload = JSONObject()
            .put("model", model.ifBlank { "meta-llama/llama-4-scout-17b-16e-instruct" })
            .put("messages", msgs)
            .put("temperature", 0.1)
        return executePost("https://api.groq.com/openai/v1/chat/completions", "Authorization", "Bearer $apiKey", payload).map { body ->
            JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }

    private fun callGemini(model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean): Result<String> {
        val payload = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            if (forceJson) {
                put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            }
        }
        return executePost("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "x-goog-api-key", apiKey, payload).map { body ->
            JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }
    }

    private fun callGeminiVision(model: String, apiKey: String, prompt: String, base64Jpeg: String): Result<String> {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", base64Jpeg)))
        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        return executePost("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "x-goog-api-key", apiKey, payload).map { body ->
            JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }
    }

    private fun callOpenAiResponses(model: String, apiKey: String, instructions: String, prompt: String): Result<String> {
        val payload = JSONObject().put("model", model).put("instructions", instructions).put("input", prompt).put("store", false)
        return executePost("https://api.openai.com/v1/responses", "Authorization", "Bearer $apiKey", payload).map { extractOpenAiText(it) }
    }

    private fun callOpenAiVision(model: String, apiKey: String, prompt: String, base64Jpeg: String): Result<String> {
        val contentArr = JSONArray().put(JSONObject().put("type", "input_text").put("text", prompt))
            .put(JSONObject().put("type", "input_image").put("image_url", "data:image/jpeg;base64,$base64Jpeg"))
        val payload = JSONObject().put("model", model).put("input", JSONArray().put(JSONObject().put("role", "user").put("content", contentArr))).put("store", false)
        return executePost("https://api.openai.com/v1/responses", "Authorization", "Bearer $apiKey", payload).map { extractOpenAiText(it) }
    }

    private fun extractOpenAiText(body: String): String {
        val json = JSONObject(body)
        val sb = StringBuilder()
        val output = json.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                if (item.optString("type") == "message") {
                    val content = item.optJSONArray("content") ?: continue
                    for (j in 0 until content.length()) {
                        val part = content.optJSONObject(j) ?: continue
                        if (part.optString("type") == "output_text") sb.append(part.optString("text"))
                    }
                }
            }
        }
        return sb.toString().ifBlank { json.optString("output_text", "Brak odpowiedzi.") }
    }

    private fun extractNum(j: JSONObject, key: String, defaultVal: Double = 0.0): Double {
        val anyVal = j.opt(key) ?: return defaultVal
        if (anyVal is Number) return anyVal.toDouble()
        val str = anyVal.toString()
        val match = Regex("(\\d+(?:[.,]\\d+)?)").find(str)?.groupValues?.get(1)?.replace(",", ".")
        return match?.toDoubleOrNull() ?: defaultVal
    }

    private fun parseNutritionJsonOrNull(dayKey: String, fallbackTitle: String, raw: String): NutritionLogEntity? = runCatching {
        val candidateJson = Regex("\\{[^{}]*\"calories\"[^{}]*\\}", RegexOption.DOT_MATCHES_ALL)
            .find(raw)?.value
            ?: run {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                if (start >= 0 && end > start) raw.substring(start, end + 1) else return null
            }

        val j = JSONObject(candidateJson)
        val aiTitle = j.optString("mealName", "").trim()
        val title = when {
            aiTitle.isNotEmpty() -> aiTitle
            fallbackTitle.isNotBlank() -> fallbackTitle.trim()
            else -> "Posilek"
        }
        val cal = extractNum(j, "calories", extractNum(j, "kcal", -1.0)).roundToInt()
        if (cal < 0) return null

        NutritionLogEntity(
            dayKey = dayKey, timestampMs = System.currentTimeMillis(), mealDescription = title,
            calories = cal,
            proteinG = extractNum(j, "proteinG").roundToInt(),
            fatG = extractNum(j, "fatG").roundToInt(),
            carbsG = extractNum(j, "carbsG").roundToInt(),
            fiberG = extractNum(j, "fiberG").roundToInt(),
            potassiumMg = extractNum(j, "potassiumMg").roundToInt(),
            magnesiumMg = extractNum(j, "magnesiumMg").roundToInt(),
            sodiumMg = extractNum(j, "sodiumMg").roundToInt(),
            zincMg = extractNum(j, "zincMg").toFloat(),
            seleniumMcg = extractNum(j, "seleniumMcg").roundToInt(),
            vitaminDIu = extractNum(j, "vitaminDIu").roundToInt(),
            omega3Mg = extractNum(j, "omega3Mg").roundToInt(),
            needsAiSync = false
        )
    }.getOrNull()

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        if (src.width <= maxDim && src.height <= maxDim) return src
        val ratio = src.width.toFloat() / src.height.toFloat()
        val (nw, nh) = if (src.width > src.height) maxDim to (maxDim / ratio).toInt() else (maxDim * ratio).toInt() to maxDim
        return Bitmap.createScaledBitmap(src, nw.coerceAtLeast(1), nh.coerceAtLeast(1), true)
    }
}