package com.bioos.modules.nutrition

import com.bioos.ui.rememberLoadedState
import com.bioos.domain.nutrition.HistoryView
import com.bioos.domain.nutrition.ProductLogTitle
import kotlinx.coroutines.flow.map
import com.bioos.domain.format.PolishDates
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.speech.RecognizerIntent
import com.bioos.domain.nutrition.DietSpeechResult
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.bioos.core.ai.AiBridge
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.Estimates
import com.bioos.ui.nutrition.EstimateHint
import com.bioos.ui.nutrition.EstimateStatus
import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.GeneratedFullDayMenu
import com.bioos.core.ai.KitchenExtractionResult
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DietaSums
import com.bioos.domain.nutrition.LogMacros
import com.bioos.domain.nutrition.MacroSums
import com.bioos.domain.nutrition.PortionInput
import com.bioos.domain.nutrition.WeightInput
import com.bioos.domain.nutrition.WeightInputResult
import com.bioos.domain.nutrition.WeightTrend
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.Diet
import com.bioos.ui.profile.collectProfile
import com.bioos.ui.nutrition.AiMenuCard
import com.bioos.ui.nutrition.CalorieWhyCard
import com.bioos.ui.nutrition.MealInputBlock
import com.bioos.ui.nutrition.PhotoPreviewCard
import com.bioos.ui.nutrition.DayHistoryCard
import com.bioos.ui.nutrition.WeeklySummaryCard
import com.bioos.ui.nutrition.NewDishCard
import com.bioos.ui.nutrition.SavedDishCard
import com.bioos.ui.nutrition.TodayLogCard
import com.bioos.ui.nutrition.TargetsTodayCard
import com.bioos.ui.nutrition.WeightTodayCard
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NutritionModule : BioModule {
    override val id = "nutrition"
    override val title = "Dieta"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var calorieTargets: CalorieTargetService

    private var navigateTo: (String) -> Unit = {}
    private var moreExpanded: Boolean = false

    override fun bind(deps: ModuleDeps) { navigateTo = deps.navigateTo; attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets) }

    private fun attach(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService) {
        this.bus = bus; this.dao = dao; this.configRepo = configRepo; this.profileRepo = profileRepo; this.calorieTargets = calorieTargets
    }

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val currentView = LocalView.current
        val scope = rememberCoroutineScope()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val steps by bus.steps.collectAsState()
        val aiBridge = remember { AiBridge.create(configRepo) }

        val app = context.applicationContext as com.bioos.BioOsApp
        val newUiOn = com.bioos.ui.newui.rememberNewUi(app.newUi)
        val todayKey = if (newUiOn) com.bioos.ui.newui.rememberDayKey() else remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
        val loadedToday = androidx.compose.runtime.key(todayKey) {
            remember(todayKey, dao) { dao.observeNutritionForDay(todayKey) }.collectAsState(initial = null).value
        }
        val storedToday = loadedToday.orEmpty()
        val todayLogs = remember(storedToday) { storedToday.map(ProductLogTitle::forDisplay) }
        val savedDishes by dao.observeSavedDishes().collectAsState(initial = emptyList())
        val allHistoryLogs by remember(dao) {
            dao.observeAllNutritionLogs().map { rows -> rows.map(ProductLogTitle::forDisplay) }
        }.collectAsState(initial = emptyList())
        val weights by profileRepo.weights.collectAsState()
        val calorieDecision by calorieTargets.decision.collectAsState()
        // Cel kcal jest oceniany w JEDNYM miejscu (CalorieTargetService); tu tylko wyzwalamy odświeżenie po zmianie danych.
        LaunchedEffect(todayKey, profile, weights, allHistoryLogs, config.calorieAdjustmentKcal) { calorieTargets.refresh() }
        var weightInput by remember { mutableStateOf("") }
        var weightStatus by remember { mutableStateOf<String?>(null) }

        var subTab by remember { mutableIntStateOf(0) }
        var expandedDayKey by remember { mutableStateOf<String?>(todayKey) }


        // Zakladka Moje Dania
        var newDishName by remember { mutableStateOf("") }
        var newDishIngredients by remember { mutableStateOf("") }
        var newDishWeightG by remember { mutableStateOf("") }
        var portionGramsMap by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

        val aiMenuStore = remember(context) {
            com.bioos.domain.nutrition.AiMenuDayStore(context.getSharedPreferences("bioos_ai_menu_cache", android.content.Context.MODE_PRIVATE))
        }
        val initialAiSnapshot = remember(todayKey) { aiMenuStore.load(todayKey) }
        val isVegeModeState = remember { mutableStateOf(initialAiSnapshot.menu?.isVegetarian ?: (profile.diet == Diet.VEGETARIAN)) }
        var isVegeMode by isVegeModeState
        val loadingFullMenuState = remember { mutableStateOf(false) }
        var loadingFullMenu by loadingFullMenuState
        val generatedMenuState = remember(todayKey) { mutableStateOf(initialAiSnapshot.menu) }
        var generatedMenu by generatedMenuState

        val editingMenuIdxState = remember { mutableStateOf<Int?>(null) }
        var editingMenuIdx by editingMenuIdxState
        val editingMenuTextState = remember { mutableStateOf("") }
        var editingMenuText by editingMenuTextState
        var editingLogId by remember { mutableStateOf<Long?>(null) }
        var editingLogText by remember { mutableStateOf("") }
        var editingLogAmount by remember { mutableStateOf("") }

        val mealInputState = remember { mutableStateOf("") }
        var mealInput by mealInputState
        val capturedBitmapState = remember { mutableStateOf<Bitmap?>(null) }
        var capturedBitmap by capturedBitmapState
        val photoPortionNoteState = remember { mutableStateOf("") }
        var photoPortionNote by photoPortionNoteState
        val loadingMealState = remember { mutableStateOf(false) }
        var loadingMeal by loadingMealState
        val loadingSuggestionState = remember { mutableStateOf(false) }
        var loadingSuggestion by loadingSuggestionState
        val statusMessageState = remember { mutableStateOf("") }
        var statusMessage by statusMessageState
        // edycja składników wpisu dziennika (v35): gramatura i ponowny wybór produktu, liczby z silnika dań
        // usunięty wpis z dziennika: kilka sekund na „Cofnij” (wpis wraca z tym samym id, czasem i wartościami)
        var deletedLog by remember { mutableStateOf<NutritionLogEntity?>(null) }
        LaunchedEffect(deletedLog) { if (deletedLog != null) { kotlinx.coroutines.delay(DiaryUndo.WINDOW_MS); deletedLog = null } }
        var editIngredientsLog by remember { mutableStateOf<NutritionLogEntity?>(null) }
        fun finishIngredientEdit(message: String?) {
            if (message != null) {
                if (editingLogId == editIngredientsLog?.id) editingLogId = null
                statusMessage = message
            }
            editIngredientsLog = null
        }
        // stary układ: okno Dialog jak dotąd; nowy układ pokazuje edycję w miejscu ekranu Dieta (patrz niżej)
        if (!newUiOn) editIngredientsLog?.let { l ->
            com.bioos.ui.nutrition.LogIngredientsDialog(
                context.applicationContext as com.bioos.BioOsApp, l.id, l.mealDescription,
                subtitle = com.bioos.domain.nutrition.LogEditHeader.subtitle(l.mealType, l.timestampMs, l.dayKey, todayKey),
                newUi = false
            ) { msg -> finishIngredientEdit(msg) }
        }
        // usunięcie dania z „Moje Dania” zawsze z potwierdzeniem (wcześniej jedno stuknięcie kasowało danie)
        var dishToDelete by remember { mutableStateOf<com.bioos.data.db.SavedDishEntity?>(null) }
        dishToDelete?.let { d ->
            AlertDialog(
                onDismissRequest = { dishToDelete = null },
                title = { Text("Usunąć danie?") },
                text = { Text("„${d.dishName}” zostanie usunięte z listy dań. Wpisy w dzienniku zostają.") },
                confirmButton = { TextButton(onClick = { scope.launch { dao.deleteSavedDish(d.id) }; dishToDelete = null }) { Text("Usuń") } },
                dismissButton = { TextButton(onClick = { dishToDelete = null }) { Text("Anuluj") } }
            )
        }
        val mealSuggestionState = remember(todayKey) { mutableStateOf(initialAiSnapshot.mealSuggestion) }
        var mealSuggestion by mealSuggestionState
        val dictationGuard = remember { DictationTapGuard(android.view.ViewConfiguration.getDoubleTapTimeout()) }
        var aiSwapTitle by remember { mutableStateOf<String?>(null) }
        var aiSwapIngredients by remember { mutableStateOf("") }
        var aiSwapMealType by remember { mutableStateOf<String?>(null) }
        var aiSwapReplacingLog by remember { mutableStateOf<NutritionLogEntity?>(null) }
        var aiSwapMenuIdx by remember { mutableStateOf<Int?>(null) }
        var aiSwapAutoMatchLocal by remember { mutableStateOf(false) }
        fun openAiIngredientEditor(title: String, ingredients: String, mealTypeId: String?, replacingLog: NutritionLogEntity? = null, menuIdx: Int? = null, autoMatchLocal: Boolean = false) {
            aiSwapTitle = title
            aiSwapIngredients = ingredients
            aiSwapMealType = mealTypeId
            aiSwapReplacingLog = replacingLog
            aiSwapMenuIdx = menuIdx
            aiSwapAutoMatchLocal = autoMatchLocal
        }
        val renderAiIngredientEditor: @Composable (Boolean) -> Boolean = { isNewUi ->
            val dialogTitle = aiSwapTitle
            if (dialogTitle != null) {
                com.bioos.ui.nutrition.AiMealIngredientsDialog(
                    app = app,
                    todayKey = todayKey,
                    mealTitle = dialogTitle,
                    initialIngredientsText = aiSwapIngredients,
                    initialMealTypeId = aiSwapMealType,
                    replacingLog = aiSwapReplacingLog,
                    configRepo = configRepo,
                    config = config,
                    aiBridge = aiBridge,
                    onDismiss = {
                        dictationGuard.editorClosed()
                        aiSwapTitle = null
                    },
                    onSaved = { msg, summary ->
                        val mIdx = aiSwapMenuIdx
                        val curMenu = generatedMenu
                        if (mIdx != null && curMenu != null && mIdx in curMenu.meals.indices && summary.isNotBlank()) {
                            val updated = curMenu.meals.toMutableList()
                            updated[mIdx] = updated[mIdx].copy(ingredients = summary)
                            val nextMenu = curMenu.copy(meals = updated)
                            generatedMenu = nextMenu
                            aiMenuStore.saveMenu(todayKey, nextMenu)
                        }
                        statusMessage = msg
                        dictationGuard.editorClosed()
                        aiSwapTitle = null
                    },
                    newUi = isNewUi,
                    autoMatchLocal = aiSwapAutoMatchLocal
                )
                true
            } else false
        }
        if (!newUiOn) {
            renderAiIngredientEditor(false)
        }
        var speechReview by remember { mutableStateOf<DietSpeechResult.Review?>(null) }
        fun reviewMeal(text: String) {
            speechReview = null
            openAiIngredientEditor(title = "Posiłek podyktowany głosem", ingredients = text,
                mealTypeId = null, autoMatchLocal = true)
        }
        speechReview?.let { review ->
            fun cancelReview() {
                speechReview = null
                dictationGuard.editorClosed()
            }
            DietSpeechReviewDialog(review, { speechReview }, ::cancelReview, ::reviewMeal)
        }
        val dietaVoiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val hypotheses = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
                when (val input = DietSpeechResult.from(hypotheses)) {
                    is DietSpeechResult.Single -> reviewMeal(input.text)
                    is DietSpeechResult.Review -> speechReview = input
                    DietSpeechResult.Empty -> statusMessage = "Nie rozpoznano mowy. Spróbuj ponownie."
                }
            }
        }
        fun launchDietDictation() {
            if (speechReview != null || !dictationGuard.canStart()) return
            try {
                dietaVoiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Podyktuj posiłek lub składniki")
                })
            } catch (_: android.content.ActivityNotFoundException) {
                statusMessage = "Systemowe dyktowanie głosowe jest niedostępne na tym urządzeniu."
            }
        }


        val photoFile = remember { File(context.cacheDir, "biogem_meal_hd.jpg") }
        val pendingCount = todayLogs.count { it.needsAiSync }

        LaunchedEffect(Unit) {
            runCatching {
                val apiKey = configRepo.getApiKey(config.aiProvider)
                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                if (apiKey.isNotBlank() || groqBackup.isNotBlank()) {
                    val synced = aiBridge.syncPendingMealsWithAi(dao, config, apiKey, groqBackup)
                    if (synced > 0) statusMessage = "Automatycznie zaktualizowano posiłków przez AI: $synced."
                }
            }
        }

        val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) {
                    when {
                        editingMenuIdx != null -> editingMenuText = if (editingMenuText.isBlank()) spoken else "$editingMenuText, $spoken"
                        editingLogId != null -> editingLogText = if (editingLogText.isBlank()) spoken else "$editingLogText, $spoken"
                        capturedBitmap != null -> photoPortionNote = if (photoPortionNote.isBlank()) spoken else "$photoPortionNote, $spoken"
                        subTab == 1 -> newDishIngredients = if (newDishIngredients.isBlank()) spoken else "$newDishIngredients, $spoken"
                        else -> mealInput = if (mealInput.isBlank()) spoken else "$mealInput, $spoken"
                    }
                }
            }
        }

        val hdCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success && photoFile.exists()) {
                val decoded = runCatching { BitmapFactory.decodeFile(photoFile.absolutePath) }.getOrNull()
                if (decoded != null) {
                    capturedBitmap = decoded
                    photoPortionNote = mealInput
                    statusMessage = "Zdjęcie HD gotowe — wpisz poniżej ile zjedzono/wypito i kliknij Oblicz."
                }
            }
        }

        val fallbackCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) {
                capturedBitmap = bmp
                photoPortionNote = mealInput
                statusMessage = "Zdjęcie gotowe — wpisz poniżej ile zjedzono/wypito i kliknij Oblicz."
            }
        }

        val today = DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal)
        val targetKcal = today.kcal
        val targetProt = today.proteinG
        val targetFat = today.fatG
        val targetCarbs = today.carbsG

        val eaten = DietaSums.eaten(todayLogs.map { LogMacros(it.dayKey, it.calories, it.proteinG, it.fatG, it.carbsG) })
        val eatenKcal = eaten.kcal
        val eatenProt = eaten.proteinG
        val eatenFat = eaten.fatG
        val eatenCarbs = eaten.carbsG

        val remaining = eaten.remainingTo(MacroSums(targetKcal, targetProt, targetFat, targetCarbs))
        val remKcal = remaining.kcal
        val remProt = remaining.proteinG
        val remCarbs = remaining.carbsG
        val remFat = remaining.fatG

        val historyProducts by remember(app) {
            app.productRepository.observeAll().map { products -> products.associateBy { it.id } }
        }.collectAsState(initial = emptyMap())
        val groupedByDay = remember(allHistoryLogs) {
            allHistoryLogs.groupBy { it.dayKey }.toList().sortedByDescending { it.first }
        }
        val markedDays by remember(dao) { dao.observeIncompleteIntakes() }.collectAsState(initial = emptyList())
        val omitted = remember(markedDays) { markedDays.map { it.dayKey }.toSet() }
        val last7Days = remember(groupedByDay, todayKey) {
            val start = com.bioos.domain.nutrition.DayKeys.plusDays(todayKey, -7L)
            groupedByDay.filter { (day, _) -> day >= start && day < todayKey }
        }

        // NOWY INTERFEJS (flaga w Ustawieniach, domyślnie wyłączona): plansza „Dieta: dziennik” — te same dane, stan i karty; stary układ poniżej bez zmian.
        if (newUiOn) {
            var deleteSelection by remember(todayKey) { mutableStateOf<Pair<NutritionLogEntity, List<NutritionLogEntity>>?>(null) }
            val deletionDay = deleteSelection?.second.orEmpty()
            var deleting by remember { mutableStateOf(false) }
            var deleteError by remember { mutableStateOf<String?>(null) }
            val deletions = app.diaryDeletions
            val pending by deletions.pending.collectAsState()
            val loadSource: suspend (Long) -> String? = remember(app) { { id -> app.productRepository.get(id)?.source } }
            val loadProductsById: suspend (Set<Long>) -> Map<Long, com.bioos.domain.products.ProductData> = remember(app) {
                { ids -> ids.mapNotNull { id -> app.productRepository.get(id)?.let { id to it } }.toMap() }
            }
            val deleteProductsById by rememberLoadedState(emptyMap<Long, com.bioos.domain.products.ProductData>(), deletionDay) {
                if (deletionDay.isEmpty()) {
                    emptyMap()
                } else {
                    val ids = com.bioos.domain.nutrition.ExactMacroSums.referencedProductIds(deletionDay)
                    if (ids.isEmpty()) emptyMap() else runCatching { loadProductsById(ids) }.getOrDefault(emptyMap())
                }
            }
            val requestDelete: (NutritionLogEntity) -> Unit = { entry ->
                deleteError = null
                val raw = storedToday.firstOrNull { it.id == entry.id && ProductLogTitle.forDisplay(it) == entry }
                if (raw != null) deleteSelection = raw to storedToday
                else statusMessage = "! Wpis uległ zmianie. Otwórz aktualne wartości."
            }
            deleteSelection?.let { (entry, day) ->
                com.bioos.ui.newui.DiaryDeleteDialog(ProductLogTitle.forDisplay(entry), day, deleting, deleteError,
                    onCancel = { deleteSelection = null },
                    onConfirm = {
                        if (!deleting) {
                            deleting = true
                            scope.launch {
                                try {
                                    if (deletions.delete(entry)) {
                                        editIngredientsLog = null
                                        editingLogId = null
                                        deleteSelection = null
                                    } else deleteError = "! Wpis uległ zmianie. Sprawdź aktualne wartości."
                                } catch (e: android.database.SQLException) {
                                    deleteError = "! Nie udało się usunąć wpisu."
                                } finally { deleting = false }
                            }
                        }
                    },
                    productsById = deleteProductsById, todayKey = todayKey)
            }
            if (renderAiIngredientEditor(true)) return
            editIngredientsLog?.let { l ->
                com.bioos.ui.nutrition.LogIngredientsDialog(
                    context.applicationContext as com.bioos.BioOsApp, l.id, l.mealDescription,
                    subtitle = com.bioos.domain.nutrition.LogEditHeader.subtitle(l.mealType, l.timestampMs, l.dayKey, todayKey), entry = l,
                    onRequestDelete = { requestDelete(l) }, newUi = true, otherDayKcal = todayLogs.filterNot { it.id == l.id }.sumOf { it.calories }
                ) { msg -> finishIngredientEdit(msg) }
                return
            }
            val bodyMeasurements by app.bodyRepository.measurements.collectAsState()
            val satietyEntries = remember(config.satietyLogRaw) {
                com.bioos.domain.nutrition.SimpleDietAdvisor.decodeSatiety(config.satietyLogRaw)
            }
            val todaySatiety = remember(satietyEntries, todayKey) {
                satietyEntries.firstOrNull { it.dayKey == todayKey }?.score
            }
            val waistDeltaCm = remember(bodyMeasurements) {
                com.bioos.domain.body.MeasurementSeries.delta(com.bioos.domain.body.Site.WAIST, bodyMeasurements, 5, 21)?.change
            }
            val simpleAdvice = remember(profile, todayKey, weights, waistDeltaCm, satietyEntries) {
                com.bioos.domain.nutrition.SimpleDietAdvisor.evaluate(
                    com.bioos.domain.nutrition.SimpleDietAdvisor.Input(
                        profile = profile,
                        todayKey = todayKey,
                        weights = weights,
                        waistDeltaCm = waistDeltaCm,
                        satietyEntries = satietyEntries
                    )
                )
            }
            com.bioos.ui.newui.NewDietaScreen(
                todayKey = todayKey, targets = MacroSums(targetKcal, targetProt, targetFat, targetCarbs), dao = dao, todayLogs = todayLogs.takeIf { loadedToday != null }, statusMessage = statusMessage,
                onDeletePrevious = { entry, day ->
                    deleteError = null
                    deleteSelection = entry to day
                },
                undoBar = {
                    pending.forEach { token -> key(token) {
                        com.bioos.ui.newui.DiaryUndoNotice(token) {
                            scope.launch {
                                try {
                                    if (!deletions.restore(token)) statusMessage = "Przywrócenie wpisu jest już niedostępne."
                                } catch (e: android.database.SQLException) {
                                    statusMessage = "! Nie udało się przywrócić wpisu."
                                }
                            }
                        }
                    } }
                },
                todayEntry = { item ->
                    TodayLogCard(
                        item, editingLogId == item.id, editingLogText, editingLogAmount, { editingLogText = it }, { editingLogAmount = it }, { editingLogId = it },
                        { statusMessage = it }, { editIngredientsLog = it }, { deletedLog = it }, scope, dao, compact = true, loadProductSource = loadSource,
                        onRequestDelete = requestDelete,
                        onEnergyChange = { displayed ->
                            scope.launch {
                                try {
                                    if (!changeDiaryEnergy(app.database, displayed)) statusMessage = "! Wpis uległ zmianie. Sprawdź aktualne wartości."
                                } catch (e: android.database.SQLException) {
                                    statusMessage = "! Nie udało się zmienić kcal wpisu."
                                }
                            }
                        },
                        onSwapIngredientsFromDb = { log ->
                            openAiIngredientEditor(
                                title = log.mealDescription.substringBefore("(").trim().ifBlank { "Składniki wpisu" },
                                ingredients = log.mealDescription,
                                mealTypeId = log.mealType,
                                replacingLog = log
                            )
                        }
                    )
                },
                more = {
                    WeightTodayCard(weights, todayKey, weightInput, { weightInput = it; weightStatus = null }, weightStatus) {
                        when (val w = WeightInput.parse(weightInput)) {
                            is WeightInputResult.Invalid -> weightStatus = w.message
                            is WeightInputResult.Ok -> scope.launch {
                                weightStatus = if (profileRepo.recordWeight(w.kg)) {
                                    weightInput = ""
                                    WeightInput.savedMessage(w.kg)
                                } else WeightInput.FAILED_MESSAGE
                            }
                        }
                    }
                    CalorieWhyCard(calorieDecision, todayKey, targetKcal, dao)
                    TargetsTodayCard(
                        profile, steps.stepsToday, dao, todayKey, todayLogs,
                        eatenKcal, targetKcal, remKcal, eatenProt, targetProt, remProt, eatenCarbs, targetCarbs, remCarbs, eatenFat, targetFat, remFat
                    )
                    AiMenuCard(
                        targetKcal, targetProt, targetCarbs, targetFat, todayKey, profile, todayLogs.size,
                        isVegeModeState, loadingFullMenuState, generatedMenuState, editingMenuIdxState, editingMenuTextState, loadingMealState, statusMessageState,
                        scope, configRepo, config, aiBridge, dao,
                        onMenuChanged = { aiMenuStore.saveMenu(todayKey, it) },
                        onOpenIngredientEditor = { idx, m ->
                            openAiIngredientEditor(
                                title = "${m.slot}: ${m.title}",
                                ingredients = m.ingredients,
                                mealTypeId = com.bioos.domain.nutrition.AiMenuIngredients.inferMealTypeFromSlot(m.slot),
                                menuIdx = idx
                            )
                        }
                    )
                    capturedBitmap?.let { bmp ->
                        PhotoPreviewCard(
                            bmp, todayKey, photoPortionNoteState, loadingMealState, capturedBitmapState, mealInputState, statusMessageState,
                            scope, configRepo, config, aiBridge, dao
                        )
                    }
                    MealInputBlock(
                        todayKey, profile, todayLogs, savedDishes, pendingCount, remKcal, remProt, remCarbs, remFat,
                        ::launchDietDictation,
                        {
                            runCatching {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                                hdCameraLauncher.launch(uri)
                            }.onFailure { fallbackCameraLauncher.launch() }
                        },
                        mealInputState, loadingMealState, loadingSuggestionState, mealSuggestionState, statusMessageState,
                        scope, configRepo, config, aiBridge, dao,
                        showDictation = false,  // „Dyktuj” ukryty w nowym układzie: zastępuje go „Dodaj głosem” (dyktowanie w Diecie)
                        onSuggestionChanged = { aiMenuStore.saveSuggestion(todayKey, it) },
                        onEditSuggestedMeal = { title, ingredients ->
                            openAiIngredientEditor(title = title, ingredients = ingredients, mealTypeId = null)
                        }
                    )
                    // Historia (tylko podgląd)
                    WeeklySummaryCard(last7Days, targetKcal, targetProt, targetCarbs, targetFat, omitted, historyProducts)
                    groupedByDay.forEach { (dayStr, dayMeals) ->
                        DayHistoryCard(dayStr, dayMeals, expandedDayKey == dayStr, { expandedDayKey = if (expandedDayKey == dayStr) null else dayStr }, targetKcal, historyProducts)
                    }
                },
                onOpenKitchen = ::launchDietDictation, onOpenScanner = { navigateTo("products:scan") }, onOpenSearch = { navigateTo("products:search") },
                onAddToMeal = { navigateTo("products:search:${it.id}") }, loadProductSource = loadSource, mealCopies = app.diaryMealCopies,
                dietMode = config.dietTrackingMode,
                onDietModeChange = { newMode ->
                    configRepo.updateConfig(configRepo.config.value.copy(dietTrackingMode = newMode))
                },
                loadProductsById = loadProductsById,
                todaySatiety = todaySatiety,
                onRecordSatiety = { score ->
                    val base = satietyEntries.filterNot { it.dayKey == todayKey }
                    val updated = if (score != null) base + com.bioos.domain.nutrition.SatietyEntry(todayKey, score) else base
                    configRepo.updateConfig(
                        configRepo.config.value.copy(
                            satietyLogRaw = com.bioos.domain.nutrition.SimpleDietAdvisor.encodeSatiety(updated)
                        )
                    )
                },
                simpleAdvice = simpleAdvice,
                initialShowMore = moreExpanded,
                onShowMoreChange = { moreExpanded = it }
            )
            return
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("Dzisiaj") }, modifier = Modifier.weight(1f))
                    FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Moje Dania (${savedDishes.size})") }, modifier = Modifier.weight(1f))
                    FilterChip(selected = subTab == 2, onClick = { subTab = 2 }, label = { Text("Historia (${groupedByDay.size})") }, modifier = Modifier.weight(1f))
                }
            }

            if (subTab == 1) {
                item {
                    NewDishCard(
                        newDishName, { newDishName = it }, newDishIngredients, { newDishIngredients = it }, newDishWeightG, { newDishWeightG = it },
                        loadingMeal, { loadingMeal = it }, { statusMessage = it },
                        {
                            runCatching {
                                voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                                })
                            }
                        },
                        scope, configRepo, config, aiBridge, dao
                    )
                }

                items(savedDishes) { dish ->
                    SavedDishCard(
                        dish, portionGramsMap[dish.id] ?: PortionInput.DEFAULT_TEXT, { portionGramsMap = portionGramsMap.toMutableMap().apply { put(dish.id, it) } },
                        { statusMessage = it }, { subTab = 0 }, { dishToDelete = it }, scope, dao, context
                    )
                }
            } else if (subTab == 2) {
                item { WeeklySummaryCard(last7Days, targetKcal, targetProt, targetCarbs, targetFat, omitted, historyProducts) }

                items(groupedByDay) { (dayStr, dayMeals) ->
                    DayHistoryCard(dayStr, dayMeals, expandedDayKey == dayStr, { expandedDayKey = if (expandedDayKey == dayStr) null else dayStr }, targetKcal, historyProducts)
                }
            } else {
                item { WeightTodayCard(weights, todayKey, weightInput, { weightInput = it; weightStatus = null }, weightStatus) {
                    when (val w = WeightInput.parse(weightInput)) {
                        is WeightInputResult.Invalid -> weightStatus = w.message
                        is WeightInputResult.Ok -> scope.launch {
                            weightStatus = if (profileRepo.recordWeight(w.kg)) {
                                weightInput = ""
                                WeightInput.savedMessage(w.kg)
                            } else WeightInput.FAILED_MESSAGE
                        }
                    }
                } }

                item { CalorieWhyCard(calorieDecision, todayKey, targetKcal, dao) }

                item {
                    TargetsTodayCard(
                        profile, steps.stepsToday, dao, todayKey, todayLogs,
                        eatenKcal, targetKcal, remKcal, eatenProt, targetProt, remProt, eatenCarbs, targetCarbs, remCarbs, eatenFat, targetFat, remFat
                    )
                }

                // GENERATOR CALODNIOWEGO JADLOSPISU AI (MIESNY LUB WEGE)
                item {
                    AiMenuCard(
                        targetKcal, targetProt, targetCarbs, targetFat, todayKey, profile, todayLogs.size,
                        isVegeModeState, loadingFullMenuState, generatedMenuState, editingMenuIdxState, editingMenuTextState, loadingMealState, statusMessageState,
                        scope, configRepo, config, aiBridge, dao,
                        onMenuChanged = { aiMenuStore.saveMenu(todayKey, it) },
                        onOpenIngredientEditor = { idx, m ->
                            openAiIngredientEditor(
                                title = "${m.slot}: ${m.title}",
                                ingredients = m.ingredients,
                                mealTypeId = com.bioos.domain.nutrition.AiMenuIngredients.inferMealTypeFromSlot(m.slot),
                                menuIdx = idx
                            )
                        }
                    )
                }

                val bmp = capturedBitmap
                if (bmp != null) {
                    item {
                        PhotoPreviewCard(
                            bmp, todayKey, photoPortionNoteState, loadingMealState, capturedBitmapState, mealInputState, statusMessageState,
                            scope, configRepo, config, aiBridge, dao
                        )
                    }
                }

                item {
                    MealInputBlock(
                        todayKey, profile, todayLogs, savedDishes, pendingCount, remKcal, remProt, remCarbs, remFat,
                        {
                            runCatching {
                                voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                                })
                            }
                        },
                        {
                            runCatching {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                                hdCameraLauncher.launch(uri)
                            }.onFailure { fallbackCameraLauncher.launch() }
                        },
                        mealInputState, loadingMealState, loadingSuggestionState, mealSuggestionState, statusMessageState,
                        scope, configRepo, config, aiBridge, dao,
                        onSuggestionChanged = { aiMenuStore.saveSuggestion(todayKey, it) },
                        onEditSuggestedMeal = { title, ingredients ->
                            openAiIngredientEditor(title = title, ingredients = ingredients, mealTypeId = null)
                        }
                    )
                }

                deletedLog?.let { removed ->
                    item { DeletedLogBar(removed, onUndo = { scope.launch { DiaryUndo.restore(dao, removed); deletedLog = null } }) }
                }

                if (todayLogs.isNotEmpty()) {
                    item { Text("Dzisiejsze zjedzone posiłki:", style = MaterialTheme.typography.titleSmall) }
                    val pendingEstimates = todayLogs.count { Estimates.needsConfirmation(it.estimateSource, it.estimateConfirmed) }
                    if (pendingEstimates > 0) {
                        item {
                            Text(
                                "$pendingEstimates z ${todayLogs.size} wpisów to szacunki AI / katalogu offline do potwierdzenia. Kalorie i makro od AI traktuj orientacyjnie " +
                                    "(model nie jest bazą wartości odżywczych) — potwierdź albo popraw liczby przy wpisie.",
                                style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15)
                            )
                        }
                    }
                    items(todayLogs) { item ->
                        TodayLogCard(
                            item, editingLogId == item.id, editingLogText, editingLogAmount, { editingLogText = it }, { editingLogAmount = it }, { editingLogId = it },
                            { statusMessage = it }, { editIngredientsLog = it }, { deletedLog = it }, scope, dao,
                            onSwapIngredientsFromDb = { entry ->
                                openAiIngredientEditor(
                                    title = entry.mealDescription,
                                    ingredients = entry.mealDescription,
                                    mealTypeId = entry.mealType,
                                    replacingLog = entry
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Drugie stuknięcie w „Dodaj” może trafić w mikrofon odsłonięty po zamknięciu edytora. */
internal class DictationTapGuard(
    private val timeoutMs: Int,
    private val now: () -> Long = android.os.SystemClock::uptimeMillis
) {
    private var closedAt: Long? = null

    fun editorClosed() { closedAt = now() }

    fun canStart(): Boolean = closedAt?.let { now() - it > timeoutMs } ?: true
}

/** Selection opens a preview. Neither action commits a meal. */
@Composable
internal fun DietSpeechReviewDialog(
    review: DietSpeechResult.Review,
    current: () -> DietSpeechResult.Review?,
    cancel: () -> Unit,
    select: (String) -> Unit
) {
    fun dismiss() {
        if (current() === review) cancel()
    }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text("Która wersja jest poprawna?") },
        text = {
            LazyColumn {
                item { Text("Sprawdź składniki, ilości i wykluczenia. Wybierz wypowiedź do podglądu.") }
                items(review.alternatives) { text ->
                    TextButton(onClick = { if (current() === review) select(text) }) { Text(text) }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::dismiss) { Text("Anuluj") } }
    )
}
