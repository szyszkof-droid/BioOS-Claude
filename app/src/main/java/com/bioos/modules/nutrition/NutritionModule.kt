package com.bioos.modules.nutrition

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.speech.RecognizerIntent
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
import com.bioos.core.ai.ChatGoalContext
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
import com.bioos.domain.nutrition.WeightTrend
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.Diet
import com.bioos.ui.profile.collectProfile
import com.bioos.sensors.SmartVoiceNoteManager
import com.bioos.sensors.VoiceCueHelper
import com.bioos.sensors.VoiceNoteState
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

    override fun bind(deps: ModuleDeps) = attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets)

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

        val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
        val todayLogs by dao.observeNutritionForDay(todayKey).collectAsState(initial = emptyList())
        val savedDishes by dao.observeSavedDishes().collectAsState(initial = emptyList())
        val allHistoryLogs by dao.observeAllNutritionLogs().collectAsState(initial = emptyList())
        val weights by profileRepo.weights.collectAsState()
        val calorieDecision by calorieTargets.decision.collectAsState()
        // Cel kcal jest oceniany w JEDNYM miejscu (CalorieTargetService); tu tylko wyzwalamy odświeżenie po zmianie danych.
        LaunchedEffect(profile, weights, allHistoryLogs, config.calorieAdjustmentKcal) { calorieTargets.refresh() }
        var weightInput by remember { mutableStateOf("") }
        var weightStatus by remember { mutableStateOf<String?>(null) }

        var subTab by remember { mutableIntStateOf(0) }
        var expandedDayKey by remember { mutableStateOf<String?>(todayKey) }

        // Wynik po zakonczeniu sesji kuchennej ("to wszystko")
        var extractedKitchenResult by remember { mutableStateOf<KitchenExtractionResult?>(null) }
        var extractedDishName by remember { mutableStateOf("") }
        var extractedIngredients by remember { mutableStateOf("") }
        var extractedWeightG by remember { mutableStateOf("") }

        // Czytanie przepisow krok po kroku
        var recipeRawInput by remember { mutableStateOf("") }
        var showRecipeInputBox by remember { mutableStateOf(false) }
        var recipeSteps by remember { mutableStateOf<List<String>>(emptyList()) }
        var currentStepIdx by remember { mutableIntStateOf(0) }

        // Zakladka Moje Dania
        var newDishName by remember { mutableStateOf("") }
        var newDishIngredients by remember { mutableStateOf("") }
        var newDishWeightG by remember { mutableStateOf("") }
        var portionGramsMap by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

        var isVegeMode by remember { mutableStateOf(profile.diet == Diet.VEGETARIAN) }
        var loadingFullMenu by remember { mutableStateOf(false) }
        var generatedMenu by remember { mutableStateOf<GeneratedFullDayMenu?>(null) }

        var editingMenuIdx by remember { mutableStateOf<Int?>(null) }
        var editingMenuText by remember { mutableStateOf("") }
        var editingLogId by remember { mutableStateOf<Long?>(null) }
        var editingLogText by remember { mutableStateOf("") }

        var mealInput by remember { mutableStateOf("") }
        var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var photoPortionNote by remember { mutableStateOf("") }
        var loadingMeal by remember { mutableStateOf(false) }
        var loadingSuggestion by remember { mutableStateOf(false) }
        var statusMessage by remember { mutableStateOf("") }
        // usunięty wpis z dziennika: kilka sekund na „Cofnij” (wpis wraca z tym samym id, czasem i wartościami)
        var deletedLog by remember { mutableStateOf<NutritionLogEntity?>(null) }
        LaunchedEffect(deletedLog) { if (deletedLog != null) { kotlinx.coroutines.delay(8000); deletedLog = null } }
        var mealSuggestion by remember { mutableStateOf("") }

        val voiceCue = remember { VoiceCueHelper(context) }
        // zgoda na mikrofon proszona dopiero przy uruchomieniu notatek głosowych (nie hurtem przy starcie aplikacji)
        val micGate = com.bioos.ui.permissions.rememberPermissionGate(
            com.bioos.ui.permissions.Perms.microphone(), "Bez zgody na mikrofon nie uruchomię notatek głosowych."
        ) { statusMessage = it }
        val latestTodayLogs by rememberUpdatedState(todayLogs)
        val latestSavedDishes by rememberUpdatedState(savedDishes)
        val latestConfig by rememberUpdatedState(config)
        val latestRecipeSteps by rememberUpdatedState(recipeSteps)
        val latestStepIdx by rememberUpdatedState(currentStepIdx)

        lateinit var kitchenManagerRef: SmartVoiceNoteManager
        val kitchenManager = remember {
            SmartVoiceNoteManager(
                context = context,
                voiceCue = voiceCue,
                onUtteranceReceived = { spokenText ->
                    scope.launch {
                        val cfg = latestConfig
                        val apiKey = configRepo.getApiKey(cfg.aiProvider)
                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)

                        if (latestRecipeSteps.isNotEmpty()) {
                            val outcome = aiBridge.handleKitchenAssistantTurn(
                                dayKey = todayKey,
                                userSpeech = spokenText,
                                currentPotIngredients = emptyList(),
                                currentRecipeSteps = latestRecipeSteps,
                                currentStepIdx = latestStepIdx,
                                existingLogs = latestTodayLogs,
                                savedDishes = latestSavedDishes,
                                dao = dao,
                                provider = cfg.aiProvider,
                                model = cfg.activeModelName(),
                                apiKey = apiKey,
                                backupGroqKey = groqBackup
                            )
                            recipeSteps = outcome.updatedRecipeSteps
                            currentStepIdx = outcome.updatedStepIndex
                            kitchenManagerRef.isRecipeActive = outcome.updatedRecipeSteps.isNotEmpty()
                            statusMessage = outcome.spokenReply
                            kitchenManagerRef.speakReplyAndResumeListening(outcome.spokenReply)
                        } else {
                            // Tryb spisywania calej rozmowy kuchennej zakonczony slowami "to wszystko"!
                            loadingMeal = true
                            statusMessage = "AI wycina rozmowę poboczną i przelicza składniki..."
                            val res = aiBridge.extractCookingSessionWithAi(
                                rawTranscript = spokenText,
                                provider = cfg.aiProvider,
                                model = cfg.activeModelName(),
                                apiKey = apiKey,
                                backupGroqKey = groqBackup
                            )
                            if (res == null) {
                                loadingMeal = false
                                statusMessage = com.bioos.core.ai.AiMessages.INCOMPLETE
                                voiceCue.speakCue(com.bioos.core.ai.AiMessages.INCOMPLETE, enabled = true, minIntervalMs = 200L)
                            } else {
                            extractedKitchenResult = res
                            extractedDishName = res.suggestedDishName
                            extractedIngredients = res.cleanedIngredients
                            extractedWeightG = res.totalWeightGrams.toString()
                            loadingMeal = false
                            val summarySpeech = "Wyłuskano: ${res.cleanedIngredients}. Razem ${res.calories} kilokalorii. Wybierz na ekranie czy dodać jako zjedzony posiłek czy zapisać jako danie."
                            statusMessage = summarySpeech
                            voiceCue.speakCue(summarySpeech, enabled = true, minIntervalMs = 200L)
                            }
                        }
                    }
                }
            ).also { kitchenManagerRef = it }
        }

        val voiceState by kitchenManager.state.collectAsState()
        val liveTranscript by kitchenManager.liveTranscript.collectAsState()

        DisposableEffect(voiceState) {
            currentView.keepScreenOn = (voiceState != VoiceNoteState.OFF)
            onDispose { currentView.keepScreenOn = false }
        }

        DisposableEffect(Unit) {
            onDispose {
                kitchenManager.stopAll()
                voiceCue.shutdown()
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
                    if (synced > 0) statusMessage = "Automatycznie zaktualizowano $synced posilek(ow) przez AI!"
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
                    statusMessage = "Zdjecie HD gotowe — wpisz ponizej ile zjadles/wypiles i kliknij Oblicz."
                }
            }
        }

        val fallbackCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) {
                capturedBitmap = bmp
                photoPortionNote = mealInput
                statusMessage = "Zdjecie gotowe — wpisz ponizej ile zjadles/wypiles i kliknij Oblicz."
            }
        }

        val today = DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal)
        val targetKcal = today.kcal
        val targetProt = today.proteinG
        val targetFat = today.fatG
        val targetCarbs = today.carbsG

        val eatenKcal = todayLogs.sumOf { it.calories }
        val eatenProt = todayLogs.sumOf { it.proteinG }
        val eatenFat = todayLogs.sumOf { it.fatG }
        val eatenCarbs = todayLogs.sumOf { it.carbsG }

        val remKcal = (targetKcal - eatenKcal).coerceAtLeast(0)
        val remProt = (targetProt - eatenProt).coerceAtLeast(0)
        val remCarbs = (targetCarbs - eatenCarbs).coerceAtLeast(0)
        val remFat = (targetFat - eatenFat).coerceAtLeast(0)

        val groupedByDay = remember(allHistoryLogs) {
            allHistoryLogs.groupBy { it.dayKey }.toList().sortedByDescending { it.first }
        }
        val last7Days = remember(groupedByDay) { groupedByDay.take(7) }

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
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Utworz nowe wlasne danie / garnek (zapisuje sie na stale):", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(value = newDishName, onValueChange = { newDishName = it }, label = { Text("Nazwa dania (np. Placki serowe, Gulasz wolowy)") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                value = newDishIngredients, onValueChange = { newDishIngredients = it },
                                label = { Text("Wszystkie skladniki calego dania (np. 200g serka, 2 jajka, 40g maki)") },
                                trailingIcon = {
                                    IconButton(onClick = {
                                        runCatching {
                                            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                                            })
                                        }
                                    }) { Icon(Icons.Default.Mic, contentDescription = "Dyktuj") }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(value = newDishWeightG, onValueChange = { newDishWeightG = it }, label = { Text("Laczna waga gotowego dania w g (opcjonalnie)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                            Button(
                                onClick = {
                                    if (newDishName.isBlank() || newDishIngredients.isBlank()) return@Button
                                    loadingMeal = true
                                    scope.launch {
                                        val apiKey = configRepo.getApiKey(config.aiProvider)
                                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                        val dish = aiBridge.createSavedDishWithAiOrFallback(
                                            newDishName, newDishIngredients, newDishWeightG.toIntOrNull(), dao, config.aiProvider, config.activeModelName(), apiKey, groqBackup
                                        )
                                        if (dish == null) { loadingMeal = false; statusMessage = com.bioos.core.ai.AiMessages.INCOMPLETE; return@launch }
                                        newDishName = ""; newDishIngredients = ""; newDishWeightG = ""; loadingMeal = false
                                        statusMessage = "Zapisano danie: ${dish.dishName} (calosc ${dish.totalWeightGrams}g = ${dish.totalCalories} kcal)"
                                    }
                                },
                                enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                            ) { Text(if (loadingMeal) "Przeliczam..." else "Zapisz w Moich Daniach") }
                        }
                    }
                }

                items(savedDishes) { dish ->
                    val pText = portionGramsMap[dish.id] ?: "200"
                    val kcalPer100g = (dish.totalCalories * 100) / dish.totalWeightGrams.coerceAtLeast(1)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dish.dishName, style = MaterialTheme.typography.titleSmall, color = Color(0xFF4ADE80))
                                    Text("Sklad: ${dish.ingredientsSummary}", style = MaterialTheme.typography.bodySmall)
                                    Text("Calosc (${dish.totalWeightGrams}g): ${dish.totalCalories} kcal | B:${dish.totalProteinG}g W:${dish.totalCarbsG}g T:${dish.totalFatG}g (W 100g: $kcalPer100g kcal)", style = MaterialTheme.typography.labelSmall, color = Color(0xFF60A5FA))
                                    EstimateStatus(
                                        source = dish.estimateSource, confirmed = dish.estimateConfirmed,
                                        kcal = dish.totalCalories, proteinG = dish.totalProteinG, fatG = dish.totalFatG, carbsG = dish.totalCarbsG,
                                        onConfirm = { scope.launch { dao.updateSavedDish(dish.copy(estimateConfirmed = true)); statusMessage = "Potwierdzono danie: ${dish.dishName}" } },
                                        onCorrect = { c ->
                                            scope.launch {
                                                dao.updateSavedDish(
                                                    dish.copy(
                                                        totalCalories = c.kcal, totalProteinG = c.proteinG, totalFatG = c.fatG, totalCarbsG = c.carbsG,
                                                        estimateSource = EstimateSource.USER, estimateConfirmed = true
                                                    )
                                                )
                                                statusMessage = "Poprawiono danie: ${dish.dishName} (${c.kcal} kcal całość)" + (c.warning?.let { " — uwaga: $it" } ?: "")
                                            }
                                        }
                                    )
                                }
                                IconButton(onClick = { scope.launch { dao.deleteSavedDish(dish.id) } }) { Icon(Icons.Default.Delete, contentDescription = "Usun") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(value = pText, onValueChange = { portionGramsMap = portionGramsMap.toMutableMap().apply { put(dish.id, it) } }, label = { Text("Zjedzona porcja (g)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                                Button(onClick = {
                                    // porcja liczona przez DishService (jedno źródło prawdy), bez doklejonych wartości i bez cichej domyślnej porcji
                                    val grams = pText.trim().replace(',', '.').toDoubleOrNull()
                                    if (grams == null) {
                                        statusMessage = "Podaj porcję w gramach (liczba), np. 150."
                                    } else scope.launch {
                                        when (val r = (context.applicationContext as com.bioos.BioOsApp).dishService
                                            .logPortion(dish.id, com.bioos.data.dishes.PortionSpec.Grams(grams), null)) {
                                            is com.bioos.data.dishes.LogMealResult.Logged -> {
                                                statusMessage = "Dodano do dzisiejszych: ${r.entry.description} (${r.entry.kcal} kcal)"
                                                subTab = 0
                                            }
                                            is com.bioos.data.dishes.LogMealResult.Rejected -> statusMessage = r.message
                                        }
                                    }
                                }) { Icon(Icons.Default.AddCircle, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Zjedz ${pText}g") }
                            }
                        }
                    }
                }
            } else if (subTab == 2) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val daysCount = last7Days.size.coerceAtLeast(1)
                            val avgKcal = last7Days.sumOf { (_, logs) -> logs.sumOf { it.calories } } / daysCount
                            val avgProt = last7Days.sumOf { (_, logs) -> logs.sumOf { it.proteinG } } / daysCount
                            val avgCarbs = last7Days.sumOf { (_, logs) -> logs.sumOf { it.carbsG } } / daysCount
                            val avgFat = last7Days.sumOf { (_, logs) -> logs.sumOf { it.fatG } } / daysCount
                            val kcalDiff = avgKcal - targetKcal

                            Text("Bilans Tygodniowy (Srednia z ostatnich ${last7Days.size} dni vs Cel):", style = MaterialTheme.typography.titleSmall)
                            Text("Sr. Kalorie: $avgKcal / $targetKcal kcal (Bilans: ${if (kcalDiff >= 0) "+$kcalDiff" else "$kcalDiff"} kcal/dzien)", color = if (kcalDiff in -250..250) Color(0xFF4ADE80) else Color(0xFFFACC15))
                            Text("Sr. Makro: Bialko $avgProt/${targetProt}g | Wegle $avgCarbs/${targetCarbs}g | Tluszcze $avgFat/${targetFat}g")
                            Text("Mikro: patrz „Mikroelementy dziś” (normy ze źródła, z oznaczeniem braków danych).", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                items(groupedByDay) { (dayStr, dayMeals) ->
                    val isExp = expandedDayKey == dayStr
                    val dKcal = dayMeals.sumOf { it.calories }
                    val dProt = dayMeals.sumOf { it.proteinG }
                    val dCarbs = dayMeals.sumOf { it.carbsG }
                    val dFat = dayMeals.sumOf { it.fatG }
                    val diff = dKcal - targetKcal

                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { expandedDayKey = if (isExp) null else dayStr },
                        colors = CardDefaults.cardColors(containerColor = if (isExp) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("$dayStr (${dayMeals.size} posilki)", style = MaterialTheme.typography.titleSmall)
                                Text("$dKcal / $targetKcal kcal (${if (diff >= 0) "+$diff" else "$diff"})", color = if (diff in -300..300) Color(0xFF4ADE80) else Color(0xFFFACC15), style = MaterialTheme.typography.bodySmall)
                            }
                            Text("B:${dProt}g | W:${dCarbs}g | T:${dFat}g", style = MaterialTheme.typography.bodySmall)
                            if (isExp) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                dayMeals.forEach { m ->
                                    Text("• ${m.mealDescription}: ${m.calories} kcal (B:${m.proteinG}g W:${m.carbsG}g T:${m.fatG}g)", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            } else {
                // ZAKLADKA 0: ASYSTENT KUCHENNY LIVE (SPISUJE WSZYSTKO AZ DO SLOW "TO WSZYSTKO")
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (voiceState != VoiceNoteState.OFF) Color(0xFF1E3A2F) else MaterialTheme.colorScheme.secondaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Asystent Kuchenny LIVE (Nasłuch do słów 'to wszystko'):", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (voiceState != VoiceNoteState.OFF) liveTranscript else "Kliknij Start i mów swobodnie podczas gotowania (rozmowy poboczne zostaną wycięte). Gdy skończysz wymieniać składniki, powiedz: 'to wszystko'.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (voiceState != VoiceNoteState.OFF) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSecondaryContainer
                            )

                            if (recipeSteps.isNotEmpty()) {
                                val stepSafe = currentStepIdx.coerceIn(0, recipeSteps.size - 1)
                                Text("Przepis (Krok ${stepSafe + 1}/${recipeSteps.size}): ${recipeSteps[stepSafe]}", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF60A5FA))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = {
                                        val prev = (currentStepIdx - 1).coerceAtLeast(0)
                                        currentStepIdx = prev
                                        kitchenManager.speakReplyAndResumeListening("Krok ${prev + 1}: ${recipeSteps[prev]}")
                                    }, modifier = Modifier.weight(1f)) { Text("Cofnij") }

                                    OutlinedButton(onClick = {
                                        kitchenManager.speakReplyAndResumeListening("Powtarzam krok ${stepSafe + 1}: ${recipeSteps[stepSafe]}")
                                    }, modifier = Modifier.weight(1f)) { Text("Powtórz") }

                                    Button(onClick = {
                                        val nxt = currentStepIdx + 1
                                        if (nxt < recipeSteps.size) {
                                            currentStepIdx = nxt
                                            kitchenManager.speakReplyAndResumeListening("Krok ${nxt + 1}: ${recipeSteps[nxt]}")
                                        } else {
                                            recipeSteps = emptyList(); currentStepIdx = 0; kitchenManager.isRecipeActive = false
                                            kitchenManager.speakReplyAndResumeListening("To był ostatni krok! Zamykam przepis.")
                                        }
                                    }, modifier = Modifier.weight(1f)) { Text("Dalej") }

                                    OutlinedButton(onClick = {
                                        recipeSteps = emptyList(); recipeRawInput = ""; currentStepIdx = 0; kitchenManager.isRecipeActive = false
                                        statusMessage = "Zamknięto przepis."
                                    }) { Text("Zamknij") }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                if (voiceState == VoiceNoteState.OFF) {
                                    Button(
                                        onClick = {
                                            micGate {
                                                kitchenManager.isRecipeActive = recipeSteps.isNotEmpty()
                                                kitchenManager.startKitchenSession()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Mic, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Start Live Assistant ('to wszystko')")
                                    }
                                } else {
                                    Button(
                                        onClick = { kitchenManager.finishAndSendAccumulatedNow() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4ADE80)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("To wszystko (Wyślij do AI)", color = Color.Black)
                                    }
                                    OutlinedButton(onClick = { kitchenManager.stopAll() }) {
                                        Icon(Icons.Default.Stop, contentDescription = "Anuluj")
                                    }
                                }

                                OutlinedButton(onClick = { showRecipeInputBox = !showRecipeInputBox }) {
                                    Text(if (showRecipeInputBox) "Ukryj" else "Przepis")
                                }
                            }

                            if (showRecipeInputBox) {
                                OutlinedTextField(
                                    value = recipeRawInput,
                                    onValueChange = { recipeRawInput = it; if (it.isBlank()) { recipeSteps = emptyList(); currentStepIdx = 0; kitchenManager.isRecipeActive = false } },
                                    label = { Text("Wklej przepis (AI zbierze składniki w Krok 1)") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        if (recipeRawInput.isBlank()) return@Button
                                        loadingMeal = true
                                        scope.launch {
                                            val apiKey = configRepo.getApiKey(config.aiProvider)
                                            val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                            val stepsList = aiBridge.prepareRecipeStepsWithAi(recipeRawInput, config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                                            loadingMeal = false
                                            if (stepsList.isNotEmpty()) {
                                                recipeSteps = stepsList; currentStepIdx = 0; showRecipeInputBox = false
                                                kitchenManager.isRecipeActive = true
                                                micGate { kitchenManager.startKitchenSession("Przepis gotowy (${stepsList.size} kroków). Krok pierwszy: ${stepsList[0]}. Powiedz dalej lub powtórz.") }
                                            }
                                        }
                                    },
                                    enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                                ) { Text(if (loadingMeal) "AI przygotowuje..." else "Przetwórz przez AI i czytaj Krok po Kroku") }
                            }

                            // KARTA WYNIKU PO SLOWACH "TO WSZYSTKO": WYLUSKANE SKLADNIKI + MAKRO/MIKRO + WYBOR (POSILEK LUB DANIE)
                            extractedKitchenResult?.let { res ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF141E2B)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Wynik Asystenta Kuchennego (po wycięciu rozmowy):", style = MaterialTheme.typography.titleSmall, color = Color(0xFF4ADE80))
                                        OutlinedTextField(
                                            value = extractedDishName,
                                            onValueChange = { extractedDishName = it },
                                            label = { Text("Nazwa posiłku / dania") },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = extractedIngredients,
                                            onValueChange = { extractedIngredients = it },
                                            label = { Text("Wyłuskane składniki") },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = extractedWeightG,
                                            onValueChange = { extractedWeightG = it },
                                            label = { Text("Łączna waga całości (g)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Text(
                                            "Makro: ${res.calories} kcal | Białko: ${res.proteinG}g | Węgle: ${res.carbsG}g | Tłuszcze: ${res.fatG}g | Błonnik: ${res.fiberG}g",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF60A5FA)
                                        )
                                        EstimateHint()
                                        Text(
                                            com.bioos.ui.nutrition.kitchenResultMicroLine(res),
                                            style = MaterialTheme.typography.bodySmall
                                        )

                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        dao.insertNutritionLog(
                                                            com.bioos.core.ai.AiMicroFields.flag(NutritionLogEntity(
                                                                dayKey = todayKey,
                                                                timestampMs = System.currentTimeMillis(),
                                                                mealDescription = "$extractedDishName ($extractedIngredients)",
                                                                calories = res.calories,
                                                                proteinG = res.proteinG,
                                                                fatG = res.fatG,
                                                                carbsG = res.carbsG,
                                                                fiberG = res.fiberG,
                                                                potassiumMg = res.potassiumMg,
                                                                magnesiumMg = res.magnesiumMg,
                                                                sodiumMg = res.sodiumMg,
                                                                zincMg = res.zincMg,
                                                                seleniumMcg = res.seleniumMcg,
                                                                vitaminDIu = res.vitaminDIu,
                                                                omega3Mg = res.omega3Mg,
                                                                needsAiSync = false,
                                                                estimateSource = res.estimateSource, estimateConfirmed = false
                                                            ), res.missingMicro)
                                                        )
                                                        extractedKitchenResult = null
                                                        statusMessage = "Dodano jako zjedzony posiłek: $extractedDishName (${res.calories} kcal)"
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Dodaj jako zjedzony") }

                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val totG = extractedWeightG.toIntOrNull()?.coerceAtLeast(30) ?: res.totalWeightGrams
                                                        dao.insertSavedDish(
                                                            com.bioos.core.ai.AiMicroFields.flag(SavedDishEntity(
                                                                dishName = extractedDishName.ifBlank { "Danie z kuchni" },
                                                                ingredientsSummary = extractedIngredients,
                                                                totalWeightGrams = totG,
                                                                totalCalories = res.calories,
                                                                totalProteinG = res.proteinG,
                                                                totalFatG = res.fatG,
                                                                totalCarbsG = res.carbsG,
                                                                totalFiberG = res.fiberG,
                                                                totalPotassiumMg = res.potassiumMg,
                                                                totalMagnesiumMg = res.magnesiumMg,
                                                                totalZincMg = res.zincMg,
                                                                totalSeleniumMcg = res.seleniumMcg,
                                                                totalSodiumMg = res.sodiumMg, totalVitaminDIu = res.vitaminDIu, totalOmega3Mg = res.omega3Mg,
                                                                estimateSource = res.estimateSource, estimateConfirmed = false
                                                            ), res.missingMicro)
                                                        )
                                                        extractedKitchenResult = null
                                                        statusMessage = "Zapisano w Moich Daniach: $extractedDishName (całość ${totG}g = ${res.calories} kcal)"
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Zapisz jako Danie") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Waga dziś", style = MaterialTheme.typography.titleSmall)
                            val lastWeight = weights.lastOrNull()
                            val mean7 = WeightTrend.meanLastDays(weights, todayKey, 7)
                            Text(
                                "Ostatni wpis: ${lastWeight?.let { "${it.weightKg} kg (${it.dayKey})" } ?: "brak"} | " +
                                    "średnia 7 dni: ${mean7?.let { "%.1f kg".format(Locale.US, it) } ?: "brak"} | wpisów: ${weights.size}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = weightInput, onValueChange = { weightInput = it; weightStatus = null },
                                    label = { Text("Waga (kg)") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(onClick = {
                                    val kg = weightInput.trim().replace(',', '.').toFloatOrNull()
                                    if (kg == null || kg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX) {
                                        weightStatus = "Podaj wagę ${ProfileValidation.WEIGHT_MIN.toInt()}–${ProfileValidation.WEIGHT_MAX.toInt()} kg."
                                    } else {
                                        scope.launch {
                                            weightStatus = if (profileRepo.recordWeight(kg)) {
                                                weightInput = ""
                                                "Zapisano wagę $kg kg na dziś."
                                            } else "Nie udało się zapisać wagi."
                                        }
                                    }
                                }) { Text("Zapisz wagę") }
                            }
                            weightStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Cel kalorii — dlaczego", style = MaterialTheme.typography.titleSmall)
                            val d = calorieDecision
                            if (d == null) Text("Liczę cel…", style = MaterialTheme.typography.bodySmall)
                            else d.explanation.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Cel na dzis (${profile.goal.label}, ${profile.heightCm} cm, ${profile.weightKg}${profile.targetWeightKg?.let { " -> $it" } ?: ""} kg, ${steps.stepsToday} kr.):", style = MaterialTheme.typography.titleSmall)
                            Text("Kalorie: $eatenKcal / $targetKcal kcal (Brakuje: $remKcal kcal)")
                            Text("Bialko: $eatenProt/${targetProt}g (-${remProt}g) | Wegle: $eatenCarbs/${targetCarbs}g (-${remCarbs}g) | Tluszcze: $eatenFat/${targetFat}g (-${remFat}g)")
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            val lowFlags = com.bioos.ui.nutrition.rememberLowMicroFlags(dao, todayKey, profile.sex, profile.ageYears, todayLogs.size)
                            val microModel = remember { com.bioos.data.micro.MicroTodayModel() }
                            val microRows = remember(todayLogs, lowFlags, profile.sex, profile.ageYears) {
                                microModel.update(todayLogs.map(com.bioos.data.micro.LogMicroMapper::toLogged), profile.sex, profile.ageYears, lowFlags)
                            }
                            val highlightPrefs = (LocalContext.current.applicationContext as com.bioos.BioOsApp).microHighlight
                            val highlightVersion by highlightPrefs.version.collectAsState()
                            val highlighted = remember(profile.sex, highlightVersion) { com.bioos.domain.micro.HighlightedMicros.resolve(profile.sex, profile.sex?.let { highlightPrefs.get(it) }) }
                            com.bioos.ui.nutrition.MicroTodayList(microRows, todayLogs.isNotEmpty(), profile.sex, highlighted)
                        }
                    }
                }

                // GENERATOR CALODNIOWEGO JADLOSPISU AI (MIESNY LUB WEGE)
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Gotowy Jadlospis na Caly Dzien ($targetKcal kcal):", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilterChip(selected = !isVegeMode, onClick = { isVegeMode = false }, label = { Text("Tryb Miesny") }, modifier = Modifier.weight(1f))
                                FilterChip(selected = isVegeMode, onClick = { isVegeMode = true }, label = { Text("Tryb Wege") }, modifier = Modifier.weight(1f))
                            }

                            Button(
                                onClick = {
                                    loadingFullMenu = true
                                    editingMenuIdx = null
                                    scope.launch {
                                        val apiKey = configRepo.getApiKey(config.aiProvider)
                                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                        generatedMenu = aiBridge.generateFullDayMenuWithAi(
                                            targetKcal, targetProt, targetCarbs, targetFat, isVegeMode, config.aiProvider, config.activeModelName(), apiKey, groqBackup
                                        )
                                        if (generatedMenu == null) statusMessage = com.bioos.core.ai.AiMessages.NO_MENU
                                        loadingFullMenu = false
                                    }
                                },
                                enabled = !loadingFullMenu, modifier = Modifier.fillMaxWidth()
                            ) { Text(if (loadingFullMenu) "AI uklada pelne menu na caly dzien..." else "Wygeneruj menu na caly dzien (${if (isVegeMode) "Wege" else "Miesny"})") }

                            if (generatedMenu != null) com.bioos.ui.nutrition.MicroHintLine(dao, todayKey, profile, todayLogs.size)

                            generatedMenu?.let { menu ->
                                menu.meals.forEachIndexed { idx, dm ->
                                    val isEditingThis = editingMenuIdx == idx
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("${dm.slot}: ${dm.title}", style = MaterialTheme.typography.titleSmall, color = Color(0xFF4ADE80))
                                                    Text(dm.ingredients, style = MaterialTheme.typography.bodySmall)
                                                    Text("Propozycja AI — wartości orientacyjne (szacunek do potwierdzenia po dodaniu).", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFACC15))
                                                    Text("${dm.calories} kcal | B:${dm.proteinG}g W:${dm.carbsG}g T:${dm.fatG}g | ${com.bioos.ui.nutrition.menuMicroLine(dm)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF60A5FA))
                                                }
                                                IconButton(onClick = {
                                                    if (isEditingThis) editingMenuIdx = null
                                                    else { editingMenuIdx = idx; editingMenuText = "${dm.title}: ${dm.ingredients}" }
                                                }) { Icon(Icons.Default.Edit, contentDescription = "Edytuj") }
                                                OutlinedButton(onClick = {
                                                    scope.launch {
                                                        dao.insertNutritionLog(
                                                            com.bioos.core.ai.AiMicroFields.flag(NutritionLogEntity(
                                                                dayKey = todayKey, timestampMs = System.currentTimeMillis(),
                                                                mealDescription = "${dm.slot}: ${dm.title} (${dm.ingredients})",
                                                                calories = dm.calories, proteinG = dm.proteinG, fatG = dm.fatG, carbsG = dm.carbsG,
                                                                fiberG = 0, potassiumMg = dm.potassiumMg, magnesiumMg = dm.magnesiumMg, sodiumMg = 0,
                                                                zincMg = dm.zincMg, seleniumMcg = dm.seleniumMcg, vitaminDIu = 0, omega3Mg = 0, needsAiSync = false,
                                                                estimateSource = menu.estimateSource, estimateConfirmed = false
                                                            ), dm.missingMicro + setOf(com.bioos.domain.micro.Micro.FIBER, com.bioos.domain.micro.Micro.SODIUM, com.bioos.domain.micro.Micro.VITAMIN_D, com.bioos.domain.micro.Micro.OMEGA3))
                                                        )
                                                        statusMessage = "Dodano z menu: ${dm.title} (${dm.calories} kcal)"
                                                    }
                                                }) { Text("Zjedzone") }
                                            }

                                            if (isEditingThis) {
                                                OutlinedTextField(value = editingMenuText, onValueChange = { editingMenuText = it }, label = { Text("Zmien skladniki / gramature przed dodaniem") }, modifier = Modifier.fillMaxWidth())
                                                Button(
                                                    onClick = {
                                                        loadingMeal = true
                                                        scope.launch {
                                                            val apiKey = configRepo.getApiKey(config.aiProvider)
                                                            val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                                            val recalc = aiBridge.analyzeMealTextWithAiOrFallback(todayKey, "${dm.slot} — $editingMenuText", config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                                                            if (recalc == null) { loadingMeal = false; statusMessage = com.bioos.core.ai.AiMessages.INCOMPLETE; return@launch }
                                                            dao.insertNutritionLog(recalc)
                                                            val updatedMeals = menu.meals.toMutableList()
                                                            updatedMeals[idx] = GeneratedDayMeal(dm.slot, editingMenuText.substringBefore(":").trim().ifEmpty { dm.title }, editingMenuText.substringAfter(":", editingMenuText).trim(), recalc.calories, recalc.proteinG, recalc.fatG, recalc.carbsG, recalc.potassiumMg, recalc.magnesiumMg, recalc.zincMg, recalc.seleniumMcg)
                                                            generatedMenu = menu.copy(meals = updatedMeals)
                                                            editingMenuIdx = null; loadingMeal = false
                                                            statusMessage = "Przeliczono zmiany i dodano (${recalc.calories} kcal)!"
                                                        }
                                                    },
                                                    enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                                                ) { Text("Przelicz i Zjedzone") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val bmp = capturedBitmap
                if (bmp != null) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Podglad zdjecia:", style = MaterialTheme.typography.titleSmall)
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)))
                                OutlinedTextField(value = photoPortionNote, onValueChange = { photoPortionNote = it }, label = { Text("Ile zjadles/wypiles? (np. 250 ml, 1 lyzeczka)") }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            loadingMeal = true
                                            scope.launch {
                                                val apiKey = configRepo.getApiKey(config.aiProvider)
                                                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                                val res = aiBridge.analyzeMealPhotoWithAi(todayKey, bmp, photoPortionNote, config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                                                res.onSuccess { entry ->
                                                    dao.insertNutritionLog(entry)
                                                    capturedBitmap = null; photoPortionNote = ""; mealInput = ""
                                                    statusMessage = "Dodano: ${entry.mealDescription} (${entry.calories} kcal)"
                                                }.onFailure { statusMessage = "Blad: ${it.message}" }
                                                loadingMeal = false
                                            }
                                        },
                                        enabled = !loadingMeal, modifier = Modifier.weight(1f)
                                    ) { Text(if (loadingMeal) "Rozpoznaje..." else "Oblicz dla tej porcji") }
                                    OutlinedButton(onClick = { capturedBitmap = null; photoPortionNote = "" }) { Text("Anuluj") }
                                }
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(value = mealInput, onValueChange = { mealInput = it }, label = { Text("Wpisz pojedynczy posilek") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                                    })
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Icon(Icons.Default.Mic, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Dyktuj") }

                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                                    hdCameraLauncher.launch(uri)
                                }.onFailure { fallbackCameraLauncher.launch() }
                            },
                            enabled = !loadingMeal, modifier = Modifier.weight(1f)
                        ) { Icon(Icons.Default.CameraAlt, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Zdjecie + opis") }
                    }

                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            if (mealInput.isBlank()) return@Button
                            loadingMeal = true
                            scope.launch {
                                val apiKey = configRepo.getApiKey(config.aiProvider)
                                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                val entry = aiBridge.analyzeMealTextWithAiOrFallback(todayKey, mealInput, config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                                if (entry == null) { loadingMeal = false; statusMessage = com.bioos.core.ai.AiMessages.INCOMPLETE; return@launch }
                                dao.insertNutritionLog(entry)
                                mealInput = ""
                                statusMessage = "Dodano: ${entry.mealDescription} (${entry.calories} kcal)"
                                loadingMeal = false
                            }
                        },
                        enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                    ) { Text(if (loadingMeal) "Przeliczam..." else "Dodaj wpisany posilek") }

                    if (pendingCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                loadingMeal = true
                                scope.launch {
                                    val apiKey = configRepo.getApiKey(config.aiProvider)
                                    val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                    val synced = aiBridge.syncPendingMealsWithAi(dao, config, apiKey, groqBackup)
                                    statusMessage = if (synced > 0) "Zaktualizowano przez AI: $synced posilek(ow)!" else "Sprawdz klucz AI."
                                    loadingMeal = false
                                }
                            },
                            enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                        ) { Text("Przelicz oczekujace posilki offline przez AI ($pendingCount)") }
                    }

                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            loadingSuggestion = true
                            scope.launch {
                                val apiKey = configRepo.getApiKey(config.aiProvider)
                                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                mealSuggestion = aiBridge.suggestSmartMealWithAi(
                                    remKcal, remProt, remCarbs, remFat,
                                    todayLogs.map { it.mealDescription }, config.aiProvider, config.activeModelName(), apiKey, groqBackup
                                ) ?: (com.bioos.core.ai.AiMessages.NO_AI_SUGGESTION + "\n\n" + com.bioos.domain.dishes.DishSuggester.message(savedDishes.map(com.bioos.data.dishes.DishCards::of), remKcal, remProt, com.bioos.domain.kitchen.ProfileExclusions.of(profile)))
                                loadingSuggestion = false
                            }
                        },
                        enabled = !loadingSuggestion, modifier = Modifier.fillMaxWidth()
                    ) { Text(if (loadingSuggestion) "AI dobiera posilek..." else "Zasugeruj 1 posilek uzupelniajacy braki") }

                    if (mealSuggestion.isNotEmpty()) {
                        Card(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text(mealSuggestion, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    com.bioos.ui.nutrition.MicroHintLine(dao, todayKey, profile, todayLogs.size)

                    if (statusMessage.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
                    }
                }

                                item {
                    Spacer(Modifier.height(8.dp))
                    PersistentBgChatTestCard(
                        todayKey = todayKey,
                        config = config,
                        goal = ChatGoalContext(profile.goal.label, targetKcal, targetProt),
                        configRepo = configRepo,
                        dao = dao,
                        aiBridge = aiBridge,
                        onStatusMessage = { statusMessage = it }
                    )
                }

                deletedLog?.let { removed ->
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Usunięto wpis: ${removed.mealDescription}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { scope.launch { dao.insertNutritionLog(removed); deletedLog = null } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cofnij") }
                            }
                        }
                    }
                }

                if (todayLogs.isNotEmpty()) {
                    item { Text("Dzisiejsze zjedzone posilki:", style = MaterialTheme.typography.titleSmall) }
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
                        val isEditingLog = editingLogId == item.id
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.mealDescription, style = MaterialTheme.typography.bodyMedium)
                                        Text("${item.calories} kcal | B:${item.proteinG}g W:${item.carbsG}g T:${item.fatG}g | ${com.bioos.ui.nutrition.entryMicroLine(item)}", style = MaterialTheme.typography.bodySmall)
                                        EstimateStatus(
                                            source = item.estimateSource, confirmed = item.estimateConfirmed,
                                            kcal = item.calories, proteinG = item.proteinG, fatG = item.fatG, carbsG = item.carbsG,
                                            onConfirm = { scope.launch { dao.updateNutritionLog(item.copy(estimateConfirmed = true)); statusMessage = "Potwierdzono: ${item.mealDescription}" } },
                                            onCorrect = { c ->
                                                scope.launch {
                                                    dao.updateNutritionLog(
                                                        item.copy(
                                                            calories = c.kcal, proteinG = c.proteinG, fatG = c.fatG, carbsG = c.carbsG,
                                                            estimateSource = EstimateSource.USER, estimateConfirmed = true, needsAiSync = false
                                                        )
                                                    )
                                                    statusMessage = "Poprawiono: ${item.mealDescription} (${c.kcal} kcal)" + (c.warning?.let { " — uwaga: $it" } ?: "")
                                                }
                                            }
                                        )
                                    }
                                    IconButton(onClick = {
                                        if (isEditingLog) editingLogId = null
                                        else { editingLogId = item.id; editingLogText = item.mealDescription }
                                    }) { Icon(Icons.Default.Edit, contentDescription = "Edytuj") }
                                    IconButton(onClick = { scope.launch { val removed = dao.getNutritionLog(item.id); dao.deleteNutritionLog(item.id); deletedLog = removed } }, modifier = Modifier.heightIn(min = 48.dp)) { Icon(Icons.Default.Delete, contentDescription = "Usuń wpis") }
                                }

                                if (isEditingLog) {
                                    OutlinedTextField(value = editingLogText, onValueChange = { editingLogText = it }, label = { Text("Edytuj opis / gramature") }, modifier = Modifier.fillMaxWidth())
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                loadingMeal = true
                                                scope.launch {
                                                    val apiKey = configRepo.getApiKey(config.aiProvider)
                                                    val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                                    val recalc = aiBridge.analyzeMealTextWithAiOrFallback(item.dayKey, editingLogText, config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                                                    if (recalc == null) { loadingMeal = false; statusMessage = com.bioos.core.ai.AiMessages.INCOMPLETE; return@launch }
                                                    dao.updateNutritionLog(recalc.copy(id = item.id, dayKey = item.dayKey, timestampMs = item.timestampMs))
                                                    editingLogId = null; loadingMeal = false
                                                }
                                            },
                                            enabled = !loadingMeal
                                        ) { Text("Zapisz i przelicz") }
                                        OutlinedButton(onClick = { editingLogId = null }) { Text("Anuluj") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}