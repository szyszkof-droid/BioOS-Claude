package com.bioos.core.config

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.strength.ExerciseRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val KEY_CALORIE_ADJ = "calorie_adj_kcal"
private const val KEY_FAVORITES_V1 = "favorite_exercises_v1"
private const val KEY_FAVORITES_V2 = "favorite_exercise_keys_v2"

class ConfigRepository(context: Context) {

    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "biogem_pro_vault_v3",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val defaultFavoriteKeys = setOf("bench_db", "squat_bb", "row_bb", "ohp_bb")

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<UserProfileConfig> = _config.asStateFlow()

    /** Ulubione jako KLUCZE ćwiczeń (stałe ID z katalogu albo "custom:nazwa"), nie nazwy. */
    private val _favoriteExercises = MutableStateFlow(loadFavorites())
    val favoriteExercises: StateFlow<Set<String>> = _favoriteExercises.asStateFlow()

    private fun loadFavorites(): Set<String> {
        prefs.getString(KEY_FAVORITES_V2, null)?.let { raw ->
            return raw.split("||").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }
        // Migracja z v1 (zapis po nazwach): nazwy z katalogu → ID, reszta zostaje jako ćwiczenia własne.
        val legacy = prefs.getString(KEY_FAVORITES_V1, null)
            ?: return defaultFavoriteKeys
        val migrated = legacy.split("||").map { it.trim() }.filter { it.isNotEmpty() }
            .map { ExerciseRef.fromName(it).key }.toSet()
        prefs.edit().putString(KEY_FAVORITES_V2, migrated.joinToString("||")).apply()
        return migrated
    }

    /** Przełącza ulubione dla ćwiczenia ([ExerciseRef.key]). */
    fun toggleFavoriteExercise(key: String) {
        val clean = key.trim()
        if (clean.isEmpty() || clean == "custom:") return
        val current = _favoriteExercises.value.toMutableSet()
        if (!current.remove(clean)) current.add(clean)
        prefs.edit().putString(KEY_FAVORITES_V2, current.joinToString("||")).apply()
        _favoriteExercises.value = current
    }

    private fun loadConfig(): UserProfileConfig {
        val providerName = prefs.getString("ai_provider", AiProvider.GROQ.name) ?: AiProvider.GROQ.name
        val provider = runCatching { AiProvider.valueOf(providerName) }.getOrDefault(AiProvider.GROQ)
        // modele tekstowe i głosowe są rozdzielone; stare wpisy głosowe z listy tekstowej przechodzą na listę głosową
        val splits = AiProvider.entries.associateWith { p ->
            AiModelList.split(
                text = AiModelList.migrate(prefs.getString(modelListKey(p), null), prefs.getString(modelKey(p), null)),
                selectedText = prefs.getString(modelKey(p), "") ?: "",
                storedVoice = prefs.getString(voiceListKey(p), null)?.let { AiModelList.decode(it) }
            )
        }
        return UserProfileConfig(
            restingBpm = prefs.getInt("resting_bpm", 64),
            baselineRmssdMs = prefs.getFloat("baseline_rmssd_ms", 42.0f),
            calorieAdjustmentKcal = if (prefs.contains(KEY_CALORIE_ADJ)) prefs.getInt(KEY_CALORIE_ADJ, 0) else null,
            zone2MinBpm = prefs.getInt("zone2_min_bpm", 110),
            zone2MaxBpm = prefs.getInt("zone2_max_bpm", 128),
            strengthRestGateBpm = prefs.getInt("strength_rest_gate_bpm", 118),
            hrAlertBpm = prefs.getInt("hr_alert_bpm", 155),
            voicePromptsEnabled = prefs.getBoolean("voice_prompts", true),
            aiProvider = provider,
            geminiModel = splits.getValue(AiProvider.GEMINI).selectedText,
            groqModel = splits.getValue(AiProvider.GROQ).selectedText,
            openAiModel = splits.getValue(AiProvider.OPENAI).selectedText,
            modelLists = splits.mapValues { it.value.text },
            voiceModelLists = splits.mapValues { it.value.voice },
            voiceModels = AiProvider.entries.associateWith { p ->
                (prefs.getString(voiceKey(p), "") ?: "").let { if (it in splits.getValue(p).voice) it else "" }
            },
            recipeModels = AiProvider.entries.associateWith { p ->
                (prefs.getString(recipeKey(p), "") ?: "").let { if (it in splits.getValue(p).text) it else "" }
            }
        )
    }

    private fun modelKey(p: AiProvider) = when (p) {
        AiProvider.GEMINI -> "gemini_model"
        AiProvider.GROQ -> "groq_model"
        AiProvider.OPENAI -> "openai_model"
    }

    private fun modelListKey(p: AiProvider) = "ai_models_${p.name.lowercase()}"
    private fun voiceListKey(p: AiProvider) = "ai_voice_models_${p.name.lowercase()}"
    private fun voiceKey(p: AiProvider) = "ai_voice_model_${p.name.lowercase()}"
    private fun recipeKey(p: AiProvider) = "ai_recipe_model_${p.name.lowercase()}"

    /**
     * Podpowiedzi z poprzedniej wersji (dane osobowe zapisane kiedyś w ustawieniach) — TYLKO jeśli
     * użytkownik faktycznie je kiedyś zapisał. Brak klucza = brak podpowiedzi (żadnych ukrytych domyślnych).
     * Wynik trafia do formularza onboardingu jako wartości do potwierdzenia.
     */
    fun legacyProfileHints(): ProfileDraft {
        fun int(key: String) = if (prefs.contains(key)) prefs.getInt(key, 0).toString() else ""
        fun float(key: String) = if (prefs.contains(key)) formatKg(prefs.getFloat(key, 0f)) else ""
        return ProfileDraft(
            age = int("age_years"),
            height = int("height_cm"),
            weight = float("current_weight_kg"),
            targetWeight = float("target_weight_kg")
        )
    }

    /** Po zapisaniu profilu stare klucze są zbędne (źródłem prawdy jest Room); usuwamy też stare nadpisanie kalorii. */
    fun clearLegacyProfileKeys() {
        prefs.edit()
            .remove("height_cm").remove("age_years")
            .remove("current_weight_kg").remove("target_weight_kg")
            .remove(KEY_CALORIE_ADJ)
            .apply()
        _config.value = _config.value.copy(calorieAdjustmentKcal = null)
    }

    private fun formatKg(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()

    fun updateConfig(newConfig: UserProfileConfig) {
        val editor = prefs.edit()
        newConfig.calorieAdjustmentKcal
            ?.let { editor.putInt(KEY_CALORIE_ADJ, it) }
            ?: editor.remove(KEY_CALORIE_ADJ)
        editor
            .putInt("resting_bpm", newConfig.restingBpm)
            .putFloat("baseline_rmssd_ms", newConfig.baselineRmssdMs)
            .putInt("zone2_min_bpm", newConfig.zone2MinBpm)
            .putInt("zone2_max_bpm", newConfig.zone2MaxBpm)
            .putInt("strength_rest_gate_bpm", newConfig.strengthRestGateBpm)
            .putInt("hr_alert_bpm", newConfig.hrAlertBpm)
            .putBoolean("voice_prompts", newConfig.voicePromptsEnabled)
            .remove("snore_threshold_dbfs") // pozostałość po usuniętym SleepLab
            .remove("tapo_ip") // pozostałości po usuniętym module Tapo (w tym hasło kamery)
            .remove("tapo_user")
            .remove("tapo_pass")
            .putString("ai_provider", newConfig.aiProvider.name)
            .putString("gemini_model", newConfig.geminiModel.trim())
            .putString("groq_model", newConfig.groqModel.trim())
            .putString("openai_model", newConfig.openAiModel.trim())
        AiProvider.entries.forEach { p ->
            editor.putString(modelListKey(p), AiModelList.encode(newConfig.modelsFor(p)))
            editor.putString(voiceListKey(p), AiModelList.encode(newConfig.voiceModelsFor(p)))
            editor.putString(voiceKey(p), newConfig.voiceModelFor(p))
            editor.putString(recipeKey(p), newConfig.recipeModelChoice(p))
        }
        editor.apply()
        _config.value = newConfig
    }

    fun getApiKey(provider: AiProvider): String {
        val key = when (provider) {
            AiProvider.GEMINI -> "api_key_gemini"
            AiProvider.GROQ -> "api_key_groq"
            AiProvider.OPENAI -> "api_key_openai"
        }
        return prefs.getString(key, "") ?: ""
    }

    fun saveApiKey(provider: AiProvider, value: String) {
        val key = when (provider) {
            AiProvider.GEMINI -> "api_key_gemini"
            AiProvider.GROQ -> "api_key_groq"
            AiProvider.OPENAI -> "api_key_openai"
        }
        prefs.edit().putString(key, com.bioos.core.ai.ApiKeyCheck.clean(value)).apply()
    }
}