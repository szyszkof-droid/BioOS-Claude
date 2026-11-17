package com.bioos.core.ai

import android.graphics.Bitmap
import android.util.Base64
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.nutrition.EstimateSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Fasada warstwy AI: składa prompty ([AiPrompts]), wywołuje dostawców ([AiProviders]), parsuje odpowiedzi ([AiParsers]) i — gdy AI
 * zawiedzie — używa szacunków offline ([OfflineMeals]). Payload dla trenera: [AiPayloadBuilder].
 *
 * Zasada: LLM nie liczy makro z głowy jako „prawdy”. Wartości odżywcze z modelu są SZACUNKIEM do potwierdzenia przez użytkownika.
 */
class AiBridge(private val providers: AiProviders = AiProviders()) {

    companion object {
        /** Fasada, która bierze nazwę modelu Groq (dla zapasowego klucza) z bieżących ustawień użytkownika. */
        fun create(configRepo: ConfigRepository) = AiBridge(AiProviders { configRepo.config.value.groqModel })
    }

    /** Prowadzi rozmowę w TYM SAMYM wątku czatu (pamięta wszystkie wcześniejsze wiadomości nawet po godzinach przerwy). */
    suspend fun continuePersistentVoiceChat(
        chatHistory: List<com.bioos.sensors.PersistentChatMessage>,
        newUserMessage: String,
        goal: ChatGoalContext,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): String = withContext(Dispatchers.IO) {
        val sys = AiPrompts.chatSystem(goal.goalLabel, goal.targetKcal, goal.targetProteinG)
        val historyText = chatHistory.takeLast(16).joinToString("\n") { msg ->
            val who = if (msg.role == "user") "Użytkownik" else "Asystent"
            "$who: ${msg.content}"
        }
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, AiPrompts.chatPrompt(historyText, newUserMessage), forceJson = false)
        return@withContext res.getOrElse { "Przepraszam, wystąpił chwilowy błąd połączenia z AI." }
    }

    /** Wyciąga z całego wątku czatu WSZYSTKIE posiłki z dnia (lista wpisów do hurtowego zapisu). */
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

        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.allDayMealsSystem, AiPrompts.allDayMealsPrompt(userTranscript), forceJson = true)
        val list = res.getOrNull()?.let { AiParsers.parseMealsArray(dayKey, it) }
        if (!list.isNullOrEmpty()) return@withContext list
        return@withContext listOf(OfflineMeals.parseMealOfflineFallback(dayKey, userTranscript))
    }

    /** Analiza całego zapisu rozmowy z kuchni po słowach „to wszystko” (wycina rozmowy poboczne, usuwa powtórzenia, szacuje makro i wagę). */
    suspend fun extractCookingSessionWithAi(
        rawTranscript: String,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): KitchenExtractionResult = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.cookingSessionSystem, AiPrompts.cookingSessionPrompt(rawTranscript), forceJson = true)
        res.getOrNull()?.let { AiParsers.parseKitchenExtraction(it, rawTranscript) }?.let { return@withContext it }

        val (fallbackLog, estGrams) = OfflineMeals.parseMealAndWeightOffline("kitchen", rawTranscript)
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
            omega3Mg = fallbackLog.omega3Mg,
            estimateSource = EstimateSource.OFFLINE
        )
    }

    /** Wklejony przepis → kroki do czytania na głos (krok 1 = wszystkie składniki naraz). Bez AI: podział offline. */
    suspend fun prepareRecipeStepsWithAi(
        rawRecipe: String,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): List<String> = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.recipeStepsSystem, AiPrompts.recipeStepsPrompt(rawRecipe), forceJson = true)
        val raw = res.getOrNull() ?: return@withContext OfflineMeals.splitRecipeTextIntoStepsOffline(rawRecipe)
        return@withContext AiParsers.parseRecipeSteps(raw)?.takeIf { it.isNotEmpty() } ?: OfflineMeals.splitRecipeTextIntoStepsOffline(rawRecipe)
    }

    /** „Testuj połączenie”: proste zapytanie TEKSTOWE do wybranego modelu tekstowego. Raport mówi jasno: działa / klucz / model / limit / sieć. */
    suspend fun testConnection(provider: AiProvider, model: String, apiKey: String): TestReport = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyCheck.clean(apiKey)
        fun cfg(msg: String) = ConnectionTest.fromError(AiError(AiErrorKind.CONFIG, msg, msg))
        if (cleanKey.isEmpty()) return@withContext cfg("Wklej najpierw klucz API dla ${provider.displayName}.")
        if (model.isBlank()) return@withContext cfg("Wybierz najpierw model tekstowy dla ${provider.displayName} (Ustawienia → Modele tekstowe).")
        val t0 = System.currentTimeMillis()
        val res = providers.callProviderText(provider, model.trim(), cleanKey, AiPrompts.TEST_INSTRUCTIONS, AiPrompts.TEST_PROMPT, forceJson = false)
        val elapsedMs = System.currentTimeMillis() - t0
        res.fold(
            onSuccess = { ConnectionTest.ok(provider, model.trim(), elapsedMs, it) },
            onFailure = { ConnectionTest.fromError(AiErrorClassifier.classify(it, provider, model.trim())) }
        )
    }

    /** Pobiera z konta listę modeli i filtruje do modeli zwykłego czatu tekstowego. */
    suspend fun fetchModels(provider: AiProvider, apiKey: String): Result<ModelCatalog.Fetched> = withContext(Dispatchers.IO) {
        if (ApiKeyCheck.clean(apiKey).isEmpty()) return@withContext Result.failure(com.bioos.domain.kitchen.AiConfigException("Wklej najpierw klucz API dla ${provider.displayName}."))
        providers.listModels(provider, apiKey).mapCatching { ModelCatalog.parse(provider, it) }
    }

    suspend fun sendApprovedPayload(
        provider: AiProvider, model: String, apiKey: String, userQuestion: String, approvedJsonPreview: String, backupGroqKey: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        return@withContext providers.callWithGroqBackup(
            provider, model, apiKey, backupGroqKey, AiPrompts.APPROVED_PAYLOAD_INSTRUCTIONS, AiPrompts.approvedPayloadPrompt(approvedJsonPreview, userQuestion), forceJson = false
        )
    }

    /**
     * Dwukierunkowy Asystent Kuchenny Live (wolne ręce): czytanie przepisów krok po kroku, dodawanie składników do garnka,
     * zapis dania pod nazwą i jedzenie kombinacji. Wartości odżywcze z modelu to szacunki.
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

        // 1. Szybka nawigacja głosowa po aktywnym przepisie + komenda zamknięcia przepisu
        if (currentRecipeSteps.isNotEmpty()) {
            if (listOf("zamknij przepis", "koniec przepisu", "wyczyść przepis", "wyczysc przepis", "anuluj przepis").any { it in lower }) {
                return@withContext KitchenTurnOutcome("Przepis zamknięty. Powrót do zwykłego nasłuchu w kuchni.", currentPotIngredients, emptyList(), 0)
            }
            if (listOf("co dalej", "dalej", "następny krok", "nastepny krok", "przygotowałem", "przygotowałam", "przygotowalem", "gotowe", "zrobiłem", "zrobiłam", "zrobilem", "kolejny krok").any { it in lower }) {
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

        // 2. Pełna analiza intencji kuchennej przez AI
        val existingJson = JSONArray()
        existingLogs.forEach { existingJson.put(JSONObject().put("id", it.id).put("name", it.mealDescription).put("kcal", it.calories)) }
        val dishesJson = JSONArray()
        savedDishes.forEach { dishesJson.put(JSONObject().put("id", it.id).put("name", it.dishName).put("totalGrams", it.totalWeightGrams).put("kcal", it.totalCalories)) }

        val sys = AiPrompts.kitchenAssistantSystem(currentPotIngredients.joinToString(", ").ifBlank { "pusty" }, dishesJson, existingJson)
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, sys, AiPrompts.kitchenAssistantPrompt(userSpeech), forceJson = true)
        val raw = res.getOrNull()

        if (raw != null) {
            val outcome = runCatching {
                val j = AiParsers.extractJsonObject(raw)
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
                        val totG = AiParsers.extractNum(j, "totalWeightGrams", 500.0).roundToInt().coerceAtLeast(50)
                        val parsed = AiParsers.parseNutritionJsonOrNull(dayKey, dName, raw) ?: error("Brak pol")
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
                                totalSeleniumMcg = parsed.seleniumMcg,
                                estimateSource = EstimateSource.AI, estimateConfirmed = false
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
                        val parsed = AiParsers.parseNutritionJsonOrNull(dayKey, userSpeech, raw) ?: error("Brak pol")
                        val old = existingLogs.firstOrNull { it.id == targetId }
                        if (old != null) {
                            dao.updateNutritionLog(parsed.copy(id = old.id, dayKey = old.dayKey, timestampMs = old.timestampMs, needsAiSync = false))
                        } else {
                            dao.insertNutritionLog(parsed)
                        }
                        KitchenTurnOutcome(spoken, currentPotIngredients, currentRecipeSteps, currentStepIdx)
                    }
                    else -> {
                        val parsed = AiParsers.parseNutritionJsonOrNull(dayKey, userSpeech, raw) ?: error("Brak pol")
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
        val fallbackLog = OfflineMeals.parseMealOfflineFallback(dayKey, userSpeech)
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
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.savedDishSystem, AiPrompts.savedDishPrompt(dishName, ingredientsText), forceJson = true)
        val parsedDish = res.getOrNull()?.let { AiParsers.parseSavedDish(it, dishName, ingredientsText, explicitTotalGrams) }
        if (parsedDish != null) {
            val id = dao.insertSavedDish(parsedDish)
            return@withContext parsedDish.copy(id = id)
        }

        val (fallbackLog, estGrams) = OfflineMeals.parseMealAndWeightOffline("dish", ingredientsText)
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
            totalSeleniumMcg = fallbackLog.seleniumMcg,
            estimateSource = EstimateSource.OFFLINE, estimateConfirmed = false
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
        val prompt = AiPrompts.smartMealPrompt(
            eatenTodayList.joinToString(", ").ifBlank { "nic" }, remKcal, remProt, remCarbs, remFat, remPotMg, remMagMg, remZincMg, remSelMcg
        )
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.SMART_MEAL_SYSTEM, prompt, forceJson = false)
        return@withContext res.getOrElse {
            OfflineMeals.suggestPolishStoreMealOffline(remKcal, remProt, remCarbs, remPotMg, remMagMg, remZincMg, remSelMcg)
        }
    }

    suspend fun generateFullDayMenuWithAi(
        targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int,
        isVegetarian: Boolean,
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String
    ): GeneratedFullDayMenu = withContext(Dispatchers.IO) {
        val modeLabel = AiPrompts.fullDayMenuModeLabel(isVegetarian)
        val res = providers.callWithGroqBackup(
            provider, model, apiKey, backupGroqKey, AiPrompts.fullDayMenuSystem(modeLabel),
            AiPrompts.fullDayMenuPrompt(modeLabel, targetKcal, targetProt, targetCarbs, targetFat), forceJson = true
        )
        val raw = res.getOrNull() ?: return@withContext OfflineMeals.buildOfflineFullDayMenu(targetKcal, isVegetarian)
        return@withContext AiParsers.parseFullDayMenu(raw, isVegetarian) ?: OfflineMeals.buildOfflineFullDayMenu(targetKcal, isVegetarian)
    }

    suspend fun analyzeMealTextWithAiOrFallback(
        dayKey: String, mealText: String, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): NutritionLogEntity = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.mealTextSystem, AiPrompts.mealTextPrompt(mealText), forceJson = true)
        val raw = res.getOrNull() ?: return@withContext OfflineMeals.parseMealOfflineFallback(dayKey, mealText)
        return@withContext AiParsers.parseNutritionJsonOrNull(dayKey, mealText, raw) ?: OfflineMeals.parseMealOfflineFallback(dayKey, mealText)
    }

    suspend fun recalculateExistingMealWithAi(
        existing: NutritionLogEntity, provider: AiProvider, model: String, apiKey: String, dao: BioDao, backupGroqKey: String = ""
    ): Result<NutritionLogEntity> = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.recalculateMealSystem, AiPrompts.mealTextPrompt(existing.mealDescription), forceJson = true)
        return@withContext res.mapCatching { raw ->
            val parsed = AiParsers.parseNutritionJsonOrNull(existing.dayKey, existing.mealDescription, raw)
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
            if (portionHint.isNotEmpty()) return@withContext Result.success(OfflineMeals.parseMealOfflineFallback(dayKey, portionHint))
            return@withContext Result.failure(IllegalStateException("Brak klucza API w Opcjach."))
        }

        val scaled = scaleBitmap(bitmap, 1024)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val prompt = AiPrompts.mealPhotoPrompt(portionHint)

        val primaryRes = if (cleanKey.isNotEmpty()) providers.callVision(provider, model, cleanKey, prompt, b64)
        else Result.failure(IllegalStateException("Brak klucza"))

        val finalRes = if (primaryRes.isSuccess) primaryRes else if (cleanBackup.isNotEmpty()) {
            providers.callGroqBackupVision(cleanBackup, prompt, b64)
        } else primaryRes

        return@withContext finalRes.fold(
            onSuccess = { raw ->
                val parsed = AiParsers.parseNutritionJsonOrNull(dayKey, portionHint, raw)
                if (parsed != null && parsed.calories > 0) {
                    Result.success(parsed)
                } else if (parsed != null && parsed.calories == 0 && parsed.mealDescription.isNotBlank()) {
                    val recalc = analyzeMealTextWithAiOrFallback(dayKey, parsed.mealDescription, provider, model, cleanKey, cleanBackup)
                    Result.success(recalc)
                } else if (portionHint.isNotEmpty()) {
                    Result.success(OfflineMeals.parseMealOfflineFallback(dayKey, portionHint))
                } else {
                    Result.failure(IllegalStateException("Nierozpoznany JSON ze zdjecia: ${raw.take(70)}"))
                }
            },
            onFailure = { err ->
                if (portionHint.isNotEmpty()) Result.success(OfflineMeals.parseMealOfflineFallback(dayKey, portionHint))
                else Result.failure(err)
            }
        )
    }

    /**
     * Zwykłe wywołanie tekst → tekst na dostawcy i modelu z Ustawień (Kuchnia Live). Blokujące — wołać poza wątkiem głównym.
     * Pusta nazwa modelu i brak klucza to jawne błędy ([AiProviders]); nic nie jest zakładane na sztywno.
     */
    fun completeBlocking(
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String, system: String, prompt: String, forceJson: Boolean
    ): Result<String> = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, system, prompt, forceJson)

    /**
     * Odczyt tabeli wartości odżywczych z ZDJĘCIA ETYKIETY (V2-1). Zdjęcie trafia do dostawcy wybranego w Ustawieniach (jak zdjęcie posiłku).
     * Wynik to tylko propozycja do formularza — użytkownik musi potwierdzić liczby, zanim produkt zostanie zapisany.
     */
    suspend fun readLabelFromPhoto(
        bitmap: Bitmap, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): Result<com.bioos.domain.products.LabelPhotoResult> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val backup = backupGroqKey.trim()
        if (key.isEmpty() && backup.isEmpty()) return@withContext Result.failure(IllegalStateException("Brak klucza API w Ustawieniach."))
        if (model.isBlank()) return@withContext Result.failure(IllegalStateException("Brak wybranego modelu AI w Ustawieniach (musi obsługiwać obraz)."))

        val baos = ByteArrayOutputStream()
        scaleBitmap(bitmap, 1600).compress(Bitmap.CompressFormat.JPEG, 88, baos) // etykieta ma drobny druk — wyższa rozdzielczość niż posiłek
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val primary = if (key.isNotEmpty()) providers.callVision(provider, model, key, AiPrompts.labelPhotoPrompt, b64)
        else Result.failure(IllegalStateException("Brak klucza"))
        val res = if (primary.isSuccess) primary else if (backup.isNotEmpty()) providers.callGroqBackupVision(backup, AiPrompts.labelPhotoPrompt, b64) else primary

        res.fold(
            onSuccess = { raw ->
                com.bioos.domain.products.LabelJson.parse(raw)?.let { Result.success(it) }
                    ?: Result.failure(IllegalStateException("Nie udało się odczytać tabeli z etykiety — zrób zdjęcie bliżej i w dobrym świetle albo wpisz liczby ręcznie."))
            },
            onFailure = { Result.failure(it) }
        )
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        if (src.width <= maxDim && src.height <= maxDim) return src
        val ratio = src.width.toFloat() / src.height.toFloat()
        val (nw, nh) = if (src.width > src.height) maxDim to (maxDim / ratio).toInt() else (maxDim * ratio).toInt() to maxDim
        return Bitmap.createScaledBitmap(src, nw.coerceAtLeast(1), nh.coerceAtLeast(1), true)
    }
}
