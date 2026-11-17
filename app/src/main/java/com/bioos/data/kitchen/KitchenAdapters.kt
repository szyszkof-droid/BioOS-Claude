package com.bioos.data.kitchen

import com.bioos.core.ai.AiBridge
import com.bioos.core.ai.AiClassifiedException
import com.bioos.core.ai.AiErrorClassifier
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDao
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishSpec
import com.bioos.data.dishes.LogMealResult
import com.bioos.data.dishes.SaveDishResult
import com.bioos.data.products.AdoptResult
import com.bioos.data.products.OnlineResult
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductSearchService
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.AiConfigCheck
import com.bioos.domain.kitchen.AiConfigException
import com.bioos.domain.kitchen.DaySums
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.DiaryReader
import com.bioos.domain.kitchen.DishWriter
import com.bioos.domain.kitchen.DraftStore
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.WriteOutcome
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first

/** Szkic w bazie (jedno źródło prawdy dla rozmowy — przeżywa restart). */
class RepoDraftStore(private val repo: KitchenRepository, private val conversationId: Long) : DraftStore {
    override suspend fun load(): KitchenDraft = repo.draft(conversationId)
    override suspend fun save(draft: KitchenDraft) = repo.saveDraft(conversationId, draft)
}

class RoomProductCatalog(
    private val store: ProductStore, private val products: ProductRepository, private val online: ProductSearchService? = null
) : ProductCatalog {
    override suspend fun all(): List<ProductData> = store.observeAll().first()
    override suspend fun setPieceWeight(id: Long, grams: Double) = products.setPieceWeight(id, grams)

    override fun onlineEnabled(): Boolean? = online?.enabled?.value ?: false
    override fun setOnlineEnabled(value: Boolean) { online?.setEnabled(value) }

    override suspend fun searchOnline(query: String): OnlineLookup = when (val r = online?.search(query)) {
        null, OnlineResult.Disabled, OnlineResult.NotAsked -> OnlineLookup.Off
        is OnlineResult.Hits -> OnlineLookup.Hits(r.products, r.attribution)
        is OnlineResult.NoHits -> OnlineLookup.NoHits(r.attribution)
        is OnlineResult.RateLimited -> OnlineLookup.RateLimited(r.retryAfterSec)
        is OnlineResult.Failed -> OnlineLookup.Failed(r.message)
    }

    override suspend fun adopt(product: ProductData): ProductData? = when (val r = products.adoptOnline(product)) {
        is AdoptResult.Added -> r.product
        is AdoptResult.Existing -> r.product
        is AdoptResult.Rejected -> null
    }

    override suspend fun confirmProduct(id: Long): Boolean = products.confirmOff(id)
}

/** Zapis do dań i dziennika przez [DishService] (jedyna droga do `nutrition_logs`). */
class ServiceDishWriter(private val service: DishService) : DishWriter {
    override suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?): WriteOutcome =
        when (val r = service.saveDish(DishSpec(name, ingredients, cookedWeightG, portions))) {
            is SaveDishResult.Saved -> WriteOutcome(true, "Zapisałem danie „$name”.", r.id)
            is SaveDishResult.Unknown -> WriteOutcome(false, "Nie znam produktów: ${r.ingredients.joinToString()}.")
            is SaveDishResult.Rejected -> WriteOutcome(false, r.messages.joinToString(" "))
        }

    override suspend fun logMeal(
        name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?
    ): WriteOutcome = when (val r = service.logDraft(DishSpec(name, ingredients, cookedWeightG, portions), mealType, eatenGrams)) {
        is LogMealResult.Logged -> WriteOutcome(true, "Zapisałem do dziennika (${mealType.label}): ${r.entry.description} — ${r.entry.kcal} kcal.", r.logId)
        is LogMealResult.Rejected -> WriteOutcome(false, r.message)
    }

    override suspend fun undoMeal(logId: Long): WriteOutcome =
        if (service.undoLog(logId)) WriteOutcome(true, "Cofnąłem zapis — wpis usunięty z dziennika.", logId)
        else WriteOutcome(false, "Nie mogę cofnąć tego wpisu (nie ma go już w dzienniku albo nie pochodzi z Kuchni Live).")
}

class DaoDiaryReader(private val dao: BioDao, private val clock: () -> Long = System::currentTimeMillis) : DiaryReader {
    override suspend fun today(): DaySums {
        val logs = dao.getNutritionForDay(DayKeys.of(clock()))
        return DaySums(
            kcal = logs.sumOf { it.calories }, proteinG = logs.sumOf { it.proteinG }, fatG = logs.sumOf { it.fatG }, carbsG = logs.sumOf { it.carbsG },
            fiberG = logs.sumOf { it.fiberG }, meals = logs.size, mealsWithIncompleteMicro = logs.count { it.microIncomplete }
        )
    }
}

/**
 * Model z Ustawień (dostawca, nazwa modelu i klucz użytkownika — nic na sztywno). Blokujące wywołanie HTTP idzie w osobnym zasięgu,
 * dzięki czemu anulowanie rozmowy kończy oczekiwanie od razu; spóźniona odpowiedź jest odrzucana.
 */
class ProviderKitchenLlm(private val bridge: AiBridge, private val config: ConfigRepository) : KitchenLlm {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun complete(system: String, prompt: String): Result<String> {
        val cfg = config.config.value
        val provider = cfg.aiProvider
        AiConfigCheck.problem(
            hasPrimaryKey = config.getApiKey(provider).isNotBlank(), hasBackupKey = config.getApiKey(AiProvider.GROQ).isNotBlank(), modelName = cfg.activeModelName()
        )?.let { return Result.failure(AiConfigException(it)) }
        val job = scope.async {
            bridge.completeBlocking(provider, cfg.activeModelName(), config.getApiKey(provider), config.getApiKey(AiProvider.GROQ), system, prompt, forceJson = !system.contains("STRESZCZENIE_ROZMOWY"))
        }
        val res = try { job.await() } catch (e: CancellationException) { job.cancel(); throw e }
        // błąd opisany po polsku z nazwą dostawcy i modelu (surowa treść zostaje w szczegółach)
        return res.fold({ Result.success(it) }, { Result.failure(AiClassifiedException(AiErrorClassifier.classify(it, provider, cfg.activeModelName()))) })
    }
}

/** Składa mózg Kuchni Live z elementów aplikacji. Wykluczenia z Profilu są odczytywane przy każdej turze (zmiana w Profilu działa od razu). */
object KitchenWiring {
    fun create(
        llm: KitchenLlm, repo: KitchenRepository, productStore: ProductStore, productRepo: ProductRepository,
        dishService: DishService, dao: BioDao, exclusions: () -> List<FoodExclusion>, online: ProductSearchService? = null
    ): KitchenBrain {
        val catalog = RoomProductCatalog(productStore, productRepo, online)
        val writer = ServiceDishWriter(dishService)
        val diary = DaoDiaryReader(dao)
        return KitchenBrain(llm, repo, { id ->
            val drafts = RepoDraftStore(repo, id)
            KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary, exclusions), drafts, catalog)
        }, exclusions)
    }
}
