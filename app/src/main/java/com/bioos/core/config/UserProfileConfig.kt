package com.bioos.core.config

import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.nutrition.EnergyMath
import com.bioos.domain.nutrition.NutritionGoal
import kotlin.math.roundToInt

enum class AiProvider(val displayName: String) {
    GEMINI("Google Gemini"),
    GROQ("Groq (Darmowy)"),
    OPENAI("OpenAI API")
}

data class UserProfileConfig(
    val heightCm: Int = 180,
    val ageYears: Int = 32,
    val currentWeightKg: Float = 78.0f,
    val targetWeightKg: Float = 88.0f,
    val restingBpm: Int = 64,
    val baselineRmssdMs: Float = 42.0f,
    val calorieAdjustmentKcal: Int = 300,
    val zone2MinBpm: Int = 110,
    val zone2MaxBpm: Int = 128,
    val strengthRestGateBpm: Int = 118,
    val hrAlertBpm: Int = 155,
    val voicePromptsEnabled: Boolean = true,
    val snoreThresholdDbfs: Double = -34.0,
    val tapoCameraIp: String = "",
    val tapoRtspUser: String = "",
    val tapoRtspPass: String = "",
    val aiProvider: AiProvider = AiProvider.GROQ,
    val geminiModel: String = "gemini-3.8-flash",
    val groqModel: String = "meta-llama/llama-4-scout-17b-16e-instruct",
    val openAiModel: String = "gpt-6-luna"
) {
    fun bmrKcal(): Int = EnergyMath.mifflinBmrKcal(currentWeightKg, heightCm, ageYears)

    fun dailyTargetKcal(stepsToday: Int): Int {
        val neatAndBase = (bmrKcal() * 1.35).roundToInt()
        val stepsBurn = (stepsToday * 0.04).roundToInt()
        return neatAndBase + stepsBurn + calorieAdjustmentKcal
    }

    // Tymczasowo cel = GAIN (zachowanie bez zmian). Cel z profilu dojdzie z onboardingiem (krok 3).
    private fun macros(stepsToday: Int) =
        EnergyMath.macros(currentWeightKg, dailyTargetKcal(stepsToday), NutritionGoal.GAIN)

    fun targetProteinG(): Int = macros(0).proteinG
    fun targetFatG(): Int = macros(0).fatG
    fun targetCarbsG(stepsToday: Int): Int = macros(stepsToday).carbsG

    fun suggestedKarvonenZone2(): Pair<Int, Int> = HeartRateZones.zone2Karvonen(ageYears, restingBpm)

    fun activeModelName(): String = when (aiProvider) {
        AiProvider.GEMINI -> geminiModel
        AiProvider.GROQ -> groqModel
        AiProvider.OPENAI -> openAiModel
    }
}