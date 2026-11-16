package com.bioos.core.config

enum class AiProvider(val displayName: String) {
    GEMINI("Google Gemini"),
    GROQ("Groq (Darmowy)"),
    OPENAI("OpenAI API")
}

/**
 * Ustawienia aplikacji (tętno, głos, AI). Dane osobowe (wiek, wzrost, waga, cel) są w profilu
 * (`UserProfile` w Room); kalorie i makro liczy `domain/nutrition` (DailyTargets + EnergyMath).
 *
 * [calorieAdjustmentKcal] to ręczne nadpisanie korekty kalorii; null = domyślna dla celu z profilu.
 */
data class UserProfileConfig(
    val restingBpm: Int = 64,
    val baselineRmssdMs: Float = 42.0f,
    val calorieAdjustmentKcal: Int? = null,
    val zone2MinBpm: Int = 110,
    val zone2MaxBpm: Int = 128,
    val strengthRestGateBpm: Int = 118,
    val hrAlertBpm: Int = 155,
    val voicePromptsEnabled: Boolean = true,
    val aiProvider: AiProvider = AiProvider.GROQ,
    val geminiModel: String = "gemini-3.8-flash",
    val groqModel: String = "meta-llama/llama-4-scout-17b-16e-instruct",
    val openAiModel: String = "gpt-6-luna"
) {
    fun activeModelName(): String = when (aiProvider) {
        AiProvider.GEMINI -> geminiModel
        AiProvider.GROQ -> groqModel
        AiProvider.OPENAI -> openAiModel
    }
}
