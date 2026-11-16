package com.bioos.core.config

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
    fun bmrKcal(): Int = (10.0 * currentWeightKg + 6.25 * heightCm - 5.0 * ageYears + 5.0).roundToInt()

    fun dailyTargetKcal(stepsToday: Int): Int {
        val neatAndBase = (bmrKcal() * 1.35).roundToInt()
        val stepsBurn = (stepsToday * 0.04).roundToInt()
        return neatAndBase + stepsBurn + calorieAdjustmentKcal
    }

    fun targetProteinG(): Int = (currentWeightKg * 2.0f).roundToInt()
    fun targetFatG(): Int = (currentWeightKg * 1.0f).roundToInt()
    fun targetCarbsG(stepsToday: Int): Int {
        val remainingKcal = (dailyTargetKcal(stepsToday) - targetProteinG() * 4 - targetFatG() * 9).coerceAtLeast(800)
        return remainingKcal / 4
    }

    fun suggestedKarvonenZone2(): Pair<Int, Int> {
        val maxHr = (208 - (0.7 * ageYears)).roundToInt()
        val hrr = (maxHr - restingBpm).coerceAtLeast(40)
        val z2Low = (restingBpm + hrr * 0.50).roundToInt()
        val z2High = (restingBpm + hrr * 0.62).roundToInt()
        return z2Low to z2High
    }

    fun activeModelName(): String = when (aiProvider) {
        AiProvider.GEMINI -> geminiModel
        AiProvider.GROQ -> groqModel
        AiProvider.OPENAI -> openAiModel
    }
}