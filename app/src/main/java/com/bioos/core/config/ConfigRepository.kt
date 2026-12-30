package com.bioos.core.config

import android.content.Context
import com.bioos.data.db.BioDao
import com.bioos.data.db.PendingTrainerReset
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.strength.ExerciseRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val KEY_CALORIE_ADJ = "calorie_adj_kcal"
private const val RESET_INTENT = "trainer_reset_pending"
private const val RESET_APPLIED = "trainer_reset_applied"
private const val KEY_FAVORITES_V1 = "favorite_exercises_v1"
private const val KEY_FAVORITES_V2 = "favorite_exercise_keys_v2"

class ConfigRepository internal constructor(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(kotlin.run {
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
    })

    private val defaultFavoriteKeys = setOf("bench_db", "squat_bb", "row_bb", "ohp_bb")
    val customExerciseLibrary = CustomExerciseLibrary(prefs)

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
        val selected = runCatching { AiProvider.valueOf(providerName) }.getOrDefault(AiProvider.GROQ)
        val provider = configuredProvider(selected) { getApiKey(it).isNotBlank() }
        // modele tekstowe i głosowe są rozdzielone; stare wpisy głosowe z listy tekstowej przechodzą na listę głosową
        val splits = AiProvider.entries.associateWith { p ->
            AiModelList.split(
                text = AiModelList.migrate(prefs.getString(modelListKey(p), null), prefs.getString(modelKey(p), null)),
                selectedText = prefs.getString(modelKey(p), "") ?: "",
                storedVoice = prefs.getString(voiceListKey(p), null)?.let { AiModelList.decode(it) }
            )
        }
        return UserProfileConfig(
            lastHrTest = prefs.getString("hr_test_protocol", null)?.let { protocol ->
                runCatching { com.bioos.domain.cardio.HrTestResult(prefs.getInt("hr_test_peak", 0),
                    com.bioos.domain.cardio.HrTestProtocol.valueOf(protocol), java.time.LocalDate.ofEpochDay(prefs.getLong("hr_test_day", 0)),
                    prefs.getBoolean("hr_test_from_strap", false)) }.getOrNull()
            },
            hrMaxFormula = com.bioos.domain.cardio.HrMaxFormula.entries.find { it.name == prefs.getString("hr_max_formula", null) },
            zone5AlertEnabled = prefs.getBoolean("zone5_alert", false),
            cardioZone2PulseEnabled = prefs.getBoolean("zone2_pulse", false),
            zoneAlertDelaySeconds = prefs.getInt("zone_alert_delay", 5).takeIf { it in listOf(5, 10, 15) } ?: 5,
            dietTrackingMode = runCatching {
                com.bioos.domain.nutrition.DietTrackingMode.valueOf(prefs.getString("diet_tracking_mode", "DETAILED") ?: "DETAILED")
            }.getOrDefault(com.bioos.domain.nutrition.DietTrackingMode.DETAILED),
            satietyLogRaw = prefs.getString("satiety_log_raw", "").orEmpty(),
            treadmillLogsRaw = prefs.getString("treadmill_logs_raw", "").orEmpty(),
            dailyStrengthCorrectorEnabled = prefs.getBoolean("daily_strength_corrector", false),
            maxStrengthSessionMinutes = prefs.getInt("max_strength_session_min", 75).takeIf { it in com.bioos.domain.strength.SessionTimeEstimator.ALLOWED_LIMITS } ?: 75,
            referenceZonesUseReserve = prefs.getBoolean("zones_use_reserve", true),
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
    @Synchronized
    fun clearLegacyProfileKeys() {
        prefs.edit()
            .remove("height_cm").remove("age_years")
            .remove("current_weight_kg").remove("target_weight_kg")
            .remove(KEY_CALORIE_ADJ)
            .apply()
        _config.value = _config.value.copy(calorieAdjustmentKcal = null)
    }

    private fun formatKg(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()

    // A preference intent is cheap to check on startup and alone never authorizes a reset.
    internal val resetInterrupted get() = prefs.contains(RESET_INTENT)

    @Synchronized
    internal fun prepareReset(reset: PendingTrainerReset) {
        check(!resetInterrupted)
        check(prefs.edit().putString(RESET_INTENT, reset.operation).commit()) {
            "Nie udało się przygotować ustawień. Reset nie rozpoczął się."
        }
    }

    @Synchronized
    internal fun commitReset(reset: PendingTrainerReset) {
        check(prefs.getString(RESET_INTENT, null) == reset.operation)
        if (prefs.getString(RESET_APPLIED, null) == reset.operation) return
        val current = _config.value
        val next = current.copy(
            calorieAdjustmentKcal = null,
            zone2MinBpm = reset.zoneMin ?: current.zone2MinBpm,
            zone2MaxBpm = reset.zoneMax ?: current.zone2MaxBpm
        )
        val durable = prefs.edit().remove(KEY_CALORIE_ADJ)
            .putInt("zone2_min_bpm", next.zone2MinBpm)
            .putInt("zone2_max_bpm", next.zone2MaxBpm)
            .putString(RESET_APPLIED, reset.operation).commit()
        if (durable) _config.value = next
        // commit(false) can still change the in-memory preference map.
        if (!durable) {
            prefs.edit().remove(RESET_APPLIED).apply()
            error("Nie udało się utrwalić ustawień po resecie. Ponów po zwolnieniu miejsca.")
        }
    }

    /** Resume committed work under the fence. Never delete history twice. */
    internal suspend fun recoverReset(dao: BioDao, refresh: suspend () -> Unit = {}) {
        val token = prefs.getString(RESET_INTENT, null) ?: return
        val reset = dao.pendingReset()
        if (reset != null) {
            check(reset.operation == token)
            commitReset(reset)
            dao.finishReset(token)
        }
        // The SQL receipt may already have been removed by a previous attempt.
        // Without either receipt SQL never committed, so keep the live draft and plan.
        val applied = prefs.getString(RESET_APPLIED, null) == token
        if (applied) refresh()
        if (!prefs.edit().remove(RESET_INTENT).remove(RESET_APPLIED).commit()) {
            // SharedPreferences can publish to memory even when flushing to disk fails.
            prefs.edit().putString(RESET_INTENT, token).apply {
                if (applied) putString(RESET_APPLIED, token)
            }.apply()
            error("Nie udało się zakończyć resetu.")
        }
    }

    /** Check-in persists only its own preference before acknowledging the operation in Room. */
    @Synchronized
    fun commitCheckInOffsetIfCurrent(expected: Int?, kcal: Int) {
        check(_config.value.calorieAdjustmentKcal == expected) { "Ustawienie kalorii zmieniło się przed zapisem." }
        commitCheckInOffset(kcal)
    }

    @Synchronized
    fun commitCheckInOffset(kcal: Int) {
        check(!resetInterrupted) { "Trwa reset historii. Ponów zmianę po jego zakończeniu." }
        check(prefs.edit().putInt(KEY_CALORIE_ADJ, kcal).commit()) { "Nie udało się utrwalić korekty." }
        _config.value = _config.value.copy(calorieAdjustmentKcal = kcal)
    }

    @Synchronized
    fun updateConfig(newConfig: UserProfileConfig) {
        check(!resetInterrupted) { "Trwa reset historii. Ponów zmianę po jego zakończeniu." }
        val editor = prefs.edit()
        newConfig.calorieAdjustmentKcal
            ?.let { editor.putInt(KEY_CALORIE_ADJ, it) }
            ?: editor.remove(KEY_CALORIE_ADJ)
        editor
            .putString("hr_test_protocol", newConfig.lastHrTest?.protocol?.name)
            .putInt("hr_test_peak", newConfig.lastHrTest?.peak ?: 0)
            .putLong("hr_test_day", newConfig.lastHrTest?.date?.toEpochDay() ?: 0L)
            .putBoolean("hr_test_from_strap", newConfig.lastHrTest?.fromStrap == true)
            .putString("hr_max_formula", newConfig.hrMaxFormula?.name)
            .putBoolean("zone5_alert", newConfig.zone5AlertEnabled)
            .putBoolean("zone2_pulse", newConfig.cardioZone2PulseEnabled)
            .putInt("zone_alert_delay", newConfig.zoneAlertDelaySeconds)
            .putString("diet_tracking_mode", newConfig.dietTrackingMode.name)
            .putString("satiety_log_raw", newConfig.satietyLogRaw)
            .putString("treadmill_logs_raw", newConfig.treadmillLogsRaw)
            .putBoolean("daily_strength_corrector", newConfig.dailyStrengthCorrectorEnabled)
            .putInt("max_strength_session_min", newConfig.maxStrengthSessionMinutes)
            .putBoolean("zones_use_reserve", newConfig.referenceZonesUseReserve)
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

    private fun apiKeyPref(provider: AiProvider) = when (provider) {
            AiProvider.GEMINI -> "api_key_gemini"
            AiProvider.GROQ -> "api_key_groq"
            AiProvider.OPENAI -> "api_key_openai"
    }

    fun getApiKey(provider: AiProvider): String = prefs.getString(apiKeyPref(provider), "").orEmpty()

    private fun configuredProvider(selected: AiProvider, hasKey: (AiProvider) -> Boolean): AiProvider =
        if (hasKey(selected)) selected else AiProvider.entries.singleOrNull(hasKey) ?: selected

    fun saveApiKey(provider: AiProvider, value: String) {
        val clean = com.bioos.core.ai.ApiKeyCheck.clean(value)
        val current = _config.value
        val active = configuredProvider(current.aiProvider) { if (it == provider) clean.isNotEmpty() else getApiKey(it).isNotBlank() }
        prefs.edit().apply {
            if (clean.isEmpty()) remove(apiKeyPref(provider)) else putString(apiKeyPref(provider), clean)
            putString("ai_provider", active.name)
        }.apply()
        if (active != current.aiProvider) _config.value = current.copy(aiProvider = active)
    }

    fun saveModelList(provider: AiProvider, list: List<String>, selection: String, voice: Boolean = false) {
        val current = _config.value
        val model = AiModelList.normalizeSelection(selection, list)
        val next = if (voice) {
            current.copy(voiceModelLists = current.voiceModelLists + (provider to list), voiceModels = current.voiceModels + (provider to model))
        } else {
            val recipe = current.recipeModelChoice(provider).takeIf { it in list }.orEmpty()
            current.withModel(provider, model).copy(modelLists = current.modelLists + (provider to list), recipeModels = current.recipeModels + (provider to recipe))
        }
        updateConfig(next)
    }
}
