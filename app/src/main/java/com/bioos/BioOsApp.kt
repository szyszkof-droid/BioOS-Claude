package com.bioos

import android.app.Application
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.DbBackup
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.checkin.CheckInService
import com.bioos.data.checkin.RoomCheckInDataSource
import com.bioos.data.hr.HeartRateHub
import com.bioos.data.hr.MorningHrvService
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.readiness.RoomReadinessDataSource
import com.bioos.sensors.HeartRateSource
import com.bioos.sensors.PolarH9Manager
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.RoomCalorieDataSource
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.RoomTrainingDataSource
import com.bioos.data.strength.TrainingService
import com.bioos.data.profile.RoomProfileDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import android.net.ConnectivityManager
import android.net.Network
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.AiProvider
import com.bioos.core.log.BioLog
import com.bioos.sensors.StepCounterManager
import com.bioos.ui.permissions.Perms

class BioOsApp : Application() {
    lateinit var eventBus: BioEventBus
        private set
    lateinit var database: BioDatabase
        private set
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var calorieTargets: CalorieTargetService
        private set

    lateinit var trainingService: TrainingService
        private set
    lateinit var bodyRepository: BodyRepository
        private set
    lateinit var checkInService: CheckInService
        private set

    /** Pas tętna (Polar H9) jako [HeartRateSource]; jedyny konsument to [heartRateHub]. */
    lateinit var heartRateSource: HeartRateSource
        private set
    lateinit var heartRateHub: HeartRateHub
        private set
    lateinit var readinessRepository: ReadinessRepository
        private set
    lateinit var morningHrv: MorningHrvService
        private set
    lateinit var productRepository: com.bioos.data.products.ProductRepository
        private set
    lateinit var dishService: com.bioos.data.dishes.DishService
        private set
    lateinit var communityImport: com.bioos.data.products.CommunityImportService
        private set
    lateinit var cycleRepository: com.bioos.data.cycle.CycleRepository
        private set
    lateinit var productSearch: com.bioos.data.products.ProductSearchService
        private set
    /** Uzupełnianie mikroelementów produktów (OFF → USDA z kategorii → szacunek AI); lazy, bo potrzebuje klucza/modelu z Ustawień dopiero przy użyciu. */
    val microFill: com.bioos.data.micro.MicroFillService by lazy {
        val aiLlm = com.bioos.data.kitchen.ProviderKitchenLlm(aiBridge, configRepository)
        val offClient = com.bioos.data.products.OffClient()
        com.bioos.data.micro.MicroFillService(
            store = com.bioos.data.products.RoomProductStore(database.bioDao()), log = com.bioos.data.products.RoomMicroLogStore(database.bioDao()),
            off = com.bioos.data.micro.OffJsonSource { offClient.fetch(it) }, llm = com.bioos.data.micro.MicroLlm { s, p -> aiLlm.complete(s, p) },
            onlineAllowed = { productSearch.enabled.value == true }
        )
    }
    /** Leksykon fleksji PL: ładowany LENIWIE w tle (pierwszy `await()` albo [prewarmMorphology]); wątek UI nie czeka. */
    val morphology: kotlinx.coroutines.Deferred<com.bioos.domain.ingredients.PolishMorphology> by lazy {
        appScope.async(kotlinx.coroutines.Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) { com.bioos.data.ingredients.MorphologyLoader.load(this@BioOsApp) }
    }
    /** Start ładowania po 2 s od uruchomienia (bez rywalizacji z pierwszą klatką i migracją bazy). */
    fun prewarmMorphology() { appScope.launch { kotlinx.coroutines.delay(2_000); morphology.start() } }
    /** Własna lista wyróżnionych mikro (Ustawienia); tylko informacja, nie wpływa na obliczenia. */
    val microHighlight: com.bioos.data.micro.SharedHighlightPrefs by lazy { com.bioos.data.micro.SharedHighlightPrefs(this) }
    /** Pełne USDA SR Legacy (tabela referencyjna `usda_food`, v33): ustawienie „pokaż też” i odczyt katalogu dla rozpoznawania składników. */
    val usdaPrefs: com.bioos.data.products.SharedUsdaPrefs by lazy { com.bioos.data.products.SharedUsdaPrefs(this) }
    val usdaCatalog: com.bioos.data.products.UsdaCatalog by lazy { com.bioos.data.products.UsdaCatalog(com.bioos.data.products.RoomUsdaStore(database.bioDao()), usdaPrefs) }
    @Volatile var lastUsdaImport: com.bioos.data.products.UsdaImportStats? = null
    /** Indeks rozpoznawania składników (PL + USDA): budowany raz po imporcie USDA w tle (niski priorytet), z cache na dysku; stan „indeks w budowie” czyta tylko import przepisu. */
    val ingredientIndex: com.bioos.data.ingredients.IngredientIndexService by lazy {
        com.bioos.data.ingredients.IngredientIndexService(
            cacheFile = java.io.File(filesDir, "ingredient_index_cache.tsv"),
            versionKey = {
                fun crc(name: String): Long = java.util.zip.CRC32().also { c -> assets.open(name).use { s -> val buf = ByteArray(65536); while (true) { val n = s.read(buf); if (n < 0) break; c.update(buf, 0, n) } } }.value
                "alg${com.bioos.domain.ingredients.IngredientRecognizer.ALGORITHM_VERSION}|lex${crc("lexicon_pl.tsv")}|words${crc("words_pl.txt")}|dict${crc("ingredient_dict.tsv")}|usda${crc("usda_sr_legacy.tsv")}|mv${crc("matvare_foods.tsv")}|cq${crc("ciqual_foods.tsv")}|pl${communityImport.store0.count()}|usdaRows${database.bioDao().usdaFoodCount()}|nonGeneric${usdaPrefs.showNonGeneric.value}"
            },
            loadMorphology = { nativeLog("przed leksykonem"); morphology.await().also { recognizerRef = com.bioos.domain.ingredients.IngredientRecognizer(it); nativeLog("po leksykonie") } },
            loadProducts = {
                nativeLog("przed wczytaniem baz")
                val dict = com.bioos.domain.ingredients.IngredientDict.parse(assets.open("ingredient_dict.tsv").bufferedReader(Charsets.UTF_8).lineSequence().toList().asSequence())
                val pl = communityImport.store0.all().map { it.toProductData() }
                nativeLog("po wczytaniu PL (${pl.size})")
                val rows = com.bioos.data.products.RoomUsdaStore(database.bioDao()).rows(usdaPrefs.showNonGeneric.value)
                nativeLog("po odczycie wierszy USDA z Room (${rows.size})")
                val cats = rows.associate { it.categoryId to it.category }
                val foods = rows.mapNotNull { com.bioos.domain.products.UsdaAsset.parseRow(it.row, cats) }
                nativeLog("po parsowaniu wierszy USDA (${foods.size})")
                fun refs(name: String, source: String) = com.bioos.domain.ingredients.RefFoodAsset.parse(assets.open(name).bufferedReader(Charsets.UTF_8).lineSequence().toList().asSequence(), source)
                val usda = com.bioos.domain.ingredients.IngredientDict.catalog(
                    foods, dict, refs = refs("matvare_foods.tsv", com.bioos.domain.products.ProductSource.MATVARE) + refs("ciqual_foods.tsv", com.bioos.domain.products.ProductSource.CIQUAL)
                )
                nativeLog("po wczytaniu USDA (${usda.size})")
                com.bioos.data.ingredients.IndexInputs(pl + usda, com.bioos.domain.ingredients.IngredientDict.chooseGroups(dict), com.bioos.domain.ingredients.IngredientDict.defaults(dict), com.bioos.domain.ingredients.IngredientDict.spiceIds(dict))
            },
            log = { com.bioos.core.log.BioLog.i(it) }
        )
    }
    /** Rozpoznawacz (klucze pamięci wyborów używają jego normalizacji); ustawiany po załadowaniu leksykonu. */
    @Volatile private var recognizerRef: com.bioos.domain.ingredients.IngredientRecognizer? = null
    /** Pamięć wyborów składników (fraza → produkt), lokalna, edytowalna w Ustawieniach. */
    val choiceMemory: com.bioos.domain.ingredients.ChoiceMemory by lazy {
        com.bioos.domain.ingredients.ChoiceMemory(com.bioos.data.ingredients.SharedChoiceStore(this)) { phrase -> recognizerRef?.phraseKey(phrase) ?: phrase.lowercase().trim() }
    }
    /** Diagnostyka pamięci (logcat, tag BioOS): sterta natywna i Java w KB w danej fazie startu indeksu. */
    private fun nativeLog(phase: String) {
        val rt = Runtime.getRuntime()
        com.bioos.core.log.BioLog.i("mem[$phase]: natywna ${android.os.Debug.getNativeHeapAllocatedSize() / 1024} KB, java ${(rt.totalMemory() - rt.freeMemory()) / 1024} KB")
    }
    private val lowPriorityDispatcher by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "ingredient-index").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }.asCoroutineDispatcher() }
    private val dishLibraryStore: com.bioos.data.dishes.DishLibraryStore by lazy { com.bioos.data.dishes.RoomDishLibraryStore(database.bioDao()) }
    /** Lista „Moje dania / Moje przepisy”: ulubione, duplikowanie, usuwanie (ta sama tabela `saved_dishes`). */
    val dishLibrary: com.bioos.data.dishes.DishLibraryService by lazy { com.bioos.data.dishes.DishLibraryService(dishLibraryStore) }
    /** Wklejony tekst przepisu: AI porządkuje, składniki dopasowuje ta sama drabina co czat. Nic nie jest zapisywane bez potwierdzenia. */
    /**
     * JEDEN rozstrzygacz składników: import przepisu i czat Kuchni używają tej samej instancji (słownik nadrzędny, reguły stanu, pamięć wyborów, wykluczenia z Profilu).
     * TRYB ŚCISŁY: rozpoznawacz z indeksu (cache na dysku); bez szacunku AI i bez szukania w internecie bez kliknięcia.
     */
    val strictMatcher: com.bioos.data.dishes.StrictIngredientMatcher by lazy {
        val store = com.bioos.data.products.RoomProductStore(database.bioDao())
        com.bioos.data.dishes.StrictIngredientMatcher(
            index = { ingredientIndex.await() },
            memory = choiceMemory,
            adopt = { p -> when (val r = productRepository.adoptOnline(p)) { is com.bioos.data.products.AdoptResult.Added -> r.product; is com.bioos.data.products.AdoptResult.Existing -> r.product; is com.bioos.data.products.AdoptResult.Rejected -> null } },
            savedLookup = { src, name -> store.findByNameSource(name, src) },
            exclusions = { com.bioos.domain.kitchen.ProfileExclusions.of((profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile) }
        )
    }
    val recipeImport: com.bioos.data.dishes.RecipeImportService by lazy {
        com.bioos.data.dishes.RecipeImportService(com.bioos.data.kitchen.ProviderKitchenLlm(aiBridge, configRepository), strictMatcher)
    }
    /** Katalog produktów (ta sama drabina co czat Kuchni i import): wspólny pasek wyboru produktu wyszukuje i zapisuje przez niego. */
    val productCatalog: com.bioos.domain.kitchen.ProductCatalog by lazy {
        val dao = database.bioDao()
        com.bioos.data.kitchen.RoomProductCatalog(
            com.bioos.data.products.RoomProductStore(dao), productRepository, productSearch, communityImport.store0,
            estimator = com.bioos.data.kitchen.ProviderKitchenLlm(aiBridge, configRepository), microFill = microFill, microScope = appScope
        )
    }
    /** Przepisy (tabela `recipes`, osobna od dań): zapis, szkice importu, „Zrobiłem” → danie. */
    val recipeService: com.bioos.data.dishes.RecipeService by lazy { com.bioos.data.dishes.RecipeService(com.bioos.data.dishes.RoomRecipeStore(database.bioDao()), dishService) }
    /** Import przepisu z linku (pobieranie na polecenie, JSON-LD w kodzie, AI tylko po potwierdzeniu). */
    val recipeLink: com.bioos.data.dishes.RecipeLinkService by lazy { com.bioos.data.dishes.RecipeLinkService(com.bioos.data.dishes.HttpPageFetcher(), recipeImport) }
    /** Tekst udostępniony z innej aplikacji (ACTION_SEND) — czeka na otwarcie ekranu „Wklej link”, który go odbiera. */
    val sharedRecipeText = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** „Otwórz w Kuchni”: rozmowy powiązane z przepisem, różnica względem oryginału, zapis po potwierdzeniu. */
    val recipeKitchen: com.bioos.data.dishes.RecipeKitchenService by lazy {
        com.bioos.data.dishes.RecipeKitchenService(kitchenRepository, recipeService, dishService)
    }
    /** Prośba z listy przepisów o otwarcie rozmowy w Kuchni (id rozmowy); ekran Kuchni ją konsumuje. */
    val kitchenOpenRequest = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    val productsBackup: com.bioos.data.micro.ProductsBackupService by lazy {
        com.bioos.data.micro.ProductsBackupService(
            com.bioos.data.products.RoomProductStore(database.bioDao()), com.bioos.data.db.BIO_DB_VERSION,
            dishes = com.bioos.data.dishes.DishTransferService(dishLibraryStore, dishService, com.bioos.data.products.RoomProductStore(database.bioDao()))
        )
    }
    lateinit var starterImport: com.bioos.data.products.StarterImportService
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ---- Kuchnia Live (tekst): rozmowy w Room, mózg z narzędziami; model, klucz i dostawca z Ustawień użytkownika ----
    val kitchenRepository: com.bioos.data.kitchen.KitchenRepository by lazy {
        com.bioos.data.kitchen.KitchenRepository(com.bioos.data.kitchen.RoomKitchenStore(database.bioDao()))
    }
    /** Tryb dopytywania w kuchni (na koniec / na bieżąco). */
    val askModeSetting: com.bioos.data.kitchen.AskModeSetting by lazy { com.bioos.ui.kitchen.SharedAskModeSetting(this) }
    val kitchenBrain: com.bioos.data.kitchen.KitchenBrain by lazy {
        val dao = database.bioDao()
        com.bioos.data.kitchen.KitchenWiring.create(
            llm = com.bioos.data.kitchen.ProviderKitchenLlm(aiBridge, configRepository),
            repo = kitchenRepository, productStore = com.bioos.data.products.RoomProductStore(dao), productRepo = productRepository,
            dishService = dishService, dao = dao, online = productSearch, community = communityImport.store0,
            microFill = microFill, microScope = appScope, shared = strictMatcher, askMode = { askModeSetting.get() },
            exclusions = { com.bioos.domain.kitchen.ProfileExclusions.of((profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile) },
            // tryb „zaproponuj przepis”: dopasowanie składników tą samą drabiną co wklejony przepis, wartości liczy DishCalc, cel dnia z DailyTargets (jedno źródło prawdy)
            proposalTools = com.bioos.data.kitchen.DefaultProposalTools(recipeImport, dishService, com.bioos.data.kitchen.DaoDiaryReader(dao)) {
                (profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile?.let { p ->
                    com.bioos.domain.nutrition.DailyTargets.forToday(p, calorieTargets.decision.value, eventBus.steps.value.stepsToday, configRepository.config.value.calorieAdjustmentKcal).let { it.kcal to it.proteinG }
                }
            }
        )
    }

    // ---- Kuchnia: głos na przycisk (V2-4). Mikrofon tylko po dotknięciu; rozpoznawanie mowy wymienne (Gemini / Whisper w Groq), odpowiedź głosem TTS telefonu ----
    val voiceSettings: com.bioos.data.voice.VoiceSettingsStore by lazy { com.bioos.data.voice.VoiceSettingsStore(this) }
    /** „Moje słowa” (marki, dania): edytowalna lista w Ustawieniach → Głos; dodatkowa podpowiedź dla rozpoznawania i cele dopasowania fonetycznego. */
    val myWords: com.bioos.data.voice.MyWordsStore by lazy { com.bioos.data.voice.MyWordsStore(this) }

    /** Słowa do rozpoznawania mowy: „moje słowa”, marki własnych produktów i polskiej bazy (najczęstsze), nazwy własnych produktów. Tylko nazwy, bez wartości. */
    suspend fun voiceTerms(): com.bioos.domain.voice.VoiceTerms {
        val dao = database.bioDao()
        val ownBrands = runCatching { dao.productBrands() }.getOrDefault(emptyList())
        val plBrands = runCatching { communityImport.store0.topBrands(300) }.getOrDefault(emptyList())
        val names = runCatching { dao.recentProductNames() }.getOrDefault(emptyList())
        return com.bioos.domain.voice.VoiceTerms(myWords.words.value, (ownBrands + plBrands).distinct(), names)
    }
    val voiceCue: com.bioos.sensors.VoiceCueHelper by lazy { com.bioos.sensors.VoiceCueHelper(this) }
    private val sttRouter: com.bioos.domain.voice.SttRouter by lazy {
        com.bioos.domain.voice.SttRouter(
            settings = { voiceSettings.state.value },
            availability = { voiceSettings.availability(configRepository) },
            sources = mapOf(
                com.bioos.domain.voice.SttSource.GEMINI to com.bioos.core.ai.GeminiStt({ configRepository.getApiKey(AiProvider.GEMINI) }, { voiceSettings.effectiveGeminiModel(configRepository) }),
                com.bioos.domain.voice.SttSource.GROQ_WHISPER to com.bioos.core.ai.GroqWhisperStt({ configRepository.getApiKey(AiProvider.GROQ) }, { voiceSettings.state.value.groqSttModel })
            ),
            vocabulary = { voiceTerms().let { it.myWords + it.brands + it.names } }
        )
    }

    /** Nowy silnik głosowy dla jednej rozmowy w Kuchni (zakres = cykl życia ekranu). Mózg = ten sam KitchenChatController (narzędzia i potwierdzenie zapisu bez zmian). */
    fun createVoiceEngine(scope: CoroutineScope, controller: com.bioos.data.kitchen.KitchenChatController): com.bioos.domain.voice.VoiceEngine =
        com.bioos.domain.voice.PushToTalkEngine(
            scope = scope,
            capture = com.bioos.data.voice.AudioRecordCapture(this),
            speech = com.bioos.data.voice.TtsSpeechOutput(voiceCue),
            haptics = com.bioos.data.voice.VibrationHaptics(voiceCue),
            router = sttRouter,
            brain = object : com.bioos.domain.voice.VoiceBrainPort {
                override suspend fun handle(transcript: String) = controller.sendForVoice(transcript)
            },
            settings = { voiceSettings.state.value },
            nowMs = { android.os.SystemClock.elapsedRealtime() },
            clips = lastClip
        )

    /** Ostatnie nagranie do odsłuchu (tryb diagnostyczny); plik w pamięci podręcznej, kasowany przy zamknięciu ekranu rozmowy i przy starcie aplikacji. */
    val lastClip: com.bioos.data.voice.LastClipStore by lazy { com.bioos.data.voice.LastClipStore(this) }

    // Kroki i synchronizacja posiłków żyją w procesie aplikacji — nie potrzebują serwisu pierwszoplanowego.
    private var stepManager: StepCounterManager? = null
    val aiBridge by lazy { AiBridge.create(configRepository) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            appScope.launch {
                try {
                    val cfg = configRepository.config.value
                    val primaryKey = configRepository.getApiKey(cfg.aiProvider)
                    val groqBackupKey = configRepository.getApiKey(AiProvider.GROQ)
                    if (primaryKey.isNotBlank() || groqBackupKey.isNotBlank()) aiBridge.syncPendingMealsWithAi(database.bioDao(), cfg, primaryKey, groqBackupKey)
                } catch (e: Exception) { BioLog.e("Synchronizacja posiłków z AI nie powiodła się", e) }
            }
        }
    }

    /** Uruchamia licznik kroków, jeśli jest zgoda ACTIVITY_RECOGNITION (wołane przy starcie i po udzieleniu zgody). Zwraca true, gdy kroki są liczone. */
    fun startStepCounter(): Boolean {
        if (stepManager != null) return true
        if (!Perms.granted(this, Perms.activity())) return false
        stepManager = StepCounterManager(this, eventBus).also { it.start() }
        return true
    }

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        eventBus = BioEventBus()
        // Kopia JSON przed migracją schematu; wyjątek = nie migrujemy bez kopii.
        DbBackup.exportIfNeeded(this, includeCycle = com.bioos.data.cycle.SharedCyclePrefs(this).settings.value.includeInBackup)
        database = BioDatabase.getInstance(this)
        communityImport = com.bioos.data.products.CommunityImportService(
            com.bioos.data.products.SqliteCommunityStore(this), appScope, { uri -> runCatching { contentResolver.openInputStream(android.net.Uri.parse(uri)) }.getOrNull() },
            displayName = { uri ->
                runCatching {
                    contentResolver.query(android.net.Uri.parse(uri), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
            }
        ).also { it.refreshStatus() }
        cycleRepository = com.bioos.data.cycle.CycleRepository(
            com.bioos.data.cycle.RoomCycleStore(database.bioDao()), com.bioos.data.cycle.SharedCyclePrefs(this),
            onChanged = { com.bioos.reminder.CycleReminder.rescheduleAsync(this) },
            available = { com.bioos.domain.cycle.CycleAvailability.availableFor((profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile?.sex) }
        )
        configRepository = ConfigRepository(this)
        profileRepository = ProfileRepository(RoomProfileDataSource(database), appScope)
        calorieTargets = CalorieTargetService(
            source = RoomCalorieDataSource(database.bioDao()),
            profileRepo = profileRepository,
            overrideKcal = { configRepository.config.value.calorieAdjustmentKcal },
            holdLowering = { cycleRepository.assessment().status == com.bioos.domain.cycle.CycleStatus.GAP }
        )
        trainingService = TrainingService(RoomTrainingDataSource(database), profileRepository, appScope)
        bodyRepository = BodyRepository(RoomBodyDataSource(database.bioDao()), profileRepository, PhotoStorage(filesDir), appScope)
        val offClient = com.bioos.data.products.OffClient()
        productRepository = com.bioos.data.products.ProductRepository(com.bioos.data.products.RoomProductStore(database.bioDao()), offClient, community = communityImport.store0)
        // Open Food Facts po nazwie: limiter z zapasem poniżej limitu OFF (wyszukiwanie ok. 10/min), przełącznik użytkownika (pytamy przy pierwszym użyciu)
        productSearch = com.bioos.data.products.ProductSearchService(
            listOf(com.bioos.data.products.OffNameSource(offClient, com.bioos.domain.products.RateLimiter(com.bioos.data.products.OffNameSource.MAX_PER_MINUTE, 60_000L, System::currentTimeMillis))),
            com.bioos.data.products.SharedOnlineSearchPrefs(this)
        )
        starterImport = com.bioos.data.products.StarterImportService(com.bioos.data.products.RoomProductStore(database.bioDao()), com.bioos.data.products.UsdaDownloader(cacheDir))
        // po aktualizacji: jeśli baza startowa USDA była zaimportowana, odśwież ją w tle (nowe mikro); brak sieci = ponowienie przy następnym starcie
        appScope.launch {
            runCatching {
                com.bioos.data.products.StarterRefresh(com.bioos.data.products.RoomProductStore(database.bioDao()), starterImport, com.bioos.data.products.PrefsRefreshFlag(this@BioOsApp)).refreshIfNeeded()
            }
        }
        // pełny USDA (asset 1,2 MB → tabela usda_food): przy pierwszym uruchomieniu, w tle i wsadowo; pomiar czasu i sterty w logcat (tag BioOS)
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(3_000)
            runCatching {
                val importer = com.bioos.data.products.UsdaCatalogImporter(
                    com.bioos.data.products.RoomUsdaStore(database.bioDao()), { assets.open("usda_sr_legacy.tsv") }, com.bioos.data.products.PrefsRefreshFlag(this@BioOsApp, "usda_catalog")
                )
                val st = importer.importIfNeeded()
                lastUsdaImport = st
                com.bioos.core.log.BioLog.i("USDA katalog: ${if (st.skipped) "już zaimportowany" else "zaimportowano"} ${st.rows} pozycji, ${st.millis} ms, przyrost sterty ${st.heapDeltaKb} KB")
                // po imporcie: indeks rozpoznawania (raz, w tle, niski priorytet; cache na dysku)
                kotlinx.coroutines.withContext(lowPriorityDispatcher) {
                    val h0 = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 }
                    nativeLog("przed indeksem")
                    ingredientIndex.ensureBuilt()
                    nativeLog("po indeksie")
                    com.bioos.core.log.BioLog.i("indeks składników: przyrost sterty ${Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 } - h0} KB (bez GC)")
                }
            }.onFailure { com.bioos.core.log.BioLog.e("USDA katalog: import nieudany (ponowienie przy następnym starcie)", it) }
        }
        dishService = com.bioos.data.dishes.DishService(com.bioos.data.dishes.RoomDishStore(database.bioDao()), com.bioos.data.products.RoomProductStore(database.bioDao()))
        heartRateSource = PolarH9Manager(this, appScope)
        heartRateHub = HeartRateHub(heartRateSource, eventBus, appScope)
        readinessRepository = ReadinessRepository(RoomReadinessDataSource(database.bioDao()), appScope)
        morningHrv = MorningHrvService(heartRateHub, eventBus, readinessRepository, appScope)
        checkInService = CheckInService(
            source = RoomCheckInDataSource(database.bioDao()),
            profileRepo = profileRepository, body = bodyRepository, training = trainingService, calories = calorieTargets, readiness = readinessRepository,
            kcalOverride = { configRepository.config.value.calorieAdjustmentKcal },
            // jedno źródło: to samo nadpisanie naddatku/deficytu czyta silnik kalorii (CalorieTargetService) i ekran Ustawienia
            setKcalOverride = { configRepository.updateConfig(configRepository.config.value.copy(calorieAdjustmentKcal = it)) },
            scope = appScope,
            cycle = cycleRepository
        )
        // proces mógł zginąć w trakcie nasłuchu z wyciszonymi strumieniami
        com.bioos.sensors.BeepMuteGuard.restoreIfNeeded(this)
        startStepCounter()
        runCatching { getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkCallback) }
            .onFailure { BioLog.e("Rejestracja nasłuchu sieci nie powiodła się", it) }
    }
}