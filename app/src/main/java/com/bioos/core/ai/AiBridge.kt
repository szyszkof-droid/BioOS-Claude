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

    suspend fun createSavedDishWithAiOrFallback(
        dishName: String,
        ingredientsText: String,
        explicitTotalGrams: Int?,
        dao: BioDao,
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String
    ): SavedDishEntity? = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.savedDishSystem, AiPrompts.savedDishPrompt(dishName, ingredientsText), forceJson = true)
        val parsedDish = res.getOrNull()?.let { AiParsers.parseSavedDish(it, dishName, ingredientsText, explicitTotalGrams) }
        if (parsedDish != null) {
            val id = dao.insertSavedDish(parsedDish)
            return@withContext parsedDish.copy(id = id)
        }

        return@withContext null      // bez AI albo bez kompletnych kcal/makro/wagi dania nie zapisujemy wymyślonych sum
    }

    suspend fun suggestSmartMealWithAi(
        remKcal: Int, remProt: Int, remCarbs: Int, remFat: Int,
        eatenTodayList: List<String>,
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String,
        policy: MealPolicy = MealPolicy.from(null)
    ): String? = withContext(Dispatchers.IO) {
        val prompt = AiPrompts.smartMealPrompt(
            eatenTodayList.joinToString(", ").ifBlank { "nic" }, remKcal, remProt, remCarbs, remFat
        )
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.smartMealSystem(policy.sharedMinutes), prompt, forceJson = false)
        return@withContext res.getOrNull()?.takeIf(policy::accepts)      // null = brak połączenia z AI; UI pokazuje komunikat i podpowiedź z Moich dań (liczoną w kodzie)
    }

    suspend fun generateFullDayMenuWithAi(
        targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int,
        isVegetarian: Boolean,
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String,
        policy: MealPolicy = MealPolicy.from(null)
    ): GeneratedFullDayMenu? = withContext(Dispatchers.IO) {
        val modeLabel = AiPrompts.fullDayMenuModeLabel(isVegetarian)
        val res = providers.callWithGroqBackup(
            provider, model, apiKey, backupGroqKey, AiPrompts.fullDayMenuSystem(modeLabel, policy.sharedMinutes),
            AiPrompts.fullDayMenuPrompt(modeLabel, targetKcal, targetProt, targetCarbs, targetFat), forceJson = true
        )
        val raw = res.getOrNull() ?: return@withContext null
        return@withContext AiParsers.parseFullDayMenu(raw, isVegetarian)?.takeIf(policy::accepts)      // pozycje bez kcal/makro są pomijane; brak kompletnych = null
    }

    suspend fun analyzeMealTextWithAiOrFallback(
        dayKey: String, mealText: String, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): NutritionLogEntity? = withContext(Dispatchers.IO) {
        val res = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, AiPrompts.mealTextSystem, AiPrompts.mealTextPrompt(mealText), forceJson = true)
        val raw = res.getOrNull() ?: return@withContext null
        return@withContext AiParsers.parseNutritionJsonOrNull(dayKey, mealText, raw)      // null = brak AI albo niepełne kcal/makro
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
            return@withContext Result.failure(IllegalStateException("Brak klucza API w Opcjach — bez AI nie ustalę kalorii ze zdjęcia."))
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
                    if (recalc != null) Result.success(recalc) else Result.failure(IllegalStateException("Nie udało się ustalić kalorii i makro ze zdjęcia (niepełna odpowiedź AI)."))
                } else {
                    Result.failure(IllegalStateException("Nierozpoznany JSON ze zdjecia: ${raw.take(70)}"))
                }
            },
            onFailure = { err -> Result.failure(err) }
        )
    }

    /**
     * Zwykłe wywołanie tekst → tekst na dostawcy i modelu z Ustawień (Kuchnia Live). Blokujące — wołać poza wątkiem głównym.
     * Pusta nazwa modelu i brak klucza to jawne błędy ([AiProviders]); nic nie jest zakładane na sztywno.
     */
    fun completeBlocking(
        provider: AiProvider, model: String, apiKey: String, backupGroqKey: String, system: String, prompt: String, forceJson: Boolean, options: TextOptions? = null
    ): Result<String> = providers.callWithGroqBackup(provider, model, apiKey, backupGroqKey, system, prompt, forceJson, options)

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

    /**
     * WSZYSTKIE zdjęcia sesji w JEDNYM zapytaniu (tabela rozdzielona między zdjęcia). Wynik = surowe sekcje (nazwy, wartości); parowanie i kontrolę liczby pozycji robi kod.
     * Zdjęcia trafiają do dostawcy wybranego w Ustawieniach wyłącznie po kliknięciu użytkownika.
     */
    suspend fun readLabelRowsFromPhotos(
        bitmaps: List<Bitmap>, provider: AiProvider, model: String, apiKey: String, backupGroqKey: String = ""
    ): Result<com.bioos.domain.products.LabelRowsResult> = withContext(Dispatchers.IO) {
        val key = apiKey.trim(); val backup = backupGroqKey.trim()
        if (key.isEmpty() && backup.isEmpty()) return@withContext Result.failure(IllegalStateException("Brak klucza API w Ustawieniach."))
        if (model.isBlank()) return@withContext Result.failure(IllegalStateException("Brak wybranego modelu AI w Ustawieniach (musi obsługiwać obraz)."))
        if (bitmaps.isEmpty()) return@withContext Result.failure(IllegalStateException("Brak zdjęć do wysłania."))
        val images = bitmaps.map { bmp ->
            val baos = ByteArrayOutputStream()
            scaleBitmap(bmp, 1600).compress(Bitmap.CompressFormat.JPEG, 88, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }
        val primary = if (key.isNotEmpty()) providers.callVisionMulti(provider, model, key, AiPrompts.labelMultiPhotoPrompt, images) else Result.failure(IllegalStateException("Brak klucza"))
        val res = if (primary.isSuccess) primary else if (backup.isNotEmpty()) providers.callGroqBackupVisionMulti(backup, AiPrompts.labelMultiPhotoPrompt, images) else primary
        res.fold(
            onSuccess = { raw -> com.bioos.domain.products.LabelRowsJson.parse(raw)?.let { Result.success(it) } ?: Result.failure(IllegalStateException("Nie udało się odczytać tabeli ze zdjęć — zrób zdjęcia bliżej i z nakładaniem albo wpisz liczby ręcznie.")) },
            onFailure = { Result.failure(it) }
        )
    }

    /**
     * Rozpoznawanie wielu produktów z jednego zdjęcia (Gemini / dostawca z Ustawień).
     * Model zwraca wyłącznie listę odczytanych nazw/części nazw, marek i widocznych gramatur z opakowań — bez wymyślania kalorii.
     * Dopasowanie każdego produktu do zweryfikowanej bazy wykonuje [com.bioos.data.products.MultiProductPhotoService] przez [com.bioos.data.dishes.StrictIngredientMatcher].
     */
    suspend fun detectProductsInPhoto(
        bitmap: Bitmap,
        hintText: String = "",
        provider: AiProvider,
        model: String,
        apiKey: String,
        backupGroqKey: String = ""
    ): Result<List<com.bioos.domain.products.DetectedPhotoItem>> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val backup = backupGroqKey.trim()
        if (key.isEmpty() && backup.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Brak klucza API w Ustawieniach — wklej klucz (np. Gemini), aby odczytywać produkty ze zdjęcia."))
        }
        if (model.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Brak wybranego modelu AI w Ustawieniach (wybierz model obsługujący obraz, np. Gemini)."))
        }

        val baos = ByteArrayOutputStream()
        scaleBitmap(bitmap, 1600).compress(Bitmap.CompressFormat.JPEG, 88, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val prompt = AiPrompts.multiProductPhotoPrompt(hintText)

        val primary = if (key.isNotEmpty()) providers.callVision(provider, model, key, prompt, b64)
        else Result.failure(IllegalStateException("Brak klucza"))
        val res = if (primary.isSuccess) primary else if (backup.isNotEmpty()) providers.callGroqBackupVision(backup, prompt, b64) else primary

        res.fold(
            onSuccess = { raw ->
                val items = com.bioos.domain.products.MultiProductPhotoParser.parseVisionJson(raw)
                if (items.isNotEmpty()) {
                    Result.success(items)
                } else {
                    Result.failure(IllegalStateException("Nie udało się rozpoznać produktów na zdjęciu — zrób zdjęcie bliżej opakowań albo dopisz nazwy ręcznie."))
                }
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
