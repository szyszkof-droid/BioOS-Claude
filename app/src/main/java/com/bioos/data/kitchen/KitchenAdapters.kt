package com.bioos.data.kitchen

import com.bioos.core.log.BioLog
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
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.PieceWeightOutcome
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import com.bioos.data.micro.LogMicroMapper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Szkic w bazie (jedno źródło prawdy dla rozmowy — przeżywa restart). */
class RepoDraftStore(private val repo: KitchenRepository, private val conversationId: Long) : DraftStore {
    override suspend fun load(): KitchenDraft = repo.draft(conversationId)
    override suspend fun save(draft: KitchenDraft) = repo.saveDraft(conversationId, draft)
}

class RoomProductCatalog(
    private val store: ProductStore, private val products: ProductRepository, private val online: ProductSearchService? = null,
    private val community: com.bioos.domain.products.CommunityStore? = null,
    /** Model z Ustawień do szacunku AI (osobne zapytanie strukturalne); null = krok pominięty. */
    private val estimator: KitchenLlm? = null,
    /** Uzupełnianie mikro w tle po dodaniu produktu do szkicu (null = wyłączone). */
    private val microFill: com.bioos.data.micro.MicroFillService? = null,
    private val microScope: kotlinx.coroutines.CoroutineScope? = null,
    /** Wspólny rozstrzygacz składników (ten sam co import przepisu); null = tylko dotychczasowa drabina. */
    private val shared: com.bioos.domain.kitchen.SharedResolver? = null,
    /** Użycie produktów (dziennik, poprawki) do kolejności opcji wyboru; null = kolejność źródła. */
    private val usage: (suspend () -> Map<Long, com.bioos.domain.products.UsageStat>)? = null,
    /** Fraza → odwołanie do produktu z „Moich domyślnych” (pamięć wyborów); null = brak. */
    private val defaultRef: ((String) -> String?)? = null,
    /** Katalog referencyjny (USDA, Matvaretabellen, CIQUAL) do wyszukiwania świeżych/nieprzetworzonych produktów. */
    private val referenceCatalog: (suspend () -> List<ProductData>)? = null
) : ProductCatalog {
    override fun defaultRefFor(phrase: String): String? = defaultRef?.invoke(phrase)

    override suspend fun orderByUsage(candidates: List<ProductData>, phrase: String): List<ProductData> {
        val stats = runCatching { usage?.invoke() }.getOrNull().orEmpty()
        if (com.bioos.BuildConfig.BUILD_TYPE == "gpt") {
            return com.bioos.domain.products.CandidateOrder.order(candidates, stats, null) { "" }
        }
        return com.bioos.domain.products.CandidateOrder.order(candidates, stats, defaultRef?.invoke(phrase)) { com.bioos.domain.ingredients.ProductRefs.of(it) }
    }

    override suspend fun usageForDictation() = usage?.invoke().orEmpty()

    override suspend fun resolveShared(phrase: String): com.bioos.domain.kitchen.SharedResolution {
        val resolver = shared ?: return com.bioos.domain.kitchen.SharedResolution.Unknown
        val preview = resolver.preview(phrase)
        if (preview is com.bioos.domain.kitchen.SharedResolution.Sure) {
            // Błąd zgodności musi dotrzeć do wykonawcy. Nie przechodź wtedy do kolejnego źródła.
            val stored = adoptForGrams(preview.product) ?: return com.bioos.domain.kitchen.SharedResolution.Unknown
            return preview.copy(product = stored)
        }
        if (preview is com.bioos.domain.kitchen.SharedResolution.Choose) return preview
        return resolver.resolve(phrase)
    }

    override suspend fun previewShared(phrase: String): com.bioos.domain.kitchen.SharedResolution =
        shared?.preview(phrase) ?: com.bioos.domain.kitchen.SharedResolution.Unknown

    override fun requestMicroFill(productId: Long) {
        val svc = microFill ?: return; val scope = microScope ?: return
        scope.launch { runCatching { svc.fill(productId) } } // wynik widać przy produkcie (mikro: X/15); błędy nie przerywają czatu
    }

    override fun onlineEnabledFlow(): kotlinx.coroutines.flow.Flow<Boolean?> = online?.enabled ?: kotlinx.coroutines.flow.flowOf(false)

    override suspend fun isKnownBrand(text: String): Boolean {
        if (text.isBlank()) return false
        if (store.observeAll().first().any { com.bioos.domain.products.BrandMatch.isExactBrand(text, it) }) return true
        return searchCommunityRaw(text).any { com.bioos.domain.products.BrandMatch.isExactBrand(text, it) }
    }

    override suspend fun hasBrandToken(token: String): Boolean {
        fun literal(p: ProductData) = token in com.bioos.domain.products.PolishText.tokens(p.brand.orEmpty())
        return store.observeAll().first().any(::literal) || searchCommunityRaw(token).any(::literal)
    }

    override suspend fun mentionsKnownBrand(text: String): Boolean {
        if (text.isBlank()) return false
        if (store.observeAll().first().any { com.bioos.domain.products.BrandMatch.matches(text, it) }) return true
        return searchCommunityRaw(text).any { com.bioos.domain.products.BrandMatch.matches(text, it) }
    }

    override suspend fun searchCommunityAll(query: String, limit: Int): List<ProductData> =
        community?.let { runCatching { com.bioos.domain.products.CommunitySearch.search(it, query, limit) }.getOrDefault(emptyList()) }.orEmpty()

    override suspend fun searchReference(query: String, limit: Int): List<ProductData> {
        val loader = referenceCatalog ?: return emptyList()
        val catalog = runCatching { loader() }.getOrDefault(emptyList())
        if (catalog.isEmpty()) return emptyList()
        // Szukamy w szerszej puli i zwracamy najpierw pozycje z polską nazwą, aby angielskie wpisy USDA nie wypychały podstawowych produktów (N2).
        val poolLimit = (limit * 4).coerceAtLeast(40)
        val allHits = com.bioos.domain.products.ProductSearch.search(query, catalog, poolLimit)
            .map { it.product.copy(id = 0L) }
        val (polish, rawEnglish) = allHits.partition { com.bioos.domain.products.PolishProductDisplay.hasPolishName(it) }
        return polish.take(limit) + rawEnglish.take(limit)
    }

    override suspend fun estimatePieceWeight(product: ProductData): PieceWeightOutcome {
        if (!com.bioos.domain.voice.voiceChatAllowed()) return PieceWeightOutcome.Off
        val llm = estimator ?: return PieceWeightOutcome.Off
        val raw = llm.complete(com.bioos.domain.products.PieceWeightPrompts.SYSTEM, com.bioos.domain.products.PieceWeightPrompts.user(product.name, product.brand)).getOrElse {
            return if (it is AiConfigException || (it as? com.bioos.core.ai.AiClassifiedException)?.error?.needsSettings == true) PieceWeightOutcome.Off
            else PieceWeightOutcome.Failed("połączenie z AI nie powiodło się")
        }
        if (!com.bioos.domain.voice.voiceChatAllowed()) return PieceWeightOutcome.Off
        return when (val g = com.bioos.domain.products.PieceWeightParser.parse(raw)) {
            is com.bioos.domain.products.PieceWeightParse.Ok ->
                products.setPieceWeight(product.id, g.grams, ai = true).fold({ PieceWeightOutcome.Estimated(g.grams, it) }, { PieceWeightOutcome.Failed("zapis odrzucony") })
            is com.bioos.domain.products.PieceWeightParse.Bad -> PieceWeightOutcome.Failed(g.reason)
        }
    }

    override suspend fun communityCount(): Int = community?.let { runCatching { it.count() }.getOrDefault(0) } ?: 0

    private suspend fun searchCommunityRaw(q: String): List<ProductData> =
        community?.let { runCatching { it.candidates(com.bioos.domain.products.CommunitySearch.queryTerms(q), 300).map { c -> c.toProductData() } }.getOrDefault(emptyList()) }.orEmpty()

    override suspend fun searchCommunity(query: String): List<ProductData> =
        community?.let { runCatching { com.bioos.domain.products.CommunitySearch.search(it, query) }.getOrDefault(emptyList()) }.orEmpty()

    override suspend fun estimateAi(name: String): AiEstimateOutcome {
        if (!com.bioos.domain.voice.voiceChatAllowed()) return AiEstimateOutcome.Off
        val llm = estimator ?: return AiEstimateOutcome.Off
        val raw = llm.complete(com.bioos.domain.products.AiEstimatePrompts.SYSTEM, com.bioos.domain.products.AiEstimatePrompts.user(name, null)).getOrElse {
            // brak klucza/modelu to nie błąd tego kroku — po prostu go pomijamy (użytkownik dostanie zwykłe pytanie)
            return if (it is AiConfigException || (it as? com.bioos.core.ai.AiClassifiedException)?.error?.needsSettings == true) AiEstimateOutcome.Off
            else AiEstimateOutcome.Failed("połączenie z AI nie powiodło się")
        }
        if (!com.bioos.domain.voice.voiceChatAllowed()) return AiEstimateOutcome.Off
        return when (val parsed = com.bioos.domain.products.AiEstimateParser.parse(com.bioos.domain.products.StatedName.of(name), null, raw)) {
            com.bioos.domain.products.AiEstimateParse.Unknown -> AiEstimateOutcome.Unknown
            is com.bioos.domain.products.AiEstimateParse.Bad -> AiEstimateOutcome.Inconsistent(parsed.reason)
            is com.bioos.domain.products.AiEstimateParse.Ok -> when (val c = com.bioos.domain.products.AiEstimateValidator.validate(parsed.estimate)) {
                is com.bioos.domain.products.AiEstimateCheck.Rejected -> AiEstimateOutcome.Inconsistent(c.reason)
                com.bioos.domain.products.AiEstimateCheck.Ok -> when (val r = products.addAiEstimate(parsed.estimate)) {
                    is AdoptResult.Added -> AiEstimateOutcome.Estimated(r.product)
                    is AdoptResult.Existing -> AiEstimateOutcome.Estimated(r.product)
                    is AdoptResult.Rejected -> AiEstimateOutcome.Inconsistent("zapis odrzucony")
                }
            }
        }
    }

    /** Produkty liczone w porcjach (suplementy) nie biorą udziału w daniach i czacie Kuchni — ich wartości nie są „na 100 g”. */
    override suspend fun forScanner(): List<ProductData> = store.observeAll().first()
    override suspend fun all(): List<ProductData> = forScanner().filter { !it.portionBased }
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

    override suspend fun existingForDiet(product: ProductData) = products.existingForDiet(product)

    override suspend fun adoptForGrams(product: ProductData) = products.adoptForGrams(product)

    override suspend fun adopt(product: ProductData): ProductData? = try {
        adoptForGrams(product)
    } catch (_: com.bioos.domain.products.DietProductConflict) {
        null
    }

    override suspend fun confirmProduct(id: Long): Boolean = products.confirmOff(id)
}

/** Zapis do dań i dziennika przez [DishService] (jedyna droga do `nutrition_logs`). */
class ServiceDishWriter(
    private val service: DishService,
    private val receipts: DraftReceipts? = null
) : DishWriter {
    companion object {
        /** Jeden tekst po zapisie dania z Kuchni (przycisk „Zapisz jako danie”, zapis szkicu jako przepisu, zapis propozycji AI): wskazuje, gdzie danie leży. */
        fun savedMessage(name: String): String = "Zapisano danie „${name.trim()}” (Produkty → Moje dania)."
    }

    override suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, steps: List<String>): WriteOutcome =
        when (val r = service.saveDish(DishSpec(name, ingredients, cookedWeightG, portions, if (steps.isEmpty()) com.bioos.domain.dishes.RecipeMeta() else com.bioos.domain.dishes.RecipeMeta(steps = steps, origin = com.bioos.domain.dishes.DishOrigin.CHAT)))) {
            is SaveDishResult.Saved -> WriteOutcome(true, savedMessage(name), r.id)
            is SaveDishResult.Unknown -> WriteOutcome(false, "Nie znam produktów: ${r.ingredients.joinToString()}.")
            is SaveDishResult.Rejected -> WriteOutcome(false, r.messages.joinToString(" "))
        }

    override suspend fun savedMeal(draft: KitchenDraft) = receipts?.read(draft)
    override suspend fun mealPresent(logId: Long) = receipts?.present(logId) ?: true

    override suspend fun logReviewedMeal(
        draft: KitchenDraft, mealType: MealType, eatenGrams: Double?, expectedProducts: Map<Long, ProductData>
    ): WriteOutcome = writeMeal(
        DishSpec(draft.name.ifBlank { "Posiłek" }, draft.ingredients, draft.cookedWeightG, draft.portions),
        mealType, eatenGrams, expectedProducts, receipts?.confirmation(draft, mealType)
    )

    override suspend fun logMeal(
        name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?,
        expectedProducts: Map<Long, ProductData>
    ): WriteOutcome = writeMeal(DishSpec(name, ingredients, cookedWeightG, portions), mealType, eatenGrams, expectedProducts, null)

    private suspend fun writeMeal(
        spec: DishSpec, mealType: MealType, eatenGrams: Double?, products: Map<Long, ProductData>,
        confirmation: com.bioos.data.dishes.MealConfirmation?
    ): WriteOutcome = when (val r = service.logDraft(
        spec, mealType, eatenGrams, expectedProducts = products, confirmation = confirmation
    )) {
        is LogMealResult.Logged -> WriteOutcome(true, "Zapisano do dziennika (${mealType.label}): ${r.entry.description} — ${r.entry.kcal} kcal.", r.logId)
        is LogMealResult.Rejected -> WriteOutcome(false, r.message)
    }

    override suspend fun undoMeal(logId: Long): WriteOutcome = try {
        if (service.undoLog(logId)) WriteOutcome(true, "Cofnięto zapis — wpis usunięty z dziennika.", logId)
        else WriteOutcome(false, "Nie mogę cofnąć zapisu. Wpis zmienił się, został usunięty lub wygasło potwierdzenie. Sprawdź dziennik.", undoExpired = true)
    } catch (_: android.database.sqlite.SQLiteException) {
        WriteOutcome(false, "Nie udało się cofnąć wpisu. Sprawdź dziennik i spróbuj ponownie.")
    }
}

class DaoDiaryReader(private val dao: BioDao, private val clock: () -> Long = System::currentTimeMillis) : DiaryReader {
    override suspend fun today(): DaySums {
        val logs = dao.getNutritionForDay(DayKeys.of(clock()))
        return DaySums(
            kcal = logs.sumOf { it.calories }, proteinG = logs.sumOf { it.proteinG }, fatG = logs.sumOf { it.fatG }, carbsG = logs.sumOf { it.carbsG },
            fiberG = logs.sumOf { it.fiberG }, meals = logs.size, mealsWithIncompleteMicro = logs.count { it.microIncomplete },
            unconfirmedMeals = logs.count { !it.estimateConfirmed },
            fiberIncomplete = logs.any { LogMicroMapper.toLogged(it).isMissing(com.bioos.domain.micro.Micro.FIBER) }
        )
    }
}

/**
 * Model z Ustawień (dostawca, nazwa modelu i klucz użytkownika — nic na sztywno). Blokujące wywołanie HTTP idzie w osobnym zasięgu,
 * dzięki czemu anulowanie rozmowy kończy oczekiwanie od razu; spóźniona odpowiedź jest odrzucana.
 */
class ProviderKitchenLlm(private val bridge: AiBridge, private val config: ConfigRepository, private val recipeModelOverride: String? = null) : KitchenLlm {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun complete(system: String, prompt: String): Result<String> = run(LlmTask.CHAT, system, prompt, null)

    /**
     * Przepisy: „Model do przepisów” z Ustawień (domyślnie model czatu), niska temperatura i schemat JSON, jeśli dostawca go obsługuje (zapas: zwykłe żądanie JSON).
     * [large] = ponowienie po ucięciu/niepełnej odpowiedzi: większy limit odpowiedzi i wyłączony budżet „myślenia” (jeśli model na to pozwala).
     * Surowa odpowiedź i powód zakończenia trafiają do logcat (tag BioOS) — to treść przepisu, bez danych osobowych.
     */
    override suspend fun completeFor(task: LlmTask, system: String, prompt: String, jsonSchema: String?, large: Boolean): Result<String> = run(task, system, prompt, jsonSchema, large)

    private suspend fun run(task: LlmTask, system: String, prompt: String, jsonSchema: String?, large: Boolean = false): Result<String> {
        val cfg = config.config.value
        val provider = cfg.aiProvider
        val model = if (task == LlmTask.RECIPE) (recipeModelOverride?.takeIf { it.isNotBlank() } ?: cfg.recipeModelFor(provider)) else cfg.activeModelName()
        val primaryKey = config.getApiKey(provider)
        val backupKey = if (provider != AiProvider.GROQ && cfg.groqModel.isNotBlank() && !com.bioos.core.ai.VoiceModels.looksVoice(cfg.groqModel))
            config.getApiKey(AiProvider.GROQ) else ""
        AiConfigCheck.problem(
            hasPrimaryKey = primaryKey.isNotBlank(), hasBackupKey = backupKey.isNotBlank(), modelName = model, providerName = provider.displayName
        )?.let { return Result.failure(AiConfigException(it)) }
        val purpose = when {
            task == LlmTask.RECIPE -> "przepis"
            system.contains("STRESZCZENIE_ROZMOWY") -> "streszczenie"
            system.contains("ODPOWIEDZ_KONCOWA") -> "odpowiedz"
            system == com.bioos.domain.micro.MicroAiPrompts.SYSTEM || system.contains("przybliżone zawartości mikroelementów", ignoreCase = true) -> "mikro"
            system.contains("intencj", ignoreCase = true) || system.contains("klasyfik", ignoreCase = true) -> "intencja"
            else -> "czat"
        }
        val options = if (task == LlmTask.RECIPE) com.bioos.core.ai.TextOptions(
            temperature = RECIPE_TEMPERATURE, jsonSchema = jsonSchema,
            maxOutputTokens = if (large) RECIPE_MAX_TOKENS_LARGE else RECIPE_MAX_TOKENS, thinkingBudget = if (large) 0 else null,
            purpose = purpose
        ) else com.bioos.core.ai.TextOptions(purpose = purpose)
        if (task == LlmTask.RECIPE) BioLog.i("AI/przepis start: dostawca=${provider.name} model=$model duzy_limit=$large wejscie_znakow=${system.length + prompt.length}")
        val voice = kotlinx.coroutines.currentCoroutineContext()[com.bioos.domain.voice.VoiceTurn]
        val job = scope.async {
            bridge.completeBlocking(provider, model, primaryKey, backupKey, system, prompt, forceJson = !(system.contains("STRESZCZENIE_ROZMOWY") || system.contains("ODPOWIEDZ_KONCOWA")), options = options.copy(maySend = { isActive && (voice?.chatAllowed?.invoke() != false) }))
        }
        val res = try { job.await() } catch (e: CancellationException) { job.cancel(); throw e }
        if (task == LlmTask.RECIPE) {
            val partial = res.getOrNull() ?: (res.exceptionOrNull() as? com.bioos.core.ai.AiTruncatedException)?.partial
            if (partial != null) partial.chunked(3000).take(4).forEachIndexed { i, c -> BioLog.i("AI/przepis odpowiedz[${i + 1}]: $c") }
            res.exceptionOrNull()?.let { BioLog.i("AI/przepis blad: ${it::class.simpleName}: ${it.message?.take(200)}") }
        }
        // ucięcie limitem NIE jest zwykłym błędem: przepuszczamy je bez zmian, żeby import mógł ponowić z większym limitem
        res.exceptionOrNull()?.let { if (it is com.bioos.core.ai.AiTruncatedException) return Result.failure(it) }
        // błąd opisany po polsku z nazwą dostawcy i modelu (surowa treść zostaje w szczegółach)
        return res.fold({ Result.success(it) }, { Result.failure(AiClassifiedException(AiErrorClassifier.classify(it, provider, model))) })
    }

    companion object { const val RECIPE_TEMPERATURE = 0.1; const val RECIPE_MAX_TOKENS = 16384; const val RECIPE_MAX_TOKENS_LARGE = 32768 }
}

/** Dopasowanie składników wklejonego przepisu tą samą drabiną co czat (osobny, jednorazowy szkic w pamięci — bez rozmowy w bazie). */
object RecipeWiring {
    fun matcher(
        estimator: KitchenLlm, productStore: ProductStore, productRepo: ProductRepository, dishService: DishService, dao: BioDao, exclusions: () -> List<FoodExclusion>,
        online: ProductSearchService?, community: com.bioos.domain.products.CommunityStore?, microFill: com.bioos.data.micro.MicroFillService?, microScope: CoroutineScope?
    ): com.bioos.data.dishes.ExecutorIngredientMatcher {
        val catalog = RoomProductCatalog(productStore, productRepo, online, community, estimator = estimator, microFill = microFill, microScope = microScope)
        return com.bioos.data.dishes.ExecutorIngredientMatcher(
            { val d = com.bioos.data.dishes.MemoryDraftStore(); DefaultKitchenToolExecutor(catalog, d, ServiceDishWriter(dishService), DaoDiaryReader(dao), medianOfSameName = true, exclusions = exclusions) to d },
            { catalog.all() },
            adopt = { catalog.adopt(it) },
            siblings = { catalog.searchCommunity(it) }
        )
    }
}

/** Składa mózg Kuchni Live z elementów aplikacji. Wykluczenia z Profilu są odczytywane przy każdej turze (zmiana w Profilu działa od razu). */
object KitchenWiring {
    fun create(
        llm: KitchenLlm, repo: KitchenRepository, productStore: ProductStore, productRepo: ProductRepository,
        dishService: DishService, dao: BioDao, exclusions: () -> List<FoodExclusion>, online: ProductSearchService? = null,
        community: com.bioos.domain.products.CommunityStore? = null,
        microFill: com.bioos.data.micro.MicroFillService? = null, microScope: CoroutineScope? = null,
        proposalTools: ProposalTools? = null,
        shared: com.bioos.domain.kitchen.SharedResolver? = null,
        askMode: () -> com.bioos.domain.kitchen.AskMode = { com.bioos.domain.kitchen.AskMode.END },
        defaultRef: ((String) -> String?)? = null
    ): KitchenBrain {
        val catalog = RoomProductCatalog(productStore, productRepo, online, community, estimator = llm, microFill = microFill, microScope = microScope, shared = shared, usage = { UsageReader.read(dao) }, defaultRef = defaultRef)
        val diary = DaoDiaryReader(dao)
        return KitchenBrain(llm, repo, { id ->
            val drafts = RepoDraftStore(repo, id)
            val writer = ServiceDishWriter(dishService, DraftReceipts(dao, id))
            KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary, exclusions = exclusions), drafts, catalog)
        }, exclusions, proposalTools, askMode, previousMeal = { meal ->
            val day = DayKeys.plusDays(DayKeys.of(System.currentTimeMillis()), -1)
            val row = dao.getNutritionForDay(day).singleOrNull { it.mealType == meal.id }
            com.bioos.domain.dishes.IngredientsJson.decode(row?.ingredientsJson)
        })
    }
}
