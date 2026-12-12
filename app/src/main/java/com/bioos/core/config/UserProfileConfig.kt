package com.bioos.core.config

import com.bioos.domain.cardio.HrMaxFormula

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
    val modelLists: Map<AiProvider, List<String>> = emptyMap(),
    /** Modele głosowe (Live/Realtime) — osobna lista; czat tekstowy z niej NIE korzysta. Wybór na przyszły tryb głosowy (V2-4). */
    val voiceModelLists: Map<AiProvider, List<String>> = emptyMap(),
    val voiceModels: Map<AiProvider, String> = emptyMap(),
    /** „Model do przepisów” (import, tłumaczenie, propozycja) per dostawca; pusty = ten sam co czat. Wybór z listy modeli tekstowych dostawcy. */
    val recipeModels: Map<AiProvider, String> = emptyMap(),
    val lastHrTest: com.bioos.domain.cardio.HrTestResult? = null,
    val hrMaxFormula: HrMaxFormula? = null,
    val referenceZonesUseReserve: Boolean = true,
    val zone5AlertEnabled: Boolean = false,
    val cardioZone2PulseEnabled: Boolean = false,
    val zoneAlertDelaySeconds: Int = 5,
    val dietTrackingMode: com.bioos.domain.nutrition.DietTrackingMode = com.bioos.domain.nutrition.DietTrackingMode.DETAILED,
    val satietyLogRaw: String = "",
    val treadmillLogsRaw: String = "",
    val dailyStrengthCorrectorEnabled: Boolean = false,
    val maxStrengthSessionMinutes: Int = 75
) {
    fun recipeModelFor(provider: AiProvider): String = recipeModels[provider].orEmpty().trim().ifBlank { modelFor(provider) }
    fun recipeModelChoice(provider: AiProvider): String = recipeModels[provider].orEmpty()

    fun voiceModelsFor(provider: AiProvider): List<String> = voiceModelLists[provider].orEmpty()
    fun voiceModelFor(provider: AiProvider): String = voiceModels[provider].orEmpty()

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
