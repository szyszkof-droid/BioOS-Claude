package com.bioos.modules.nutrition

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiBridge
import com.bioos.core.ai.ChatGoalContext
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.sensors.BackgroundChatWakeManager
import com.bioos.sensors.MicForegroundService
import com.bioos.sensors.BgChatWakeState
import com.bioos.sensors.PersistentChatMessage
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

@Composable
fun PersistentBgChatTestCard(
    todayKey: String,
    config: UserProfileConfig,
    goal: ChatGoalContext,
    configRepo: ConfigRepository,
    dao: BioDao,
    aiBridge: AiBridge,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("biogem_persistent_chat_v1", Context.MODE_PRIVATE) }
    val voiceCue = remember { VoiceCueHelper(context) }

    var chatHistory by remember { mutableStateOf(loadPersistedChat(prefs)) }
    var officeMode by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }
    var busyAction by remember { mutableStateOf(false) }

    val latestHistory by rememberUpdatedState(chatHistory)
    val latestConfig by rememberUpdatedState(config)
    val latestGoal by rememberUpdatedState(goal)

    fun updateAndSaveHistory(newList: List<PersistentChatMessage>) {
        chatHistory = newList
        savePersistedChat(prefs, newList)
    }

    lateinit var bgManagerRef: BackgroundChatWakeManager
    val bgManager = remember {
        BackgroundChatWakeManager(
            context = context,
            voiceCue = voiceCue,
            onUserTurnReady = { userSpeech ->
                scope.launch {
                    val cfg = latestConfig
                    val apiKey = configRepo.getApiKey(cfg.aiProvider)
                    val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                    val lower = userSpeech.lowercase(Locale("pl", "PL"))

                    if (listOf("dodaj wszystko z dzisiaj", "zapisz cały dzień", "zapisz caly dzien", "dodaj wszystko co zjadłem").any { it in lower }) {
                        val allMeals = aiBridge.extractAllDayMealsFromChatHistory(todayKey, latestHistory, cfg.aiProvider, cfg.activeModelName(), apiKey, groqBackup)
                        allMeals.forEach { dao.insertNutritionLog(it) }
                        val totalKcal = allMeals.sumOf { it.calories }
                        val msg = if (allMeals.isEmpty()) com.bioos.core.ai.AiMessages.INCOMPLETE else "Zapisano z czatu ${allMeals.size} posiłki z całego dnia. Łącznie $totalKcal kilokalorii."
                        updateAndSaveHistory(latestHistory + PersistentChatMessage("user", userSpeech) + PersistentChatMessage("assistant", msg))
                        onStatusMessage(msg)
                        bgManagerRef.speakAiReplyAndKeepWindowOpen(msg)
                        return@launch
                    }

                    val updatedWithUser = latestHistory + PersistentChatMessage("user", userSpeech)
                    updateAndSaveHistory(updatedWithUser)

                    val aiReply = aiBridge.continuePersistentVoiceChat(
                        chatHistory = updatedWithUser,
                        newUserMessage = userSpeech,
                        goal = latestGoal,
                        provider = cfg.aiProvider,
                        model = cfg.activeModelName(),
                        apiKey = apiKey,
                        backupGroqKey = groqBackup
                    )
                    updateAndSaveHistory(updatedWithUser + PersistentChatMessage("assistant", aiReply))
                    bgManagerRef.speakAiReplyAndKeepWindowOpen(aiReply)
                }
            }
        ).also { bgManagerRef = it }
    }

    val wakeState by bgManager.state.collectAsState()
    val wakeStatusText by bgManager.statusText.collectAsState()

    // Serwis mikrofonu (typ `microphone`) działa tylko, gdy użytkownik włączył nasłuch; zgoda na mikrofon jest proszona przy włączaniu.
    var micServiceOn by remember { mutableStateOf(false) }
    val micGate = com.bioos.ui.permissions.rememberPermissionGate(
        com.bioos.ui.permissions.Perms.microphone(), "Bez zgody na mikrofon nie włączę cichego nasłuchu."
    ) { onStatusMessage(it) }

    LaunchedEffect(wakeState) {
        // nasłuch wyłączył się sam (błąd/limit) — nie zostawiamy serwisu mikrofonu i jego powiadomienia
        if (wakeState == BgChatWakeState.DISABLED && micServiceOn) { MicForegroundService.stop(context); micServiceOn = false }
    }

    DisposableEffect(Unit) {
        onDispose {
            bgManager.stopBackgroundAssistant()
            if (micServiceOn) MicForegroundService.stop(context)
            voiceCue.shutdown()
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (wakeState != BgChatWakeState.DISABLED) Color(0xFF172A24) else Color(0xFF1A1F2C)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "🧪 MODUŁ TESTOWY: Cichy Czat w Tle (Wygaszony Ekran + Ten Sam Wątek)",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color(0xFF4ADE80),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        updateAndSaveHistory(emptyList())
                        onStatusMessage("Wyczyszczono wątek czatu — rozpoczęto nową sesję.")
                    }
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Nowy czat", tint = Color.Gray)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = !officeMode,
                    onClick = { officeMode = false; bgManager.vadThresholdDbfs = -36.0 },
                    label = { Text("🏠 Dom (Czuły)") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = officeMode,
                    onClick = { officeMode = true; bgManager.vadThresholdDbfs = -26.0 },
                    label = { Text("🏢 Biuro (Oszczędny)") },
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = wakeStatusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (wakeState != BgChatWakeState.DISABLED) Color(0xFF4ADE80) else Color.Gray
            )

            if (wakeState == BgChatWakeState.DISABLED) {
                Button(
                    onClick = {
                        micGate {
                            if (MicForegroundService.start(context)) { micServiceOn = true; bgManager.startBackgroundAssistant() }
                            else onStatusMessage("Nie uruchomiono nasłuchu: brak zgody na mikrofon.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Włącz Cichy Nasłuch w Tle (Bramka VAD + 'HEJ')")
                }
            } else {
                Button(
                    onClick = { bgManager.stopBackgroundAssistant(); MicForegroundService.stop(context); micServiceOn = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Wyłącz Cichy Nasłuch w Tle")
                }
            }

            if (chatHistory.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0D1117))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Aktywny wątek czatu (${chatHistory.size} wiadomości — pamięta kontekst po przerwie):",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF60A5FA)
                    )
                    chatHistory.takeLast(6).forEach { msg ->
                        val isUser = msg.role == "user"
                        Text(
                            text = if (isUser) "Ty: ${msg.content}" else "AI: ${msg.content}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isUser) Color(0xFFFACC15) else Color(0xFFE2E8F0)
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    label = { Text("Dopisz do tego samego czatu (lub mów 'Hej...')") },
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val txt = manualInput.trim()
                        if (txt.isEmpty() || busyAction) return@IconButton
                        manualInput = ""
                        busyAction = true
                        scope.launch {
                            val apiKey = configRepo.getApiKey(config.aiProvider)
                            val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                            val updated = chatHistory + PersistentChatMessage("user", txt)
                            updateAndSaveHistory(updated)
                            val reply = aiBridge.continuePersistentVoiceChat(updated, txt, goal, config.aiProvider, config.activeModelName(), apiKey, groqBackup)
                            updateAndSaveHistory(updated + PersistentChatMessage("assistant", reply))
                            busyAction = false
                        }
                    },
                    enabled = !busyAction
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Wyślij")
                }
            }

            if (chatHistory.isNotEmpty()) {
                Text("Wyciągnij produkty z powyższego wątku czatu:", style = MaterialTheme.typography.labelSmall, color = Color.Gray)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            busyAction = true
                            scope.launch {
                                val apiKey = configRepo.getApiKey(config.aiProvider)
                                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                val recentUserText = chatHistory.filter { it.role == "user" }.takeLast(3).joinToString(", ") { it.content }
                                val res = aiBridge.extractCookingSessionWithAi(recentUserText, config.aiProvider, config.activeModelName(), apiKey, groqBackup) ?: run { busyAction = false; onStatusMessage(com.bioos.core.ai.AiMessages.INCOMPLETE); return@launch }
                                dao.insertNutritionLog(
                                    com.bioos.core.ai.AiMicroFields.flag(NutritionLogEntity(
                                        dayKey = todayKey,
                                        timestampMs = System.currentTimeMillis(),
                                        mealDescription = "${res.suggestedDishName} (${res.cleanedIngredients})",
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
                                busyAction = false
                                onStatusMessage("Dodano z czatu jako posiłek: ${res.suggestedDishName} (${res.calories} kcal)")
                            }
                        },
                        enabled = !busyAction,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("1. Posiłek teraz", style = MaterialTheme.typography.labelSmall)
                    }

                    OutlinedButton(
                        onClick = {
                            busyAction = true
                            scope.launch {
                                val apiKey = configRepo.getApiKey(config.aiProvider)
                                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                val allChatText = chatHistory.joinToString("\n") { it.content }
                                val res = aiBridge.extractCookingSessionWithAi(allChatText, config.aiProvider, config.activeModelName(), apiKey, groqBackup) ?: run { busyAction = false; onStatusMessage(com.bioos.core.ai.AiMessages.INCOMPLETE); return@launch }
                                dao.insertSavedDish(
                                    com.bioos.core.ai.AiMicroFields.flag(SavedDishEntity(
                                        dishName = res.suggestedDishName,
                                        ingredientsSummary = res.cleanedIngredients,
                                        totalWeightGrams = res.totalWeightGrams,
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
                                busyAction = false
                                onStatusMessage("Zapisano z czatu w Moich Daniach: ${res.suggestedDishName} (${res.totalWeightGrams}g = ${res.calories} kcal)")
                            }
                        },
                        enabled = !busyAction,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("2. Jako Danie", style = MaterialTheme.typography.labelSmall)
                    }
                }

                Button(
                    onClick = {
                        busyAction = true
                        scope.launch {
                            val apiKey = configRepo.getApiKey(config.aiProvider)
                            val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                            val dayMeals = aiBridge.extractAllDayMealsFromChatHistory(
                                dayKey = todayKey,
                                chatHistory = chatHistory,
                                provider = config.aiProvider,
                                model = config.activeModelName(),
                                apiKey = apiKey,
                                backupGroqKey = groqBackup
                            )
                            dayMeals.forEach { dao.insertNutritionLog(it) }
                            val sumKcal = dayMeals.sumOf { it.calories }
                            busyAction = false
                            onStatusMessage(if (dayMeals.isEmpty()) com.bioos.core.ai.AiMessages.INCOMPLETE else "Dodano z czatu wszystkie posiłki z całego dnia (${dayMeals.size} poz., razem $sumKcal kcal)!")
                        }
                    },
                    enabled = !busyAction,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busyAction) "AI analizuje cały wątek czatu..." else "3. Dodaj jako WSZYSTKO co zjadłem w ciągu dnia")
                }
            }
        }
    }
}

private fun loadPersistedChat(prefs: android.content.SharedPreferences): List<PersistentChatMessage> {
    val raw = prefs.getString("thread_json", null) ?: return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        val out = mutableListOf<PersistentChatMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                PersistentChatMessage(
                    role = o.optString("role", "user"),
                    content = o.optString("content", ""),
                    timestampMs = o.optLong("ts", 0L)
                )
            )
        }
        out
    }.getOrDefault(emptyList())
}

private fun savePersistedChat(prefs: android.content.SharedPreferences, list: List<PersistentChatMessage>) {
    val arr = JSONArray()
    list.takeLast(30).forEach { msg ->
        arr.put(
            JSONObject()
                .put("role", msg.role)
                .put("content", msg.content)
                .put("ts", msg.timestampMs)
        )
    }
    prefs.edit().putString("thread_json", arr.toString()).apply()
}