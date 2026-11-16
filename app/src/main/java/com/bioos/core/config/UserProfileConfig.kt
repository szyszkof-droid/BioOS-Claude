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
 * Nazwy modeli AI wpisuje użytkownik ([modelLists]); puste pole modelu = brak wyboru (aplikacja niczego nie zakłada).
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
    val geminiModel: String = "",
    val groqModel: String = "",
    val openAiModel: String = "",
    val modelLists: Map<AiProvider, List<String>> = emptyMap()
) {
    fun activeModelName(): String = modelFor(aiProvider)

    fun modelFor(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> geminiModel
        AiProvider.GROQ -> groqModel
        AiProvider.OPENAI -> openAiModel
    }

    fun modelsFor(provider: AiProvider): List<String> = modelLists[provider].orEmpty()

    fun withModel(provider: AiProvider, model: String): UserProfileConfig = when (provider) {
        AiProvider.GEMINI -> copy(geminiModel = model)
        AiProvider.GROQ -> copy(groqModel = model)
        AiProvider.OPENAI -> copy(openAiModel = model)
    }
}
